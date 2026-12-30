<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDisplay } from 'vuetify'
import { createBench, getBench, updateBench } from '../api/benches'
import { BENCH_STATUSES, type Bench, type Place } from '../api/client'
import { directionPlaces, nearbyPlaces } from '../api/places'
import { ApiError } from '../api/problem'
import { useToast } from '../composables/useToast'
import { distanceMeters, isInDirection, MAX_DIRECTION_DISTANCE_METERS } from '../utils/geo'
import { rankPlaces, withSelected } from '../utils/placeSearch'
import BenchEditorMap from './BenchEditorMap.vue'
import { benchToForm, emptyBenchForm, formToRequest, placeLabel, type BenchForm } from './benchForm'
import { BENCH_TYPE_STYLES, BENCH_TYPES } from './benchTypes'
import { scopeBounds } from '../composables/useRegionScope'

/** Create (bench = null) or edit a bench. */
const props = defineProps<{ bench: Bench | null }>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [bench: Bench] }>()

const MAX_TARGETS = 20 // BenchDtos.kt MAX_TARGETS
const DEFAULT_RADIUS_METERS = 20_000 // until the backend has told us

const { t, locale } = useI18n()
const toast = useToast()
const { mobile } = useDisplay()

const form = ref<BenchForm>(emptyBenchForm())
const valid = ref(false)
const saving = ref(false)
const error = ref<string | null>(null)
const conflict = ref(false)

const isEdit = computed(() => props.bench !== null)
const statusItems = computed(() => BENCH_STATUSES.map((value) => ({ value, title: t(`status.${value}`) })))
const typeItems = computed(() =>
  BENCH_TYPES.map((value) => ({ value, title: t(`benchType.${value}`), icon: BENCH_TYPE_STYLES[value].icon, color: BENCH_TYPE_STYLES[value].color })),
)
const typeStyle = computed(() => BENCH_TYPE_STYLES[form.value.type])
const hasLocation = computed(() => form.value.latitude != null && form.value.longitude != null)

// --- candidate places around the bench -------------------------------------------------

const candidates = ref<Place[]>([])
const radiusMeters = ref(DEFAULT_RADIUS_METERS)
const placesLoading = ref(false)
const placesError = ref(false)
let placesRequest: AbortController | undefined
let placesTimer: ReturnType<typeof setTimeout> | undefined

async function loadPlaces() {
  placesRequest?.abort()
  if (!hasLocation.value) {
    candidates.value = []
    directionCandidates.value = []
    return
  }
  placesRequest = new AbortController()
  placesLoading.value = true
  placesError.value = false
  try {
    const { latitude, longitude } = { latitude: form.value.latitude!, longitude: form.value.longitude! }
    const [result, directions] = await Promise.all([
      nearbyPlaces(latitude, longitude, placesRequest.signal),
      directionPlaces(latitude, longitude, MAX_DIRECTION_DISTANCE_METERS, placesRequest.signal),
    ])
    candidates.value = result.places
    radiusMeters.value = result.radiusMeters
    directionCandidates.value = directions.places
  } catch (e) {
    if ((e as Error).name === 'AbortError') return
    placesError.value = true
  } finally {
    placesLoading.value = false
  }
}

// Debounced: dragging the bench shouldn't fire a request per pixel.
watch(
  () => [form.value.latitude, form.value.longitude],
  () => {
    clearTimeout(placesTimer)
    placesTimer = setTimeout(loadPlaces, 400)
  },
)

/** "Dorf · 3,2 km", for places of the same name with their nearest town: "… · bei Würzburg (8 km)". */
function placeSubtitle(place: Place & { distanceMeters: number }): string {
  const parts = [t(`placeKind.${place.kind}`), `${km(place.distanceMeters)} km`]
  if (place.near) parts.push(t('region.near', { name: place.near.name, km: place.near.distanceKm }))
  return parts.join(' · ')
}

const km = (meters: number) => (meters / 1000).toLocaleString(locale.value, { maximumFractionDigits: 1 })

/** Distance from the current (possibly moved) bench location. */
function distanceOf(place: Place): number {
  const { latitude, longitude } = place.location
  if (!hasLocation.value || latitude == null || longitude == null) return place.distanceMeters
  return distanceMeters(form.value.latitude!, form.value.longitude!, latitude, longitude)
}

const tooFarTargets = computed(() => form.value.targets.filter((p) => distanceOf(p) > radiusMeters.value))

// --- direction (side of the road) ------------------------------------------------------

const directionCandidates = ref<Place[]>([])
/** Targets the last direction change removed — shown once, so nothing disappears silently. */
const removedForDirection = ref<Place[]>([])

function inDirection(place: Place): boolean {
  const direction = form.value.direction
  const { latitude, longitude } = place.location
  if (!direction || !hasLocation.value || latitude == null || longitude == null) return true
  if (direction.location.latitude == null || direction.location.longitude == null) return true
  return isInDirection(
    { latitude: form.value.latitude!, longitude: form.value.longitude! },
    { latitude: direction.location.latitude, longitude: direction.location.longitude },
    { latitude, longitude },
  )
}

const directionItems = computed(() => {
  const byId = new Map(directionCandidates.value.map((p) => [p.id, p]))
  const current = form.value.direction
  if (current && !byId.has(current.id)) byId.set(current.id, current)
  return [...byId.values()].map((p) => ({ ...p, distanceMeters: distanceOf(p) })).sort((a, b) => a.distanceMeters - b.distanceMeters)
})

// Both place fields filter and rank themselves (utils/placeSearch.ts, `no-filter`): the
// place named as typed first, its districts ("Grombühl (Würzburg)") last; otherwise by
// distance. The direction keeps the typed text, not the chosen label, for reopening.
const directionQuery = ref('')
const rankedDirectionItems = computed(() =>
  withSelected(rankPlaces(directionItems.value, directionQuery.value), [directionItems.value.find((p) => p.id === form.value.direction?.id)]),
)

function onDirectionSearch(text: string | null) {
  const value = text ?? ''
  if (form.value.direction && value === placeLabel(form.value.direction)) return
  directionQuery.value = value
}

const selectedDirectionId = computed({
  get: () => form.value.direction?.id ?? null,
  set: (id: string | null) => {
    form.value.direction = directionItems.value.find((p) => p.id === id) ?? null
    // Targets on the other side of the road no longer qualify.
    removedForDirection.value = form.value.targets.filter((p) => !inDirection(p))
    form.value.targets = form.value.targets.filter(inDirection)
  },
})

/** E.g. after moving the bench: targets now outside the direction (the backend would reject them). */
const outOfDirectionTargets = computed(() => form.value.targets.filter((p) => !inDirection(p)))
const candidatesInDirection = computed(() => candidates.value.filter(inDirection))

// The searchable list: candidates plus selected targets that are no longer candidates.
const targetItems = computed(() => {
  const byId = new Map(candidatesInDirection.value.map((p) => [p.id, p]))
  for (const target of form.value.targets) if (!byId.has(target.id)) byId.set(target.id, target)
  return [...byId.values()]
    .map((p) => ({ ...p, distanceMeters: distanceOf(p) }))
    .sort((a, b) => a.distanceMeters - b.distanceMeters)
})

const targetQuery = ref('')
const rankedTargetItems = computed(() => {
  const selected = new Set(form.value.targets.map((p) => p.id))
  return withSelected(rankPlaces(targetItems.value, targetQuery.value), targetItems.value.filter((p) => selected.has(p.id)))
})

const selectedTargetIds = computed({
  get: () => form.value.targets.map((p) => p.id),
  set: (ids: string[]) => {
    const byId = new Map(targetItems.value.map((p) => [p.id, p]))
    form.value.targets = ids.map((id) => byId.get(id)).filter((p): p is Place => p !== undefined)
  },
})

// --- validation and saving ---------------------------------------------------------------

// Client-side rules mirror the backend's Bean Validation constraints (BenchDtos.kt);
// the backend stays the authority — these only give faster feedback.
const rules = {
  required: (v: string) => !!v?.trim() || t('validation.required'),
  max: (max: number) => (v: string) => !v || v.length <= max || t('validation.maxLength', { max }),
  postalCode: (v: string) => !v || /^[0-9]{5}$/.test(v) || t('validation.postalCode'),
  maxItems: (max: number) => (v: string[]) => v.length <= max || t('validation.maxItems', { max }),
}

const canSave = computed(
  () => valid.value && hasLocation.value && tooFarTargets.value.length === 0 && outOfDirectionTargets.value.length === 0,
)

watch(open, (isOpen) => {
  if (!isOpen) return
  form.value = props.bench ? benchToForm(props.bench) : emptyBenchForm()
  candidates.value = []
  directionCandidates.value = []
  removedForDirection.value = []
  error.value = null
  conflict.value = false
  loadPlaces()
})

async function save() {
  if (!canSave.value) return
  saving.value = true
  error.value = null
  try {
    const request = formToRequest(form.value)
    const saved = props.bench ? await updateBench(props.bench.id, request) : await createBench(request)
    toast.success(isEdit.value ? t('bench.saved') : t('bench.created'))
    emit('saved', saved)
    open.value = false
  } catch (e) {
    conflict.value = e instanceof ApiError && e.isConflict
    error.value = conflict.value
      ? t('bench.conflict')
      : e instanceof ApiError && e.isUnauthenticated
        ? t('auth.sessionExpired')
        : (e as Error).message
  } finally {
    saving.value = false
  }
}

// After a 409: load the current state (discarding local edits) so the user can redo them.
async function reload() {
  if (!props.bench) return
  try {
    form.value = benchToForm(await getBench(props.bench.id))
    error.value = null
    conflict.value = false
  } catch (e) {
    error.value = (e as Error).message
  }
}
</script>

<template>
  <v-dialog v-model="open" max-width="960" scrollable :fullscreen="mobile">
    <v-card :title="isEdit ? $t('bench.edit') : $t('bench.add')">
      <v-card-text>
        <v-alert v-if="error" type="error" :text="error" class="mb-4">
          <template v-if="conflict" #append>
            <v-btn variant="outlined" @click="reload">{{ $t('bench.reload') }}</v-btn>
          </template>
        </v-alert>
        <v-form v-model="valid" @submit.prevent="save">
          <v-row dense>
            <v-col cols="12" md="6">
              <v-text-field
                v-model="form.name"
                :label="$t('bench.name')"
                :rules="[rules.required, rules.max(120)]"
                counter="120"
                autofocus
              />
            </v-col>
            <v-col cols="12" sm="7" md="3">
              <v-select v-model="form.type" :label="$t('bench.type')" :items="typeItems" :hint="$t('bench.typeHint')" data-testid="bench-type">
                <template #prepend-inner>
                  <v-icon :icon="typeStyle.icon" :color="typeStyle.color" />
                </template>
                <template #item="{ props: itemProps, item }">
                  <v-list-item v-bind="itemProps">
                    <template #prepend>
                      <v-icon :icon="item.icon" :color="item.color" />
                    </template>
                  </v-list-item>
                </template>
              </v-select>
            </v-col>
            <v-col cols="12" sm="5" md="3">
              <v-select v-model="form.status" :label="$t('bench.status')" :items="statusItems" />
            </v-col>
          </v-row>
          <v-textarea v-model="form.description" :label="$t('bench.description')" :rules="[rules.max(2000)]" rows="1" auto-grow />

          <div class="text-subtitle-2 mb-1">{{ $t('bench.locationAndTargets') }}</div>
          <BenchEditorMap
            v-model:latitude="form.latitude"
            v-model:longitude="form.longitude"
            v-model:targets="form.targets"
            :candidates="candidatesInDirection"
            :radius-meters="radiusMeters"
            :direction="form.direction"
            :type="form.type"
            :initial-bounds="isEdit ? null : scopeBounds"
          />
          <div v-if="!hasLocation" class="text-error text-caption">{{ $t('bench.noLocation') }}</div>

          <v-autocomplete
            v-model="selectedDirectionId"
            :items="rankedDirectionItems"
            :search="directionQuery"
            no-filter
            item-value="id"
            :item-title="placeLabel"
            :label="$t('bench.direction')"
            :hint="$t('bench.directionHint')"
            persistent-hint
            :disabled="!hasLocation"
            :loading="placesLoading"
            :no-data-text="$t('bench.noPlaces')"
            prepend-inner-icon="mdi-arrow-decision"
            clearable
            auto-select-first
            class="mt-3"
            data-testid="bench-direction"
            @update:search="onDirectionSearch"
          >
            <template #item="{ props: itemProps, item }">
              <v-list-item v-bind="itemProps" :subtitle="placeSubtitle(item)" />
            </template>
          </v-autocomplete>
          <v-alert
            v-if="removedForDirection.length"
            type="info"
            variant="tonal"
            density="compact"
            closable
            class="mt-2"
            :text="$t('bench.removedForDirection', { names: removedForDirection.map(placeLabel).join(', ') })"
            @click:close="removedForDirection = []"
          />

          <v-autocomplete
            v-model="selectedTargetIds"
            :search="targetQuery"
            :items="rankedTargetItems"
            no-filter
            item-value="id"
            :item-title="placeLabel"
            :label="$t('bench.targets')"
            :disabled="!hasLocation"
            :loading="placesLoading"
            :rules="[rules.maxItems(MAX_TARGETS)]"
            :no-data-text="$t('bench.noPlaces')"
            multiple
            chips
            closable-chips
            auto-select-first
            clear-on-select
            class="mt-3"
            @update:search="targetQuery = $event ?? ''"
          >
            <template #item="{ props: itemProps, item }">
              <v-list-item v-bind="itemProps" :subtitle="placeSubtitle(item)" />
            </template>
            <template #chip="{ props: chipProps, item }">
              <v-chip v-bind="chipProps" :color="distanceOf(item) > radiusMeters ? 'error' : 'primary'" variant="tonal" />
            </template>
            <template #details>
              <span v-if="placesLoading">{{ $t('bench.placesLoading') }}</span>
              <span v-else-if="placesError" class="text-error">{{ $t('bench.placesUnavailable') }}</span>
              <span v-else-if="hasLocation">
                {{ $t('bench.placesCount', { count: candidatesInDirection.length, km: km(radiusMeters) }) }}
              </span>
            </template>
          </v-autocomplete>
          <v-alert
            v-for="target in tooFarTargets"
            :key="target.id"
            type="error"
            variant="tonal"
            density="compact"
            class="mb-2"
            :text="$t('bench.targetTooFar', { name: placeLabel(target), km: km(distanceOf(target)), max: km(radiusMeters) })"
          />
          <v-alert
            v-for="target in outOfDirectionTargets"
            :key="`direction-${target.id}`"
            type="error"
            variant="tonal"
            density="compact"
            class="mb-2"
            :text="$t('bench.targetOutOfDirection', { name: placeLabel(target), direction: form.direction ? placeLabel(form.direction) : '' })"
          />

          <v-row class="mt-1" dense>
            <v-col cols="12" md="6">
              <v-text-field v-model="form.street" :label="$t('bench.street')" :rules="[rules.max(200)]" />
            </v-col>
            <v-col cols="4" md="2">
              <v-text-field v-model="form.postalCode" :label="$t('bench.postalCode')" :rules="[rules.postalCode]" inputmode="numeric" />
            </v-col>
            <v-col cols="8" md="4">
              <v-text-field v-model="form.city" :label="$t('bench.city')" :rules="[rules.max(120)]" />
            </v-col>
          </v-row>
          <!-- Hidden submit so Enter in a text field saves. -->
          <button type="submit" hidden />
        </v-form>
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn @click="open = false">{{ $t('action.cancel') }}</v-btn>
        <v-btn color="primary" variant="flat" :loading="saving" :disabled="!canSave" @click="save">
          {{ $t('action.save') }}
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

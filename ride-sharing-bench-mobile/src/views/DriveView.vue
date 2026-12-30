<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import type { Place, TripPreview, TripRequest, TripStop, TripTarget } from '../api/client'
import { MAX_TRIP_DISTANCE_METERS, tripTargets } from '../api/places'
import { ApiError } from '../api/problem'
import { offerTrip, previewTrip } from '../api/trips'
import { isAuthenticated, login } from '../auth/authService'
import TripPreviewMap from '../components/TripPreviewMap.vue'
import { useToast } from '../composables/useToast'
import {
  CURRENT_LOCATION,
  ignoredBenches,
  ignoredBenchIds,
  lastStart,
  recordTarget,
  rememberStart,
  setBenchIgnored,
  startPoints,
  suggestions,
} from '../storage/driverStore'
import { distanceMeters } from '../utils/geo'
import { currentPosition, toPosition, type Position } from '../utils/geolocation'
import { benchTypeStyle } from '../utils/benchTypes'
import { formatKm, placeLabel, rankPlaces, withSelected } from '../utils/places'
import { registerDiagnostics } from '../diagnostics/diagnostics'

// Kept alive (App.vue): switching tabs must not lose a trip being entered.
defineOptions({ name: 'DriveView' })

type DepartureMode = 'now' | 'in15' | 'in60' | 'at'

const { t, d, locale } = useI18n()
const router = useRouter()
const toast = useToast()

// --- start -------------------------------------------------------------------------
const startId = ref(lastStart.value)
const start = shallowRef<Position | null>(null)
const locating = ref(false)
const startError = ref('')

const startOptions = computed(() => [
  { id: CURRENT_LOCATION, name: t('drive.currentLocation'), icon: 'mdi-crosshairs-gps' },
  ...startPoints.value.map((p) => ({ id: p.id, name: p.name, icon: 'mdi-map-marker' })),
])

async function resolveStart() {
  startError.value = ''
  start.value = null
  if (startId.value === CURRENT_LOCATION) {
    locating.value = true
    try {
      start.value = await currentPosition()
    } catch {
      startError.value = t('drive.locationFailed')
    } finally {
      locating.value = false
    }
  } else {
    const point = startPoints.value.find((p) => p.id === startId.value)
    if (point) start.value = { latitude: point.latitude, longitude: point.longitude }
  }
  await rememberStart(startId.value)
}

watch(startId, resolveStart, { immediate: true })

// --- target ------------------------------------------------------------------------
const target = shallowRef<TripTarget | null>(null)
const candidates = shallowRef<Place[]>([])
const candidatesLoading = ref(false)
const candidatesError = ref('')
let candidatesAbort: AbortController | undefined

function withinReach(place: TripTarget): boolean {
  if (!start.value) return false
  const { latitude, longitude } = toPosition(place.location)
  return distanceMeters(start.value.latitude, start.value.longitude, latitude, longitude) <= MAX_TRIP_DISTANCE_METERS
}

/** Recent / frequent targets that can be reached from the current start (max. 13). */
const reachableSuggestions = computed(() => suggestions.value.filter((s) => withinReach(s.place)))

watch(start, async (position) => {
  candidatesAbort?.abort()
  candidates.value = []
  candidatesError.value = ''
  if (target.value && !withinReach(target.value)) target.value = null
  if (!position) return
  candidatesAbort = new AbortController()
  candidatesLoading.value = true
  try {
    candidates.value = (await tripTargets(position.latitude, position.longitude, candidatesAbort.signal)).places
  } catch (error) {
    if ((error as Error).name !== 'AbortError') candidatesError.value = t('drive.placesUnavailable')
  } finally {
    candidatesLoading.value = false
  }
}, { immediate: true })

// Filtered and ranked by us, not by Vuetify: "Würzburg" first, then the places whose name
// starts with the text, its districts ("Grombühl (Würzburg)") last (utils/places.ts).
// The text is what the user typed — not the chosen place's label, so reopening the list
// shows the same results again.
const targetQuery = ref('')

function onTargetSearch(text: string | null) {
  const value = text ?? ''
  if (target.value && value === placeLabel(target.value)) return
  targetQuery.value = value
}

const searchItems = computed(() =>
  withSelected(rankPlaces(candidates.value, targetQuery.value), [candidates.value.find((p) => p.id === target.value?.id)]).map(
    (p) => ({ title: placeLabel(p), value: p.id, place: p }),
  ),
)

function chooseCandidate(id: string | null) {
  const place = candidates.value.find((p) => p.id === id)
  if (place) target.value = toTarget(place)
}

function toTarget(place: Place | TripTarget): TripTarget {
  return { id: place.id, name: place.name, kind: place.kind, parentName: place.parentName, location: place.location }
}

// --- departure ---------------------------------------------------------------------
const departureMode = ref<DepartureMode>('now')
const departureInput = ref(defaultDepartureInput())

function defaultDepartureInput(): string {
  const date = new Date(Date.now() + 2 * 3600_000)
  date.setMinutes(0, 0, 0)
  // <input type=datetime-local> works in local time without zone.
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}

function departureAt(): Date {
  switch (departureMode.value) {
    case 'in15':
      return new Date(Date.now() + 15 * 60_000)
    case 'in60':
      return new Date(Date.now() + 60 * 60_000)
    case 'at':
      return new Date(departureInput.value)
    default:
      return new Date()
  }
}

const departureValid = computed(
  () => departureMode.value !== 'at' || (!Number.isNaN(new Date(departureInput.value).getTime()) && new Date(departureInput.value).getTime() > Date.now() - 60_000),
)

// --- preview -----------------------------------------------------------------------
const preview = shallowRef<TripPreview | null>(null)
const previewLoading = ref(false)
const previewError = ref('')
let previewAbort: AbortController | undefined

function request(): TripRequest | null {
  if (!start.value || !target.value || !departureValid.value) return null
  return {
    start: start.value,
    targetId: target.value.id,
    departureAt: departureAt().toISOString(),
    ignoredBenchIds: [...ignoredBenchIds.value],
  }
}

async function loadPreview() {
  previewAbort?.abort()
  previewError.value = ''
  const body = request()
  if (!body || !isAuthenticated.value) {
    preview.value = null
    return
  }
  previewAbort = new AbortController()
  previewLoading.value = true
  try {
    preview.value = await previewTrip(body, previewAbort.signal)
  } catch (error) {
    if ((error as Error).name === 'AbortError') return
    preview.value = null
    previewError.value = error instanceof ApiError && error.isUnauthenticated ? t('auth.sessionExpired') : (error as Error).message
  } finally {
    previewLoading.value = false
  }
}

watch([start, target, departureMode, departureInput, ignoredBenches, isAuthenticated], loadPreview)

async function toggleBench(stop: TripStop, ignored: boolean) {
  await setBenchIgnored({ id: stop.benchId, name: stop.benchName }, ignored)
}

// Both lists in driving order, each bench with its state.
const benchRows = computed(() => {
  if (!preview.value) return []
  return [
    ...preview.value.stops.map((stop) => ({ stop, ignored: false })),
    ...preview.value.ignoredStops.map((stop) => ({ stop, ignored: true })),
  ].sort((a, b) => (a.stop.expectedArrivalAt ?? '').localeCompare(b.stop.expectedArrivalAt ?? ''))
})

// --- offer -------------------------------------------------------------------------
const offering = ref(false)

async function offer() {
  const body = request()
  if (!body || !target.value) return
  offering.value = true
  try {
    const trip = await offerTrip(body)
    await recordTarget(target.value)
    toast.success(t('drive.offered', { target: placeLabel(trip.target), count: trip.stops.length }))
    resetTrip() // offered: the next visit starts a new trip
    await router.push('/trips')
  } catch (error) {
    toast.error(error instanceof ApiError && error.isUnauthenticated ? t('auth.sessionExpired') : (error as Error).message)
  } finally {
    offering.value = false
  }
}

function resetTrip() {
  target.value = null
  targetQuery.value = ''
  departureMode.value = 'now'
  departureInput.value = defaultDepartureInput()
}

// Back on the tab: the entered trip is still there, its times are recalculated ("now").
let firstActivation = true
onActivated(() => {
  if (firstActivation) firstActivation = false
  else void loadPreview()
})

/** Why "Offer trip" is disabled — shown under it, so a missing piece isn't a riddle. */
const offerBlocker = computed(() => {
  if (!isAuthenticated.value || preview.value) return '' // the login hint is on top
  if (!start.value) return locating.value ? t('drive.offerLocating') : t('drive.offerNeedsStart')
  if (!target.value) return t('drive.offerNeedsTarget')
  if (!departureValid.value) return t('drive.offerNeedsTime')
  if (previewLoading.value) return t('drive.offerCalculating')
  return t('drive.offerNoPreview')
})

// For problem reports: what the driver sees right now. The start (often the home) only with consent.
const placeRef = (p: { id: string; name: string; parentName?: string | null } | null) => p && { id: p.id, name: placeLabel(p) }
const unregisterDiagnostics = registerDiagnostics('drive', ({ includeLocation }) => ({
  startId: startId.value === CURRENT_LOCATION ? CURRENT_LOCATION : 'start-point',
  start: includeLocation ? start.value : start.value ? 'set' : null,
  locating: locating.value,
  startError: startError.value || undefined,
  target: placeRef(target.value),
  targetQuery: targetQuery.value,
  candidates: { count: candidates.value.length, loading: candidatesLoading.value, error: candidatesError.value || undefined },
  departure: { mode: departureMode.value, input: departureInput.value, valid: departureValid.value },
  ignoredBenchIds: [...ignoredBenchIds.value],
  preview: preview.value && {
    routing: preview.value.routing,
    target: placeRef(preview.value.target),
    distanceMeters: preview.value.distanceMeters,
    expectedArrivalAt: preview.value.expectedArrivalAt,
    stops: preview.value.stops.map((s) => ({ benchId: s.benchId, benchName: s.benchName, detourMeters: s.detourMeters, eta: s.expectedArrivalAt })),
    ignoredStops: preview.value.ignoredStops.map((s) => ({ benchId: s.benchId, benchName: s.benchName })),
    routePoints: preview.value.route?.length ?? 0,
  },
  previewLoading: previewLoading.value,
  previewError: previewError.value || undefined,
  offerBlocker: offerBlocker.value || undefined,
}))

onBeforeUnmount(() => {
  candidatesAbort?.abort()
  previewAbort?.abort()
  unregisterDiagnostics()
})

const minutes = (seconds: number) => Math.max(1, Math.round(seconds / 60))
/** Times in the preview are always set (it is the driver's own calculation). */
const time = (iso: string | null) => (iso ? d(new Date(iso), 'time') : '')
</script>

<template>
  <v-container class="pa-3 drive">
    <v-alert v-if="!isAuthenticated" type="info" variant="tonal" class="mb-3">
      {{ $t('drive.loginHint') }}
      <template #append>
        <v-btn color="primary" variant="flat" @click="login(locale)">{{ $t('auth.login') }}</v-btn>
      </template>
    </v-alert>

    <!-- 1. Start -->
    <v-card class="mb-3" :title="$t('drive.start')" prepend-icon="mdi-home-map-marker">
      <v-card-text>
        <v-select
          v-model="startId"
          :items="startOptions"
          item-title="name"
          item-value="id"
          :label="$t('drive.startLabel')"
          :loading="locating"
          :error-messages="startError"
          hide-details="auto"
          data-testid="start-select"
        >
          <template #item="{ item, props: itemProps }">
            <v-list-item v-bind="itemProps" :prepend-icon="item.icon" />
          </template>
        </v-select>
        <v-btn variant="text" size="small" prepend-icon="mdi-pencil" class="mt-1 px-1" to="/start-points">
          {{ $t('drive.manageStartPoints') }}
        </v-btn>
      </v-card-text>
    </v-card>

    <!-- 2. Target -->
    <v-card class="mb-3" :title="$t('drive.target')" prepend-icon="mdi-flag-checkered">
      <v-card-text>
        <div v-if="reachableSuggestions.length" class="mb-2" data-testid="target-suggestions">
          <div class="text-caption text-medium-emphasis mb-1">{{ $t('drive.suggestions') }}</div>
          <v-chip
            v-for="s in reachableSuggestions"
            :key="s.place.id"
            :color="target?.id === s.place.id ? 'primary' : undefined"
            :variant="target?.id === s.place.id ? 'flat' : 'tonal'"
            class="mr-1 mb-1"
            @click="target = toTarget(s.place)"
          >
            {{ placeLabel(s.place) }}
          </v-chip>
        </div>
        <v-autocomplete
          :model-value="target?.id ?? null"
          :items="searchItems"
          :search="targetQuery"
          no-filter
          :label="$t('drive.searchTarget')"
          :loading="candidatesLoading"
          :disabled="!start"
          :error-messages="candidatesError"
          :no-data-text="candidatesLoading ? $t('drive.placesLoading') : $t('drive.noPlaces')"
          prepend-inner-icon="mdi-magnify"
          hide-details="auto"
          auto-select-first
          data-testid="target-search"
          @update:search="onTargetSearch"
          @update:model-value="chooseCandidate"
        >
          <!-- Places of the same name ("Mühlhausen" twice) come with their nearest town. -->
          <template #item="{ props: itemProps, item }">
            <v-list-item
              v-bind="itemProps"
              :subtitle="item.place.near ? $t('drive.near', { name: item.place.near.name, km: item.place.near.distanceKm }) : undefined"
            />
          </template>
        </v-autocomplete>
      </v-card-text>
    </v-card>

    <!-- 3. Departure -->
    <v-card class="mb-3" :title="$t('drive.departure')" prepend-icon="mdi-clock-outline">
      <v-card-text>
        <v-chip-group v-model="departureMode" mandatory selected-class="text-primary" column>
          <v-chip value="now" filter>{{ $t('drive.now') }}</v-chip>
          <v-chip value="in15" filter>{{ $t('drive.in15') }}</v-chip>
          <v-chip value="in60" filter>{{ $t('drive.in60') }}</v-chip>
          <v-chip value="at" filter>{{ $t('drive.at') }}</v-chip>
        </v-chip-group>
        <v-text-field
          v-if="departureMode === 'at'"
          v-model="departureInput"
          type="datetime-local"
          :label="$t('drive.departureTime')"
          :error-messages="departureValid ? [] : [$t('drive.departureInPast')]"
          hide-details="auto"
          class="mt-2"
        />
      </v-card-text>
    </v-card>

    <!-- 4. Preview: benches on the way -->
    <v-card v-if="start && target" class="mb-3" :title="$t('drive.preview')" prepend-icon="mdi-map-marker-path">
      <v-card-text>
        <v-progress-linear v-if="previewLoading" indeterminate class="mb-2" />
        <v-alert v-if="previewError" type="error" variant="tonal" class="mb-2">{{ previewError }}</v-alert>
        <template v-if="preview">
          <TripPreviewMap
            :start="start"
            :target="toPosition(preview.target.location)"
            :stops="preview.stops"
            :ignored-stops="preview.ignoredStops"
            :route="preview.route?.map(toPosition)"
            class="mb-3"
            @toggle="toggleBench"
          />
          <p class="text-body-2 mb-2" data-testid="trip-summary">
            {{
              $t('drive.summary', {
                km: formatKm(preview.distanceMeters),
                minutes: minutes(preview.expectedDurationSeconds),
                time: time(preview.expectedArrivalAt),
              })
            }}
          </p>
          <p class="text-body-2 font-weight-medium mb-1" data-testid="bench-count">
            {{ $t('drive.benchCount', { count: preview.stops.length }, preview.stops.length) }}
          </p>
          <v-list density="compact" class="pa-0" data-testid="bench-list">
            <v-list-item v-for="row in benchRows" :key="row.stop.benchId" class="px-0" :class="{ 'text-disabled': row.ignored }">
              <template #prepend>
                <v-icon
                  :icon="row.ignored ? 'mdi-eye-off' : benchTypeStyle(row.stop.benchType).icon"
                  :color="row.ignored ? undefined : benchTypeStyle(row.stop.benchType).color"
                  :title="$t(`benchType.${row.stop.benchType}`)"
                />
              </template>
              <v-list-item-title>{{ row.stop.benchName }}</v-list-item-title>
              <v-list-item-subtitle>
                {{ $t('drive.benchEta', { time: time(row.stop.expectedArrivalAt), detour: row.stop.detourMeters }) }}
              </v-list-item-subtitle>
              <template #append>
                <v-switch
                  :model-value="!row.ignored"
                  color="primary"
                  density="compact"
                  hide-details
                  :aria-label="$t('drive.offerAt', { bench: row.stop.benchName })"
                  @update:model-value="toggleBench(row.stop, !$event)"
                />
              </template>
            </v-list-item>
          </v-list>
          <p class="text-caption text-medium-emphasis mt-1">{{ $t('drive.routingHint') }}</p>
        </template>
      </v-card-text>
    </v-card>

    <v-btn
      block
      size="large"
      color="primary"
      prepend-icon="mdi-car-arrow-right"
      :disabled="!preview || !isAuthenticated"
      :loading="offering"
      data-testid="offer-trip"
      @click="offer"
    >
      {{ $t('drive.offer') }}
    </v-btn>
    <p v-if="offerBlocker" class="text-caption text-medium-emphasis text-center mt-2" data-testid="offer-blocker">{{ offerBlocker }}</p>
  </v-container>
</template>

<style scoped>
.drive {
  max-width: 640px;
}
</style>

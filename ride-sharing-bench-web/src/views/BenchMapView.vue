<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { getBench, listBenches } from '../api/benches'
import type { Bench } from '../api/client'
import { regionDetail } from '../api/regions'
import { isAuthenticated } from '../auth/authService'
import BenchFormDialog from '../components/BenchFormDialog.vue'
import BenchMap, { type MapScope } from '../components/BenchMap.vue'
import RegionScopeBar from '../components/RegionScopeBar.vue'
import { regionScope, scopeRegionId } from '../composables/useRegionScope'
import { useToast } from '../composables/useToast'

const { t } = useI18n()
const toast = useToast()
const route = useRoute()
const router = useRouter()

const benches = ref<Bench[]>([])
const total = ref(0)
const formOpen = ref(false)
/** null: create a new bench (the + button); otherwise the bench being edited. */
const editing = ref<Bench | null>(null)

function create() {
  editing.value = null
  formOpen.value = true
}

function edit(bench: Bench) {
  editing.value = bench
  formOpen.value = true
}

/** Upper bound for now; a bounding-box query (only what the map shows) replaces this later. */
const MAX_PAGES = 50
const PAGE_SIZE = 100 // the backend's maximum page size
/** A bench's targets lie within this distance (the editor's radius) — the focus view shows it. */
const TARGET_RANGE_METERS = 20_000

// All active benches in the region, page by page (hundreds are fine with clustering).
let loadRun = 0
async function load() {
  const run = ++loadRun
  try {
    const all: Bench[] = []
    let page = 0
    let totalPages = 1
    while (page < totalPages && page < MAX_PAGES) {
      const result = await listBenches({ page, size: PAGE_SIZE, status: 'ACTIVE', region: scopeRegionId.value ?? undefined })
      if (run !== loadRun) return // the region changed meanwhile
      all.push(...result.content)
      totalPages = result.totalPages
      total.value = result.totalElements
      page++
    }
    benches.value = all
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  }
}

// --- scope: the region's outline ------------------------------------------------------------
const outline = ref<{ id: string; outline: string | null; approximate: boolean } | null>(null)

const scope = computed<MapScope | null>(() => {
  const { region, state } = regionScope.value
  const selected = region ?? state
  if (!selected) return null
  const circle =
    region?.kind === 'RADIUS' && region.radiusMeters
      ? { latitude: region.latitude, longitude: region.longitude, radiusMeters: region.radiusMeters }
      : null
  const known = outline.value?.id === selected.id ? outline.value : null
  return { id: selected.id, bounds: selected.bounds, circle, outline: known?.outline, approximate: known?.approximate }
})

let outlineAbort: AbortController | undefined
async function loadOutline() {
  outlineAbort?.abort()
  const id = scopeRegionId.value
  if (!id || regionScope.value.region?.kind === 'RADIUS') return
  outlineAbort = new AbortController()
  try {
    const detail = await regionDetail(id, outlineAbort.signal)
    outline.value = { id, outline: detail.outline ?? null, approximate: detail.approximate }
  } catch {
    // no outline: the map still fits the region's box
  }
}

// --- focus: "show on map" from the list -------------------------------------------------------
const focus = shallowRef<Bench | null>(null)

async function loadFocus() {
  const id = typeof route.query.bench === 'string' ? route.query.bench : null
  if (!id) {
    focus.value = null
    return
  }
  try {
    focus.value = benches.value.find((b) => b.id === id) ?? (await getBench(id))
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  }
}

watch(() => route.query.bench, loadFocus)
// Another region: load it and leave the focused bench.
watch(scopeRegionId, () => {
  if (route.query.bench) router.replace({ query: {} })
  benches.value = [] // not in the new region (and the map fits to the new ones)
  load()
  loadOutline()
})

onMounted(() => {
  loadFocus()
  load()
  loadOutline()
})
</script>

<template>
  <div class="map-view">
    <RegionScopeBar class="map-view__scope" />
    <div class="map-view__map">
      <BenchMap
        :benches="benches"
        :editable="isAuthenticated"
        :scope="scope"
        :focus="focus"
        :focus-radius-meters="TARGET_RANGE_METERS"
        @edit="edit"
      />
      <v-chip v-if="total > benches.length" class="map-info" color="surface" variant="elevated" size="small">
        {{ $t('bench.shownOnMap', { shown: benches.length, total }) }}
      </v-chip>
      <v-chip
        v-else-if="scope?.approximate"
        class="map-info"
        color="surface"
        variant="elevated"
        size="small"
        prepend-icon="mdi-information-outline"
        data-testid="scope-approximate"
      >
        {{ $t('region.approximate') }}
      </v-chip>
      <v-btn v-if="isAuthenticated" class="map-fab" color="primary" icon="mdi-plus" size="large" :title="$t('bench.add')" @click="create" />
    </div>
    <BenchFormDialog v-model="formOpen" :bench="editing" @saved="load" />
  </div>
</template>

<style scoped>
.map-view {
  display: flex;
  flex-direction: column;
  /* v-main exposes the space taken by app bar / bottom navigation as CSS variables. */
  height: calc(100dvh - var(--v-layout-top, 0px) - var(--v-layout-bottom, 0px));
}
.map-view__scope {
  padding: 8px 12px;
  flex: 0 0 auto;
}
.map-view__map {
  position: relative;
  flex: 1 1 auto;
  min-height: 0;
}
.map-info {
  position: absolute;
  top: 12px;
  left: 56px;
  z-index: 1;
}
.map-fab {
  position: absolute;
  right: 24px;
  bottom: 24px;
  z-index: 1;
}
</style>

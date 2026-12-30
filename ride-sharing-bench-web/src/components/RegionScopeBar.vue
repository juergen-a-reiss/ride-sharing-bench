<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDisplay } from 'vuetify'
import type { Country, Region, Subdivision } from '../api/client'
import { countries as loadCountries, searchRegions, subdivisions as loadSubdivisions } from '../api/regions'
import { regionScope, regionSearch, resetRegionSearch, setCountry, setRegion, setState } from '../composables/useRegionScope'
import { useToast } from '../composables/useToast'

/**
 * Where the user works: country -> state (Bundesland, Kanton, ...) -> area or circle. The
 * choice is global (list, map, new benches) and kept across visits. Small screens: a
 * summary that opens the fields.
 */
const { t, locale } = useI18n()
const { mobile } = useDisplay()
const toast = useToast()

const countries = ref<Country[]>([])
const subdivisions = ref<Subdivision[]>([])
const expanded = ref(false)

const collator = computed(() => new Intl.Collator(locale.value, { sensitivity: 'base' }))
const countryName = (code: string) => new Intl.DisplayNames([locale.value], { type: 'region' }).of(code) ?? code

// Names in the user's language, alphabetically (only Germany for now).
const countryItems = computed(() =>
  countries.value.map((c) => ({ value: c.code, title: countryName(c.code) })).sort((a, b) => collator.value.compare(a.title, b.title)),
)
const country = computed(() => countries.value.find((c) => c.code === regionScope.value.country))
const subdivisionLabel = computed(() => t(`region.subdivision.${country.value?.subdivisionType ?? 'STATE'}`))
const subdivisionItems = computed(() => [...subdivisions.value].sort((a, b) => collator.value.compare(a.name, b.name)))

async function loadStates() {
  try {
    subdivisions.value = await loadSubdivisions(regionScope.value.country)
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  }
}

onMounted(async () => {
  try {
    countries.value = await loadCountries()
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  }
  await loadStates()
})
watch(() => regionScope.value.country, loadStates)

// --- area / circle search ----------------------------------------------------------------
const query = ref('')
/** Clearing with (x) sets the search text to null (its type says string): would break `.trim()`. */
const onSearch = (text: string | null | undefined) => (query.value = text ?? '')
const searching = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined
let abort: AbortController | undefined

async function runSearch(text: string) {
  abort?.abort()
  abort = new AbortController()
  searching.value = true
  try {
    const found = await searchRegions(text, regionScope.value.country, regionScope.value.state?.id ?? null, abort.signal)
    regionSearch.value = { text, results: found.regions, complete: found.complete }
  } catch (e) {
    if ((e as Error).name !== 'AbortError') toast.error(t('error.generic', { message: (e as Error).message }))
  } finally {
    searching.value = false
  }
}

watch(query, (text) => {
  clearTimeout(timer)
  // Too short, or the field showing the chosen region: keep the last suggestions — the menu
  // offers what the user typed before, not just what they picked.
  if (!text || text.trim().length < 2 || text === regionScope.value.region?.name) return
  timer = setTimeout(() => runSearch(text), 300)
})

/** Opening the menu after a reload (or in the other view): fetch the last search again. */
function onMenu(open: boolean) {
  const { text, results } = regionSearch.value
  if (open && !results.length && text && !searching.value) runSearch(text)
}

/** "Landkreis · Bayern", "20 km Umkreis". */
function describe(region: Region): string {
  const kind =
    region.kind === 'RADIUS'
      ? t('region.radius', { km: Math.round((region.radiusMeters ?? 0) / 100) / 10 })
      : t(`region.kind.${region.kind}`)
  // Same name, kind and context as another result: the nearest town tells them apart.
  const near = region.near ? t('region.near', { name: region.near.name, km: region.near.distanceKm }) : null
  return [kind, region.context, near].filter(Boolean).join(' · ')
}

const selectedRegion = computed({
  get: () => regionScope.value.region,
  set: (region: Region | null) => {
    setRegion(region)
    if (!region) resetRegionSearch() // (x): start afresh
  },
})
const selectedState = computed({
  get: () => regionScope.value.state?.id ?? null,
  set: (id: string | null) => setState(subdivisions.value.find((s) => s.id === id) ?? null),
})
const selectedCountry = computed({ get: () => regionScope.value.country, set: setCountry })

const regionItems = computed(() => {
  const selected = regionScope.value.region
  const results = regionSearch.value.results
  return selected && !results.some((r) => r.id === selected.id) ? [selected, ...results] : results
})

/** Small screens: "Bayern › Würzburg (20 km)" — or the country. */
const summary = computed(() => {
  const { state, region } = regionScope.value
  const parts = [state?.name ?? countryName(regionScope.value.country)]
  if (region) parts.push(region.kind === 'RADIUS' ? `${region.name} (${describe(region)})` : region.name)
  return parts.join(' › ')
})
</script>

<template>
  <div class="region-bar" data-testid="region-bar">
    <v-btn
      v-if="mobile"
      variant="tonal"
      prepend-icon="mdi-map-marker-radius"
      :append-icon="expanded ? 'mdi-chevron-up' : 'mdi-chevron-down'"
      class="text-none region-bar__summary"
      block
      data-testid="region-summary"
      @click="expanded = !expanded"
    >
      <span class="text-truncate">{{ summary }}</span>
    </v-btn>
    <v-expand-transition>
      <div v-show="!mobile || expanded" class="region-bar__fields" :class="{ 'region-bar__fields--stacked mt-2': mobile }">
        <v-select
          v-model="selectedCountry"
          :items="countryItems"
          :label="$t('region.country')"
          density="compact"
          hide-details
          class="region-bar__country"
          data-testid="region-country"
        />
        <v-select
          v-model="selectedState"
          :items="subdivisionItems"
          item-title="name"
          item-value="id"
          :label="subdivisionLabel"
          :placeholder="$t('region.all')"
          persistent-placeholder
          clearable
          density="compact"
          hide-details
          class="region-bar__state"
          data-testid="region-state"
        />
        <v-autocomplete
          v-model="selectedRegion"
          :search="query"
          @update:search="onSearch"
          @update:menu="onMenu"
          :items="regionItems"
          item-title="name"
          item-value="id"
          return-object
          no-filter
          clearable
          :loading="searching"
          :label="$t('region.area')"
          :placeholder="$t('region.areaHint')"
          persistent-placeholder
          :no-data-text="query.trim().length < 2 ? $t('region.areaHint') : $t('region.noResults')"
          prepend-inner-icon="mdi-magnify"
          density="compact"
          hide-details
          class="region-bar__area"
          data-testid="region-area"
        >
          <template #item="{ props: itemProps, item }">
            <v-list-item v-bind="itemProps" :subtitle="describe(item)">
              <template #prepend>
                <v-icon :icon="item.kind === 'RADIUS' ? 'mdi-circle-outline' : 'mdi-vector-polygon'" />
              </template>
            </v-list-item>
          </template>
          <template #selection="{ item }">
            <span class="region-bar__selection">{{ item.name }}<span class="text-medium-emphasis"> · {{ describe(item) }}</span></span>
          </template>
          <template v-if="!regionSearch.complete" #append-item>
            <div class="text-caption text-medium-emphasis px-4 py-2" data-testid="region-incomplete">{{ $t('region.incomplete') }}</div>
          </template>
        </v-autocomplete>
      </div>
    </v-expand-transition>
  </div>
</template>

<style scoped>
.region-bar__fields {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}
.region-bar__country {
  flex: 0 1 180px;
  min-width: 150px;
}
.region-bar__state {
  flex: 0 1 240px;
  min-width: 180px;
}
.region-bar__area {
  flex: 1 1 320px;
  min-width: 240px;
  max-width: 520px;
}
/* One line: a long name ("Landkreis Rhön-Grabfeld · Landkreis · Bayern") is cut, not wrapped. */
.region-bar__area :deep(.v-field__input) {
  flex-wrap: nowrap;
}
.region-bar__area :deep(.v-autocomplete__selection) {
  min-width: 0;
  max-width: calc(100% - 4px);
}
.region-bar__selection {
  display: block;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.region-bar__fields--stacked > * {
  flex: 1 1 100%;
  max-width: none;
}
.region-bar__summary :deep(.v-btn__content) {
  min-width: 0;
}
</style>

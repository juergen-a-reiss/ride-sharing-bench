<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { useDisplay } from 'vuetify'
import { deleteBench, listBenches } from '../api/benches'
import { BENCH_STATUSES, type Bench, type BenchStatus, type BenchType } from '../api/client'
import { isAuthenticated } from '../auth/authService'
import BenchFormDialog from '../components/BenchFormDialog.vue'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import RegionScopeBar from '../components/RegionScopeBar.vue'
import { scopeRegionId } from '../composables/useRegionScope'
import { placeLabel } from '../components/benchForm'
import { BENCH_TYPE_STYLES, BENCH_TYPES } from '../components/benchTypes'
import { useToast } from '../composables/useToast'

const { t, d } = useI18n()
const toast = useToast()
const { mobile } = useDisplay()
const router = useRouter()

/** Centred on the map, zoomed to its 20 km target range. */
function showOnMap(bench: Bench) {
  router.push({ name: 'map', query: { bench: bench.id } })
}

const items = ref<Bench[]>([])
const total = ref(0)
const loading = ref(false)
const status = ref<BenchStatus | null>(null)
const types = ref<BenchType[]>([])
const search = ref('')
let searchTimer: ReturnType<typeof setTimeout> | undefined

// Table options as reported by v-data-table-server (1-based page).
interface TableOptions {
  page: number
  itemsPerPage: number
  sortBy: { key: string; order?: boolean | 'asc' | 'desc' }[]
}
const options = ref<TableOptions>({ page: 1, itemsPerPage: 20, sortBy: [] })

const headers = computed(() => [
  { title: t('bench.name'), key: 'name', sortable: true },
  { title: t('bench.city'), key: 'city', sortable: false },
  { title: t('bench.targets'), key: 'targets', sortable: false },
  { title: t('bench.status'), key: 'status', sortable: false },
  { title: t('bench.modifiedAt'), key: 'modifiedAt', sortable: false },
  // "Show on map" for everyone; modifying controls only when logged in (the backend enforces it anyway).
  { title: '', key: 'actions', sortable: false, align: 'end' as const },
])
const statusItems = computed(() => BENCH_STATUSES.map((value) => ({ value, title: t(`status.${value}`) })))
const typeItems = computed(() =>
  BENCH_TYPES.map((value) => ({ value, title: t(`benchType.${value}`), icon: BENCH_TYPE_STYLES[value].icon, color: BENCH_TYPE_STYLES[value].color })),
)
const statusColor: Record<BenchStatus, string> = { PLANNED: 'info', ACTIVE: 'success', INACTIVE: 'warning', RETIRED: 'grey' }

async function load(newOptions?: TableOptions) {
  if (newOptions) options.value = newOptions
  const { page, itemsPerPage, sortBy } = options.value
  const sort = sortBy[0] ? `${sortBy[0].key},${sortBy[0].order === 'desc' ? 'desc' : 'asc'}` : undefined
  loading.value = true
  try {
    const result = await listBenches({ page: page - 1, size: itemsPerPage, sort, status: status.value ?? undefined, type: types.value, q: search.value.trim(), region: scopeRegionId.value ?? undefined })
    items.value = result.content
    total.value = result.totalElements
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  } finally {
    loading.value = false
  }
}

watch([status, types, scopeRegionId], () => load({ ...options.value, page: 1 }))
// Debounced: one request after typing pauses, not one per key.
watch(search, () => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => load({ ...options.value, page: 1 }), 300)
})

// Create / edit
const formOpen = ref(false)
const editing = ref<Bench | null>(null)
function openCreate() {
  editing.value = null
  formOpen.value = true
}
function openEdit(bench: Bench) {
  editing.value = bench
  formOpen.value = true
}

// Delete
const deleteOpen = ref(false)
const deleting = ref<Bench | null>(null)
const deleteBusy = ref(false)
function askDelete(bench: Bench) {
  deleting.value = bench
  deleteOpen.value = true
}
async function confirmDelete() {
  if (!deleting.value) return
  deleteBusy.value = true
  try {
    await deleteBench(deleting.value.id)
    toast.success(t('bench.deleted'))
    deleteOpen.value = false
    await load()
  } catch (e) {
    toast.error(t('error.generic', { message: (e as Error).message }))
  } finally {
    deleteBusy.value = false
  }
}
</script>

<template>
  <v-container fluid>
    <RegionScopeBar class="mb-4" />
    <div class="d-flex flex-wrap align-center ga-4 mb-4">
      <v-select
        v-model="status"
        :items="statusItems"
        :label="$t('bench.status')"
        :placeholder="$t('filter.allStatuses')"
        persistent-placeholder
        clearable
        hide-details
        density="compact"
        class="status-filter"
      />
      <v-select
        v-model="types"
        :items="typeItems"
        :label="$t('bench.type')"
        :placeholder="$t('filter.allTypes')"
        persistent-placeholder
        multiple
        clearable
        hide-details
        density="compact"
        class="type-filter"
        data-testid="bench-type-filter"
      >
        <template #selection="{ item, index }">
          <v-icon v-if="types.length > 1" :icon="item.icon" :color="item.color" size="small" class="mr-1" :title="item.title" />
          <span v-else-if="index === 0">{{ item.title }}</span>
        </template>
        <template #item="{ props: itemProps, item }">
          <v-list-item v-bind="itemProps">
            <template #prepend="{ isSelected }">
              <v-checkbox-btn :model-value="isSelected" />
              <v-icon :icon="item.icon" :color="item.color" class="ml-1" />
            </template>
          </v-list-item>
        </template>
      </v-select>
      <v-text-field
        v-model="search"
        :label="$t('filter.search')"
        prepend-inner-icon="mdi-magnify"
        clearable
        hide-details
        density="compact"
        class="search-filter"
        data-testid="bench-search"
        @click:clear="search = ''"
      />
      <v-spacer />
      <v-btn v-if="isAuthenticated" color="primary" prepend-icon="mdi-plus" @click="openCreate">{{ $t('bench.add') }}</v-btn>
    </div>

    <v-data-table-server
      :headers="headers"
      :items="items"
      :items-length="total"
      :loading="loading"
      :items-per-page="options.itemsPerPage"
      :items-per-page-options="[10, 20, 50, 100]"
      :no-data-text="$t('bench.empty')"
      item-value="id"
      :mobile="mobile"
      @update:options="load"
    >
      <template #[`item.name`]="{ item }">
        <span class="d-inline-flex align-center">
          <v-icon
            :icon="BENCH_TYPE_STYLES[item.type].icon"
            :color="BENCH_TYPE_STYLES[item.type].color"
            :title="$t(`benchType.${item.type}`)"
            size="small"
            class="mr-2"
            data-testid="bench-type-icon"
          />
          {{ item.name }}
        </span>
      </template>
      <template #[`item.city`]="{ item }">
        {{ [item.address?.postalCode, item.address?.city].filter(Boolean).join(' ') }}
      </template>
      <template #[`item.targets`]="{ item }">
        <v-chip v-if="item.direction" size="small" color="orange-darken-4" variant="tonal" prepend-icon="mdi-arrow-decision" class="mr-1 my-1">
          {{ $t('bench.towards', { name: placeLabel(item.direction) }) }}
        </v-chip>
        <v-chip v-for="target in item.targets" :key="target.id" size="small" class="mr-1 my-1">{{ placeLabel(target) }}</v-chip>
      </template>
      <template #[`item.status`]="{ item }">
        <v-chip :color="statusColor[item.status]" size="small" variant="tonal">{{ $t(`status.${item.status}`) }}</v-chip>
      </template>
      <template #[`item.modifiedAt`]="{ item }">
        {{ d(new Date(item.modifiedAt), 'short') }}
      </template>
      <template #[`item.actions`]="{ item }">
        <span class="text-no-wrap">
          <v-btn icon="mdi-map-search" variant="text" size="small" :title="$t('bench.showOnMap')" :aria-label="$t('bench.showOnMap')" @click="showOnMap(item)" />
          <template v-if="isAuthenticated">
            <v-btn icon="mdi-pencil" variant="text" size="small" :title="$t('action.edit')" @click="openEdit(item)" />
            <v-btn icon="mdi-delete" variant="text" size="small" :title="$t('action.delete')" @click="askDelete(item)" />
          </template>
        </span>
      </template>
    </v-data-table-server>

    <BenchFormDialog v-model="formOpen" :bench="editing" @saved="load()" />
    <ConfirmDialog
      v-model="deleteOpen"
      :title="$t('bench.deleteTitle')"
      :text="$t('bench.deleteText', { name: deleting?.name ?? '' })"
      :confirm-text="$t('action.delete')"
      :loading="deleteBusy"
      @confirm="confirmDelete"
    />
  </v-container>
</template>

<style scoped>
.search-filter {
  max-width: 320px;
  min-width: 200px;
}
.type-filter {
  min-width: 220px;
  max-width: 300px;
}
.status-filter {
  min-width: 200px;
  max-width: 260px;
}
</style>

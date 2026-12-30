<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import PointPickerMap from '../components/PointPickerMap.vue'
import { useToast } from '../composables/useToast'
import { deleteStartPoint, saveStartPoint, startPoints, type StartPoint } from '../storage/driverStore'
import { currentPosition, type Position } from '../utils/geolocation'

const { t } = useI18n()
const toast = useToast()

// Kept on the phone only — see storage/driverStore.ts.
const editing = ref<{ id?: string; name: string; point: Position | null } | null>(null)
const locating = ref(false)

const canSave = computed(() => !!editing.value && editing.value.name.trim().length > 0 && editing.value.point !== null)

function add() {
  editing.value = { name: '', point: null }
}

function edit(point: StartPoint) {
  editing.value = { id: point.id, name: point.name, point: { latitude: point.latitude, longitude: point.longitude } }
}

async function useMyPosition() {
  if (!editing.value) return
  locating.value = true
  try {
    editing.value.point = await currentPosition()
  } catch {
    toast.error(t('drive.locationFailed'))
  } finally {
    locating.value = false
  }
}

async function save() {
  if (!editing.value?.point || !canSave.value) return
  const { id, name, point } = editing.value
  await saveStartPoint({ id, name: name.trim(), latitude: point.latitude, longitude: point.longitude })
  toast.success(t('startPoints.saved', { name: name.trim() }))
  editing.value = null
}

async function remove(point: StartPoint) {
  await deleteStartPoint(point.id)
  toast.success(t('startPoints.deleted', { name: point.name }))
}
</script>

<template>
  <v-container class="pa-3 start-points">
    <v-card v-if="editing" class="mb-3" :title="editing.id ? $t('startPoints.edit') : $t('startPoints.add')">
      <v-card-text>
        <v-text-field
          v-model="editing.name"
          :label="$t('startPoints.name')"
          :placeholder="$t('startPoints.namePlaceholder')"
          maxlength="60"
          autofocus
          class="mb-2"
          data-testid="start-point-name"
        />
        <p class="text-caption text-medium-emphasis mb-2">{{ $t('startPoints.pickHint') }}</p>
        <PointPickerMap v-model="editing.point" />
        <v-btn variant="tonal" prepend-icon="mdi-crosshairs-gps" class="mt-2" :loading="locating" @click="useMyPosition">
          {{ $t('startPoints.myPosition') }}
        </v-btn>
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn @click="editing = null">{{ $t('action.cancel') }}</v-btn>
        <v-btn color="primary" variant="flat" :disabled="!canSave" data-testid="save-start-point" @click="save">
          {{ $t('action.save') }}
        </v-btn>
      </v-card-actions>
    </v-card>

    <v-list v-else lines="two" class="mb-3" data-testid="start-point-list">
      <v-list-item prepend-icon="mdi-crosshairs-gps" :title="$t('drive.currentLocation')" :subtitle="$t('startPoints.currentHint')" />
      <v-list-item v-for="point in startPoints" :key="point.id" prepend-icon="mdi-map-marker" :title="point.name" @click="edit(point)">
        <v-list-item-subtitle>{{ point.latitude.toFixed(4) }}, {{ point.longitude.toFixed(4) }}</v-list-item-subtitle>
        <template #append>
          <v-btn icon="mdi-delete" variant="text" :aria-label="$t('startPoints.delete', { name: point.name })" @click.stop="remove(point)" />
        </template>
      </v-list-item>
    </v-list>

    <v-btn v-if="!editing" block color="primary" prepend-icon="mdi-plus" data-testid="add-start-point" @click="add">
      {{ $t('startPoints.add') }}
    </v-btn>
    <p v-if="!editing" class="text-caption text-medium-emphasis mt-3">{{ $t('startPoints.privacy') }}</p>
  </v-container>
</template>

<style scoped>
.start-points {
  max-width: 640px;
}
</style>

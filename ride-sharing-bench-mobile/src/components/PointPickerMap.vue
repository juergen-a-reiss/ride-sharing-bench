<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { addBaseLayer, GERMANY_CENTER, GERMANY_ZOOM, L, tripEndIcon } from '../plugins/leaflet'
import type { Position } from '../utils/geolocation'

// Tap to set the point, drag the marker to correct it.
const point = defineModel<Position | null>({ required: true })

const container = ref<HTMLElement>()
let map: L.Map | undefined
let marker: L.Marker | undefined
/** The next change comes from a tap/drag on the map — don't move the view then. */
let changedOnMap = false

function setFromMap(lat: number, lng: number) {
  changedOnMap = true
  point.value = { latitude: lat, longitude: lng }
}

function show(position: Position | null, center: boolean) {
  if (!map) return
  if (!position) {
    marker?.remove()
    marker = undefined
    return
  }
  const latLng = L.latLng(position.latitude, position.longitude)
  if (!marker) {
    marker = L.marker(latLng, { icon: tripEndIcon('start'), draggable: true })
      .on('dragend', () => {
        const { lat, lng } = marker!.getLatLng()
        setFromMap(lat, lng)
      })
      .addTo(map)
  } else {
    marker.setLatLng(latLng)
  }
  if (center) map.setView(latLng, Math.max(map.getZoom(), 15))
}

onMounted(() => {
  map = L.map(container.value!, { zoomControl: false })
  addBaseLayer(map)
  map.setView(GERMANY_CENTER, GERMANY_ZOOM)
  map.on('click', (event: L.LeafletMouseEvent) => {
    setFromMap(event.latlng.lat, event.latlng.lng)
  })
  show(point.value, true)
})

// Center only for changes from outside (e.g. "my position"), not for taps on the map.
watch(point, (value) => {
  show(value, !changedOnMap)
  changedOnMap = false
})

onBeforeUnmount(() => map?.remove())
</script>

<template>
  <div ref="container" class="point-picker-map" data-testid="point-picker-map" />
</template>

<style scoped>
.point-picker-map {
  height: 280px;
  border-radius: 8px;
  z-index: 0;
}
</style>

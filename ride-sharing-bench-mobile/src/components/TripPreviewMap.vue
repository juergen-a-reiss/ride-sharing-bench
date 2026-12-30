<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { TripStop } from '../api/client'
import { addBaseLayer, BENCH_PANE, benchIcon, ensureBenchPane, L, tripEndIcon } from '../plugins/leaflet'
import { toPosition, type Position } from '../utils/geolocation'

// Start, target, the road route (with road routing; else a dashed straight line — the
// corridor model) and the benches on the way. Tapping a bench toggles whether the offer
// is shown there.
const props = defineProps<{
  start: Position
  target: Position
  stops: TripStop[]
  ignoredStops: TripStop[]
  route?: Position[] | null
}>()
const emit = defineEmits<{ toggle: [stop: TripStop, ignored: boolean] }>()

const container = ref<HTMLElement>()
let map: L.Map | undefined
let layer: L.LayerGroup | undefined

function render() {
  if (!map || !layer) return
  layer.clearLayers()
  const start = L.latLng(props.start.latitude, props.start.longitude)
  const target = L.latLng(props.target.latitude, props.target.longitude)
  const road = props.route?.map((p) => L.latLng(p.latitude, p.longitude)) ?? []
  if (road.length > 1) {
    L.polyline(road, { color: '#1565c0', weight: 4, opacity: 0.8, interactive: false, className: 'trip-route' }).addTo(layer)
  } else {
    L.polyline([start, target], { color: '#1565c0', weight: 3, dashArray: '6 6', opacity: 0.7, interactive: false, className: 'trip-line' }).addTo(layer)
  }
  L.marker(start, { icon: tripEndIcon('start'), interactive: false, keyboard: false }).addTo(layer)
  L.marker(target, { icon: tripEndIcon('target'), interactive: false, keyboard: false }).addTo(layer)

  const add = (stop: TripStop, ignored: boolean) => {
    const { latitude, longitude } = toPosition(stop.location)
    L.marker([latitude, longitude], { icon: benchIcon(stop.benchType, ignored), pane: BENCH_PANE, title: stop.benchName })
      .on('click', () => emit('toggle', stop, !ignored))
      .addTo(layer!)
  }
  props.stops.forEach((stop) => add(stop, false))
  props.ignoredStops.forEach((stop) => add(stop, true))

  map.fitBounds(L.latLngBounds([start, target, ...road]), { padding: [36, 36] })
}

onMounted(() => {
  map = L.map(container.value!, { zoomControl: false, attributionControl: true })
  addBaseLayer(map)
  ensureBenchPane(map)
  layer = L.layerGroup().addTo(map)
  render()
})

watch(() => [props.start, props.target, props.stops, props.ignoredStops, props.route], render)

onBeforeUnmount(() => map?.remove())
</script>

<template>
  <div ref="container" class="trip-preview-map" data-testid="trip-preview-map" />
</template>

<style scoped>
.trip-preview-map {
  height: 260px;
  border-radius: 8px;
  z-index: 0;
}
</style>

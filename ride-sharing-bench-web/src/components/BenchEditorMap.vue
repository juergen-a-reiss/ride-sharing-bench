<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, useTemplateRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BenchType, Bounds, Place, PlaceKind } from '../api/client'
import {
  addBaseLayer,
  BENCH_PANE,
  benchIcon,
  ensureBenchPane,
  GERMANY_CENTER,
  GERMANY_ZOOM,
  L,
  pulseBenchPin,
} from '../plugins/leaflet'
import { bearingDegrees, destinationPoint, DIRECTION_TOLERANCE_DEGREES, distanceMeters } from '../utils/geo'
import { textLabel } from '../utils/mapText'
import { placeLabel } from './benchForm'

/**
 * Bench location and targets on one map: click to place the bench (drag it to move),
 * click a place inside the radius to add or remove it as a target.
 */
const props = defineProps<{
  candidates: Place[]
  radiusMeters: number
  /** The bench's side of the road: drawn as a sector, with an arrow towards the place. */
  direction?: Place | null
  /** The pin shows the bench type. */
  type?: BenchType
  /** Without a location yet (a new bench): show this area first — the user's region. */
  initialBounds?: Bounds | null
}>()
const latitude = defineModel<number | null>('latitude', { required: true })
const longitude = defineModel<number | null>('longitude', { required: true })
const targets = defineModel<Place[]>('targets', { required: true })

const { t } = useI18n()
const container = useTemplateRef<HTMLDivElement>('container')
const locating = ref(false)

let map: L.Map | undefined
let benchMarker: L.Marker | undefined
let radiusCircle: L.Circle | undefined
let placesLayer: L.FeatureGroup | undefined
let directionLayer: L.LayerGroup | undefined
let resizeObserver: ResizeObserver | undefined

const COLORS = { candidate: '#546e7a', selected: '#2e7d32', tooFar: '#c62828' }
const RADIUS: Record<PlaceKind, number> = { CITY: 8, TOWN: 7, VILLAGE: 5, SUBURB: 4, QUARTER: 4 }

const round = (value: number) => Math.round(value * 1e6) / 1e6 // ~10 cm, plenty for a bench
const hasLocation = () => latitude.value != null && longitude.value != null

function setLocation(latlng: L.LatLng) {
  latitude.value = round(latlng.lat)
  longitude.value = round(latlng.lng)
}

function isTooFar(place: Place): boolean {
  if (!hasLocation() || place.location.latitude == null || place.location.longitude == null) return false
  return distanceMeters(latitude.value!, longitude.value!, place.location.latitude, place.location.longitude) > props.radiusMeters
}

function toggle(place: Place) {
  targets.value = targets.value.some((t) => t.id === place.id)
    ? targets.value.filter((t) => t.id !== place.id)
    : [...targets.value, place]
}

function renderBench() {
  if (!map) return
  if (!hasLocation()) {
    benchMarker?.remove()
    radiusCircle?.remove()
    benchMarker = radiusCircle = undefined
    return
  }
  const position = L.latLng(latitude.value!, longitude.value!)
  if (!benchMarker) {
    // Own pane above the target labels, own look: always visible where exactly the bench is.
    benchMarker = L.marker(position, { icon: benchIcon(props.type), pane: BENCH_PANE, draggable: true, title: t('bench.location') })
      .addTo(map)
    benchMarker.on('dragend', () => {
      if (!benchMarker) return
      setLocation(benchMarker.getLatLng())
      pulseBenchPin(benchMarker)
    })
  } else if (!benchMarker.getLatLng().equals(position)) {
    benchMarker.setLatLng(position)
    pulseBenchPin(benchMarker)
  }
  if (!radiusCircle) {
    radiusCircle = L.circle(position, {
      radius: props.radiusMeters,
      color: COLORS.selected,
      weight: 1.5,
      dashArray: '6 6',
      fillOpacity: 0.04,
      interactive: false,
    }).addTo(map)
  } else {
    radiusCircle.setLatLng(position).setRadius(props.radiusMeters)
  }
}

/** The sector of qualifying targets (± tolerance) and a labelled arrow towards the direction. */
function renderDirection() {
  if (!map || !directionLayer) return
  directionLayer.clearLayers()
  const direction = props.direction
  const { latitude: dLat, longitude: dLon } = direction?.location ?? {}
  if (!direction || !hasLocation() || dLat == null || dLon == null) return
  const bench = { latitude: latitude.value!, longitude: longitude.value! }
  const bearing = bearingDegrees(bench.latitude, bench.longitude, dLat, dLon)
  const sector: L.LatLngExpression[] = [[bench.latitude, bench.longitude]]
  for (let a = -DIRECTION_TOLERANCE_DEGREES; a <= DIRECTION_TOLERANCE_DEGREES; a += 5) {
    const p = destinationPoint(bench, bearing + a, props.radiusMeters)
    sector.push([p.latitude, p.longitude])
  }
  L.polygon(sector, { color: '#e65100', weight: 1, dashArray: '4 4', fillOpacity: 0.07, interactive: false }).addTo(directionLayer)
  // The arrow ends at the radius (the direction place itself may lie further away).
  const end = destinationPoint(bench, bearing, Math.min(props.radiusMeters * 0.8, distanceMeters(bench.latitude, bench.longitude, dLat, dLon)))
  L.polyline([[bench.latitude, bench.longitude], [end.latitude, end.longitude]], { color: '#e65100', weight: 3, interactive: false })
    .addTo(directionLayer)
  // Place names come from OpenStreetMap: a text node, never HTML (see textLabel).
  L.circleMarker([end.latitude, end.longitude], { radius: 3, color: '#e65100', fillOpacity: 1, interactive: false })
    .bindTooltip(textLabel(t('bench.towards', { name: placeLabel(direction) })), {
      permanent: true,
      direction: 'right',
      className: 'direction-label',
    })
    .addTo(directionLayer)
}

// One marker per place, kept across renders and only updated: re-creating hundreds of
// markers on every change flickers, and removed labels would linger while fading out.
interface PlaceMarker {
  marker: L.CircleMarker
  place: Place
  /** "candidate" | "selected" | "tooFar" — the label/tooltip is rebound when it changes. */
  state: keyof typeof COLORS
}
const markers = new Map<string, PlaceMarker>()

function bindLabel(entry: PlaceMarker) {
  const { marker, place, state } = entry
  marker.unbindTooltip()
  // Names come from OpenStreetMap: a text node, never HTML (see textLabel).
  const label = placeLabel(place)
  if (state === 'candidate') {
    marker.bindTooltip(textLabel(`${label} · ${t(`placeKind.${place.kind}`)}`), { direction: 'top', offset: [0, -4] })
  } else {
    marker.bindTooltip(textLabel(label), { permanent: true, direction: 'top', offset: [0, -6], className: 'target-label' })
  }
}

function renderPlaces() {
  if (!map || !placesLayer) return
  const selectedIds = new Set(targets.value.map((t) => t.id))
  // Selected targets count even when they are no longer among the candidates.
  const wanted = new Map<string, Place>()
  for (const place of [...props.candidates, ...targets.value]) wanted.set(place.id, place)

  for (const [id, entry] of markers) {
    if (!wanted.has(id)) {
      placesLayer.removeLayer(entry.marker)
      markers.delete(id)
    }
  }
  for (const [id, place] of wanted) {
    const { latitude: lat, longitude: lon } = place.location
    if (lat == null || lon == null) continue
    const state: PlaceMarker['state'] = !selectedIds.has(id) ? 'candidate' : isTooFar(place) ? 'tooFar' : 'selected'
    let entry = markers.get(id)
    if (!entry) {
      const marker = L.circleMarker([lat, lon])
      marker.on('click', (event) => {
        L.DomEvent.stopPropagation(event) // don't treat it as a click on the map
        toggle(markers.get(id)!.place)
      })
      entry = { marker, place, state }
      markers.set(id, entry)
      marker.addTo(placesLayer)
      bindLabel(entry)
    } else if (entry.state !== state) {
      entry.state = state
      entry.place = place
      bindLabel(entry)
    }
    entry.place = place
    const color = COLORS[state]
    entry.marker.setRadius(RADIUS[place.kind] + (state === 'candidate' ? 0 : 2))
    entry.marker.setStyle({ color, weight: 2, fillColor: state === 'candidate' ? '#ffffff' : color, fillOpacity: 0.95 })
    if (state !== 'candidate') entry.marker.bringToFront()
  }
}

// Zooming to the radius has to wait until the circle exists (it's drawn when Vue applies
// the new location) and the map has a size (inside an opening dialog it has none yet).
let fitPending = true

function requestFit() {
  fitPending = true
  fitIfPending()
}

function fitIfPending() {
  if (!fitPending || !map || !container.value?.clientHeight) return
  const b = props.initialBounds
  if (!radiusCircle && !b) return
  map.invalidateSize()
  if (radiusCircle) map.fitBounds(radiusCircle.getBounds(), { padding: [8, 8] })
  else if (b) map.fitBounds([[b.south, b.west], [b.north, b.east]], { padding: [8, 8] })
  // Still waiting for the bench's location: fit again once it's placed.
  fitPending = !radiusCircle
}

function useMyPosition() {
  if (!navigator.geolocation) return
  locating.value = true
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      locating.value = false
      fitPending = true
      setLocation(L.latLng(pos.coords.latitude, pos.coords.longitude))
    },
    () => (locating.value = false),
    { enableHighAccuracy: true, timeout: 10000 },
  )
}

onMounted(() => {
  // Canvas renderer: hundreds of place markers stay fast.
  // zoomSnap 0.25: the 20 km circle can fill the map instead of jumping between whole zoom levels.
  map = L.map(container.value!, { preferCanvas: true, zoomSnap: 0.25 }).setView(GERMANY_CENTER, GERMANY_ZOOM)
  addBaseLayer(map)
  ensureBenchPane(map)
  directionLayer = L.layerGroup().addTo(map)
  placesLayer = L.featureGroup().addTo(map)
  map.on('click', (e: L.LeafletMouseEvent) => {
    // Only the first click places the bench — afterwards clicks belong to the places,
    // and the bench moves by dragging (no accidental moves).
    if (!hasLocation()) {
      fitPending = true
      setLocation(e.latlng)
    }
  })
  renderBench()
  renderDirection()
  renderPlaces()
  requestFit()
  // Inside a dialog the container has no size on first render; re-measure when it does.
  resizeObserver = new ResizeObserver(() => {
    map?.invalidateSize()
    fitIfPending()
  })
  resizeObserver.observe(container.value!)
})

watch([latitude, longitude], () => {
  renderBench()
  renderDirection()
  renderPlaces() // too-far colouring depends on the bench location
  fitIfPending()
})
watch([() => props.candidates, targets], renderPlaces)
watch([() => props.direction, () => props.radiusMeters], renderDirection)
watch(
  () => props.type,
  (type) => benchMarker?.setIcon(benchIcon(type, false)),
)

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  map?.remove()
})
</script>

<template>
  <div>
    <div ref="container" class="bench-editor-map" data-testid="bench-editor-map" />
    <div class="d-flex flex-wrap align-center ga-3 mt-1 text-caption text-medium-emphasis">
      <span>{{ latitude != null && longitude != null ? $t('location.moveHint') : $t('location.pickHint') }}</span>
      <v-spacer />
      <span class="legend"><span class="dot" />{{ $t('legend.place') }}</span>
      <span class="legend"><span class="dot dot--selected" />{{ $t('legend.target') }}</span>
      <v-btn size="small" variant="text" prepend-icon="mdi-crosshairs-gps" :loading="locating" @click="useMyPosition">
        {{ $t('location.myPosition') }}
      </v-btn>
    </div>
  </div>
</template>

<style scoped>
.bench-editor-map {
  height: 420px;
  border-radius: 4px;
  /* Keep Leaflet's panes below Vuetify overlays (menus, dialogs). */
  z-index: 0;
}
.legend {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 2px solid #546e7a;
  background: #fff;
}
.dot--selected {
  border-color: #2e7d32;
  background: #2e7d32;
}
:deep(.direction-label) {
  font-weight: 600;
  color: #e65100;
}
:deep(.target-label) {
  font-weight: 600;
  padding: 1px 6px;
}
</style>

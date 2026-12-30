<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, useTemplateRef, watch } from 'vue'
import type { Bench, BenchType, Bounds } from '../api/client'
import { addBaseLayer, BENCH_PANE, benchClusterIcon, benchIcon, ensureBenchPane, GERMANY_CENTER, GERMANY_ZOOM, L } from '../plugins/leaflet'
import { MarkerClusterGroup } from 'leaflet.markercluster'
import { useI18n } from 'vue-i18n'
import { placeLabel } from './benchForm'
import { BENCH_TYPE_STYLES, BENCH_TYPES } from './benchTypes'

/** The region the map is scoped to: shown as outline (or circle), the view fits it. */
export interface MapScope {
  id: string
  bounds: Bounds
  /** GeoJSON geometry (Polygon / MultiPolygon). */
  outline?: string | null
  circle?: { latitude: number; longitude: number; radiusMeters: number } | null
  /** Only the rough box is known: drawn as a dashed rectangle. */
  approximate?: boolean
}

/**
 * [editable]: logged in — the popup offers editing the bench.
 * [focus]: centred and zoomed to its target range ([focusRadiusMeters]), outside the
 * clusters, with its popup open ("Auf der Karte zeigen" from the list).
 */
const props = defineProps<{
  benches: Bench[]
  editable?: boolean
  scope?: MapScope | null
  focus?: Bench | null
  focusRadiusMeters?: number
}>()
const emit = defineEmits<{ select: [bench: Bench]; edit: [bench: Bench] }>()
const { t, locale } = useI18n()

const SCOPE_COLOR = '#37474f'
const FOCUS_COLOR = '#2e7d32' // as the editor's target range

const container = useTemplateRef<HTMLDivElement>('container')
let map: L.Map | undefined
// Benches close together merge into a numbered cluster (82 pins over a district would
// overlap); clicking a cluster zooms in, at the last zoom it fans out ("spiderfy").
let layer: MarkerClusterGroup | undefined
let scopeLayer: L.LayerGroup | undefined
let focusLayer: L.LayerGroup | undefined
/** Fit the view to the benches once — later reloads (e.g. after an edit) keep the user's view. */
let fitted = false
let resizeObserver: ResizeObserver | undefined
let legend: L.Control | undefined

/** Which pin means what — only the types that are on the map. */
function renderLegend(types: Set<BenchType>) {
  legend?.remove()
  legend = undefined
  if (!map || types.size === 0) return
  const box = document.createElement('div')
  box.className = 'bench-legend'
  box.dataset.testid = 'bench-legend'
  for (const type of BENCH_TYPES.filter((t) => types.has(t))) {
    const row = document.createElement('div')
    row.className = 'bench-legend__row'
    const icon = document.createElement('span')
    icon.className = `bench-legend__icon bench-legend__icon--${type === 'BENCH' ? 'bench' : type === 'UNKNOWN' ? 'unknown' : 'other'}`
    icon.style.setProperty('--pin-color', BENCH_TYPE_STYLES[type].color)
    const glyph = document.createElement('i')
    glyph.className = `mdi ${BENCH_TYPE_STYLES[type].icon}`
    icon.append(glyph)
    row.append(icon, t(`benchType.${type}`))
    box.append(row)
  }
  const control = new L.Control({ position: 'bottomleft' })
  control.onAdd = () => box
  legend = control.addTo(map)
}

/** Text content (not HTML strings) so user-entered names can't inject markup. */
function popupFor(bench: Bench): HTMLElement {
  const popup = document.createElement('div')
  const title = document.createElement('strong')
  title.textContent = bench.name
  popup.append(title)
  if (bench.type !== 'BENCH') {
    const type = document.createElement('div')
    type.className = 'bench-popup__type'
    type.textContent = t(`benchType.${bench.type}`)
    popup.append(type)
  }
  if (bench.direction) {
    const direction = document.createElement('em')
    direction.textContent = t('bench.towards', { name: placeLabel(bench.direction) })
    popup.append(document.createElement('br'), direction)
  }
  if (bench.targets.length) {
    popup.append(document.createElement('br'), '→ ' + bench.targets.map(placeLabel).join(', '))
  }
  if (props.editable) {
    const edit = document.createElement('button')
    edit.type = 'button'
    edit.className = 'bench-popup__edit'
    const icon = document.createElement('i')
    icon.className = 'mdi mdi-pencil'
    edit.append(icon, ' ' + t('action.edit'))
    edit.addEventListener('click', () => {
      map?.closePopup()
      emit('edit', bench)
    })
    popup.append(document.createElement('br'), edit)
  }
  return popup
}

// Pan popups fully into view: clear of the zoom buttons (left), above the + button.
const POPUP_OPTIONS: L.PopupOptions = { autoPanPaddingTopLeft: [72, 24], autoPanPaddingBottomRight: [16, 96] }

function render() {
  if (!map || !layer) return
  layer.clearLayers()
  const markers: L.Marker[] = []
  const types = new Set<BenchType>()
  for (const bench of props.benches) {
    const { latitude, longitude } = bench.location
    if (latitude == null || longitude == null) continue
    types.add(bench.type)
    if (bench.id === props.focus?.id) continue // drawn on its own (renderFocus)
    markers.push(
      L.marker([latitude, longitude], { icon: benchIcon(bench.type, false), title: bench.name })
        .bindPopup(popupFor(bench), POPUP_OPTIONS)
        .on('click', () => emit('select', bench)),
    )
  }
  if (props.focus) types.add(props.focus.type)
  layer.addLayers(markers) // in one go: much faster than one by one
  renderLegend(types)
  if (!fitted && !props.focus && !props.scope && props.benches.length) {
    map.fitBounds(layer.getBounds(), { padding: [32, 32], maxZoom: 14 })
    fitted = true
  }
}

function renderScope() {
  if (!map || !scopeLayer) return
  scopeLayer.clearLayers()
  const scope = props.scope
  if (!scope) return
  const style = { color: SCOPE_COLOR, weight: 2, dashArray: '8 6', fill: false, interactive: false }
  if (scope.circle) {
    L.circle([scope.circle.latitude, scope.circle.longitude], { ...style, radius: scope.circle.radiusMeters }).addTo(scopeLayer)
  } else if (scope.outline) {
    try {
      L.geoJSON(JSON.parse(scope.outline), { style: () => style, interactive: false }).addTo(scopeLayer)
    } catch {
      // an unreadable outline: the view still fits the bounds
    }
  } else if (scope.approximate) {
    L.rectangle(toLatLngBounds(scope.bounds), { ...style, dashArray: '2 8' }).addTo(scopeLayer)
  }
}

let focusMarker: L.Marker | undefined

function renderFocus() {
  if (!map || !focusLayer) return
  focusLayer.clearLayers()
  focusMarker = undefined
  const bench = props.focus
  const { latitude, longitude } = bench?.location ?? {}
  if (!bench || latitude == null || longitude == null) return
  L.circle([latitude, longitude], {
    radius: props.focusRadiusMeters ?? 20_000,
    color: FOCUS_COLOR,
    weight: 1.5,
    dashArray: '6 6',
    fillOpacity: 0.04,
    interactive: false,
  }).addTo(focusLayer)
  focusMarker = L.marker([latitude, longitude], { icon: benchIcon(bench.type, true), title: bench.name, pane: BENCH_PANE })
    .bindPopup(popupFor(bench), { ...POPUP_OPTIONS, autoPan: false })
    .on('click', () => emit('select', bench))
    .addTo(focusLayer)
}

const toLatLngBounds = (b: Bounds) => L.latLngBounds([b.south, b.west], [b.north, b.east])

/** The focused bench's target range, else the scope; otherwise the benches (see render). */
function fitView() {
  if (!map) return
  const { latitude, longitude } = props.focus?.location ?? {}
  if (props.focus && latitude != null && longitude != null) {
    map.fitBounds(L.latLng(latitude, longitude).toBounds(2 * (props.focusRadiusMeters ?? 20_000)), { padding: [16, 16] })
    focusMarker?.openPopup()
  } else if (props.scope) {
    map.fitBounds(toLatLngBounds(props.scope.bounds), { padding: [16, 16] })
  }
}

onMounted(() => {
  // zoomSnap 0.25: a 20 km range or a county can fill the map instead of jumping a whole level.
  map = L.map(container.value!, { zoomSnap: 0.25 }).setView(GERMANY_CENTER, GERMANY_ZOOM)
  addBaseLayer(map)
  ensureBenchPane(map)
  scopeLayer = L.layerGroup().addTo(map)
  layer = new MarkerClusterGroup({
    maxClusterRadius: 50,
    showCoverageOnHover: false,
    spiderfyOnMaxZoom: true,
    disableClusteringAtZoom: 16, // street level: every bench on its own
    iconCreateFunction: (cluster) => benchClusterIcon(cluster.getChildCount()),
    clusterLabel: (cluster) => t('map.cluster', { count: cluster.getChildCount() }),
  })
  // The plugin's types are written partly against Leaflet 2; at runtime it is a Leaflet 1.9 FeatureGroup.
  map.addLayer(layer as unknown as L.Layer)
  focusLayer = L.layerGroup().addTo(map)
  renderScope()
  render()
  renderFocus()
  fitView()
  // The container gets its final height only after layout (app bar, bottom navigation):
  // Leaflet must re-measure, or popups pan by the wrong amount and end up under the app bar.
  resizeObserver = new ResizeObserver(() => map?.invalidateSize())
  resizeObserver.observe(container.value!)
})

// Popups and legend are plain DOM, built with t(): rebuild them when the language changes.
watch([() => props.benches, () => props.editable, locale], () => {
  const popupOpen = focusMarker?.isPopupOpen()
  render()
  renderFocus()
  if (popupOpen) focusMarker?.openPopup()
})
watch(() => props.scope, renderScope)
// A new scope or focus moves the view; a reloaded list or a later outline doesn't.
watch([() => props.scope?.id, () => props.focus?.id], () => {
  fitted = false // no scope any more: fit to the benches once they've loaded
  render()
  renderFocus()
  fitView()
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  map?.remove()
})
</script>

<template>
  <div ref="container" class="bench-map" />
</template>

<style scoped>
.bench-map {
  height: 100%;
  min-height: 320px;
  z-index: 0;
}
:deep(.bench-popup__type) {
  color: #666;
  font-size: 12px;
}
:deep(.bench-popup__edit) {
  margin-top: 6px;
  padding: 4px 10px;
  border-radius: 4px;
  background: rgb(var(--v-theme-primary));
  color: rgb(var(--v-theme-on-primary));
  font-weight: 500;
  cursor: pointer;
}
</style>

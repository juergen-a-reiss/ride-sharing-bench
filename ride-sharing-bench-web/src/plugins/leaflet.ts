// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import 'leaflet/dist/leaflet.css'
import '../styles/map.css'
import L from 'leaflet'
import markerIcon2x from 'leaflet/dist/images/marker-icon-2x.png'
import markerIcon from 'leaflet/dist/images/marker-icon.png'
import markerShadow from 'leaflet/dist/images/marker-shadow.png'
import type { BenchType } from '../api/client'
import { BENCH_TYPE_STYLES } from '../components/benchTypes'

// Leaflet guesses its marker image URLs from the CSS path, which breaks under a bundler
// — point it at the bundled assets explicitly.
delete (L.Icon.Default.prototype as unknown as { _getIconUrl?: unknown })._getIconUrl
L.Icon.Default.mergeOptions({ iconRetinaUrl: markerIcon2x, iconUrl: markerIcon, shadowUrl: markerShadow })

/** Geographic centre of Germany — default view when nothing else is known. */
export const GERMANY_CENTER: L.LatLngTuple = [51.16, 10.45]
export const GERMANY_ZOOM = 6

// OpenStreetMap's public tiles are fine for development and light use only (see the
// OSM tile usage policy). Production traffic needs a tile provider or an own server.
export function addBaseLayer(map: L.Map) {
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
  }).addTo(map)
}

/**
 * The bench as a pin, by type (see BENCH_TYPE_STYLES): a real Mitfahrbank is a solid orange
 * pin with a seat; bus stops, car parks etc. a white pin with their coloured symbol.
 * [pulse]: a ring pulses when it appears (the editor: "here it is now"); not on the
 * overview, where clustering adds pins on every zoom. Static HTML only, never user content.
 */
export function benchIcon(type: BenchType = 'BENCH', pulse = true): L.DivIcon {
  const style = BENCH_TYPE_STYLES[type] ?? BENCH_TYPE_STYLES.UNKNOWN
  return L.divIcon({
    className: `bench-pin bench-pin--${type === 'BENCH' ? 'bench' : 'other'} bench-pin--${type.toLowerCase().replaceAll('_', '-')}`,
    html:
      (pulse ? `<span class="bench-pin__ring bench-pin__ring--pulse" style="border-color: ${style.color}"></span>` : '') +
      `<span class="bench-pin__head" style="--pin-color: ${style.color}"><i class="mdi ${style.icon}"></i></span>`,
    iconSize: [36, 46],
    iconAnchor: [18, 44], // the tip = the exact location
    popupAnchor: [0, -40],
  })
}

/** A group of benches on the overview map: an orange disc with their number, larger for more. */
export function benchClusterIcon(count: number): L.DivIcon {
  const size = count < 10 ? 36 : count < 50 ? 44 : 52
  return L.divIcon({
    className: 'bench-cluster',
    html: `<span class="bench-cluster__disc">${Number(count)}</span>`, // a number only, never user content
    iconSize: [size, size],
  })
}

/** Restarts the pin's pulse — after the bench was placed or moved. */
export function pulseBenchPin(marker: L.Marker) {
  const ring = marker.getElement()?.querySelector('.bench-pin__ring')
  if (!ring) return
  ring.classList.remove('bench-pin__ring--pulse')
  void (ring as HTMLElement).offsetWidth // restart the CSS animation
  ring.classList.add('bench-pin__ring--pulse')
}

/** A pane above the labels (tooltipPane: 650), so target labels never hide the bench. */
export const BENCH_PANE = 'bench'

export function ensureBenchPane(map: L.Map) {
  if (!map.getPane(BENCH_PANE)) map.createPane(BENCH_PANE).style.zIndex = '680'
}

export { L }

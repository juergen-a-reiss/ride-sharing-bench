// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import L from 'leaflet'
import { describe, expect, it } from 'vitest'
import { textLabel } from './mapText'

describe('textLabel', () => {
  it('keeps markup in a place name as text inside a Leaflet tooltip', () => {
    const name = '<img src=x onerror="alert(1)">Dorf'
    const container = document.createElement('div')
    container.style.width = container.style.height = '200px'
    document.body.append(container)
    const map = L.map(container).setView([50, 10], 10)
    const marker = L.circleMarker([50, 10]).addTo(map)

    marker.bindTooltip(textLabel(name), { permanent: true }).openTooltip()

    const tooltip = marker.getTooltip()!.getElement()!
    expect(tooltip.querySelector('img')).toBeNull()
    expect(tooltip.textContent).toBe(name)
    map.remove()
  })
})

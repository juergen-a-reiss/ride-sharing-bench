// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

/**
 * Tooltip / popup content for Leaflet from untrusted text (e.g. place names from
 * OpenStreetMap). Leaflet writes a string with innerHTML — a DOM node keeps it text.
 */
export function textLabel(text: string): HTMLElement {
  const span = document.createElement('span')
  span.textContent = text
  return span
}

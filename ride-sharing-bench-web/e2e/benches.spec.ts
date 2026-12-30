// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { TEST_USER, benchRow, expect, login, test, uniqueName } from './fixtures'
import { APP_URL } from './ports'

test.describe('bench list', () => {
  // "Meine Position" in Kirchberg (Hunsrück) — the dev catalogue has that region already
  // after the first run (the very first import from OpenStreetMap may take a minute).
  test.use({ geolocation: { latitude: 49.9466, longitude: 7.4089 }, permissions: ['geolocation'] })

  test('create a bench with targets, edit and delete it through the UI', async ({ page, benchApi }, testInfo) => {
    test.setTimeout(120_000)
    const name = uniqueName('E2E Bank')
    await page.goto('/benches')
    await login(page, testInfo)
    await expect(page).toHaveURL(/\/benches$/) // back where the login started

    // Create: location first, then targets
    await page.getByRole('button', { name: 'Mitfahrbank anlegen' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Name').fill(name)
    await expect(dialog.getByRole('button', { name: 'Speichern' })).toBeDisabled() // no location yet
    await dialog.getByRole('button', { name: 'Meine Position' }).click()
    await expect(dialog.getByText(/\d+ Orte im Umkreis von 20 km/)).toBeVisible({ timeout: 90_000 })

    const targets = dialog.getByRole('combobox', { name: 'Ziele' })
    // The place itself before its districts (utils/placeSearch.ts).
    await targets.fill('Kirchberg')
    await expect(page.getByRole('option').first()).toContainText('Kirchberg')
    await expect(page.getByRole('option').first()).not.toContainText('(Kirchberg)')
    await expect(page.getByRole('option', { name: /^Denzen \(Kirchberg\)/ })).toBeVisible()
    for (const [search, option] of [['Denz', 'Denzen (Kirchberg)'], ['Simmern', 'Simmern']] as const) {
      await targets.fill(search)
      await page.getByRole('option', { name: new RegExp(`^${option.replace(/[()]/g, '\\$&')}`) }).first().click()
    }
    // Selected targets are labelled on the map.
    await expect(dialog.locator('.target-label', { hasText: 'Denzen (Kirchberg)' })).toBeVisible()
    await expect(dialog.locator('.target-label', { hasText: 'Simmern' })).toBeVisible()
    // The bench pin is visible and stacked above the target labels — they must never hide
    // where exactly the bench is (whether they overlap depends on zoom and window size).
    await expect(dialog.locator('.bench-pin .bench-pin__head')).toBeVisible()
    const zIndex = (pane: string) =>
      dialog.locator(`[data-testid=bench-editor-map] .leaflet-${pane}-pane`).evaluate((el) => Number(getComputedStyle(el).zIndex))
    expect(await zIndex('bench')).toBeGreaterThan(await zIndex('tooltip'))

    await dialog.getByLabel('PLZ').fill('55481')
    await dialog.getByLabel('Ort').fill('Kirchberg')
    const created = page.waitForResponse((r) => r.url().endsWith('/api/v1/benches') && r.request().method() === 'POST')
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    benchApi.track(((await (await created).json()) as { id: string }).id)
    await expect(page.getByText('Mitfahrbank angelegt')).toBeVisible()

    const row = await benchRow(page, name)
    await expect(row).toContainText('55481 Kirchberg')
    await expect(row).toContainText('Denzen (Kirchberg)')
    await expect(row).toContainText('Simmern')

    // Edit: remove a target, change the status
    await row.getByRole('button', { name: 'Bearbeiten' }).click()
    await expect(dialog.locator('.target-label', { hasText: 'Simmern' })).toBeVisible()
    await dialog.locator('.v-chip', { hasText: 'Simmern' }).getByRole('button').click()
    await expect(dialog.locator('.target-label', { hasText: 'Simmern' })).toHaveCount(0)
    // Vuetify puts the label on a hidden input — click the visible field instead.
    await dialog.locator('.v-select', { hasText: 'Status' }).click()
    await page.getByRole('option', { name: 'Außer Betrieb' }).click()
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    await expect(page.getByText('Änderungen gespeichert')).toBeVisible()
    await expect(row).toContainText('Außer Betrieb')
    await expect(row).toContainText('Denzen (Kirchberg)')
    await expect(row).not.toContainText('Simmern')

    // Delete
    await row.getByRole('button', { name: 'Löschen' }).click()
    await page.getByRole('dialog').getByRole('button', { name: 'Löschen' }).click()
    await expect(page.getByText('Mitfahrbank gelöscht')).toBeVisible()
    await expect(await benchRow(page, name)).toHaveCount(0)
  })

  test('a bench on one side of the road offers only targets in its direction', async ({ page, benchApi }, testInfo) => {
    test.setTimeout(120_000)
    const name = uniqueName('E2E Bank Richtung')
    await page.goto('/benches')
    await login(page, testInfo)
    await page.getByRole('button', { name: 'Mitfahrbank anlegen' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Name').fill(name)
    await dialog.getByRole('button', { name: 'Meine Position' }).click() // Kirchberg (Hunsrück)
    await expect(dialog.getByText(/\d+ Orte im Umkreis von 20 km/)).toBeVisible({ timeout: 90_000 })

    // Richtung Simmern (north-east): Sohren (west) no longer qualifies.
    await dialog.getByRole('combobox', { name: 'Richtung (optional)' }).fill('Simmern')
    await page.getByRole('option', { name: /^Simmern/ }).first().click()
    await expect(dialog.locator('.direction-label', { hasText: 'Richtung Simmern' })).toBeVisible()

    const targets = dialog.getByRole('combobox', { name: 'Ziele' })
    await targets.fill('Sohren')
    await expect(page.getByRole('option', { name: /^Sohren/ })).toHaveCount(0)
    await targets.fill('Simmern')
    await page.getByRole('option', { name: /^Simmern/ }).first().click()

    const created = page.waitForResponse((r) => r.url().endsWith('/api/v1/benches') && r.request().method() === 'POST')
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    const bench = (await (await created).json()) as { id: string; direction: { name: string } }
    benchApi.track(bench.id)
    expect(bench.direction.name).toBe('Simmern')
    const row = await benchRow(page, name)
    await expect(row).toContainText('Richtung Simmern')

    // Turning the bench around removes the target on the other side — visibly.
    await row.getByRole('button', { name: 'Bearbeiten' }).click()
    const direction = dialog.getByTestId('bench-direction')
    await expect(direction).toContainText('Simmern')
    await direction.locator('.v-field__clearable').click()
    await dialog.getByRole('combobox', { name: 'Richtung (optional)' }).fill('Sohren')
    await page.getByRole('option', { name: /^Sohren/ }).first().click()
    await expect(dialog.getByText('Nicht in dieser Richtung, daher als Ziel entfernt: Simmern')).toBeVisible()
    await dialog.getByRole('button', { name: 'Abbrechen' }).click()
  })

  test('the bench type is shown, filtered by and edited', async ({ page, benchApi }, testInfo) => {
    const name = uniqueName('E2E Haltestelle')
    await benchApi.create(name, { type: 'BUS_STOP' })
    await page.goto('/benches')
    await login(page, testInfo)

    // Filter: only bus stops — the bench is listed, with the bus stop symbol.
    await page.getByTestId('bench-type-filter').click()
    await page.getByRole('option', { name: 'Bushaltestelle' }).click()
    await page.keyboard.press('Escape')
    const row = await benchRow(page, name)
    await expect(row).toBeVisible()
    await expect(row.getByTestId('bench-type-icon')).toHaveClass(/mdi-bus-stop/)
    await expect(row.getByTestId('bench-type-icon')).toHaveAttribute('title', 'Bushaltestelle')

    // Edit: it is a real Mitfahrbank after all.
    await row.getByRole('button', { name: 'Bearbeiten' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByTestId('bench-type')).toContainText('Bushaltestelle')
    await dialog.getByTestId('bench-type').click()
    await page.getByRole('option', { name: 'Mitfahrbank', exact: true }).click()
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    await expect(page.getByText('Änderungen gespeichert')).toBeVisible()
    // No longer a bus stop: gone from the filtered list.
    await expect(row).toHaveCount(0)
  })

  test('client-side validation mirrors the backend rules', async ({ page }, testInfo) => {
    await page.goto('/benches')
    await login(page, testInfo)
    await page.getByRole('button', { name: 'Mitfahrbank anlegen' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('PLZ').fill('123')
    await dialog.getByLabel('Name').fill('x')
    await dialog.getByLabel('Name').fill('')
    await expect(dialog.getByText('Pflichtfeld')).toBeVisible()
    await expect(dialog.getByText('5-stellige Postleitzahl')).toBeVisible()
    await expect(dialog.getByRole('button', { name: 'Speichern' })).toBeDisabled()
  })

  test('a concurrent change is reported as conflict and can be reloaded', async ({ page, benchApi }, testInfo) => {
    const name = uniqueName('E2E Konflikt')
    const bench = await benchApi.create(name)
    await page.goto('/benches')
    await login(page, testInfo)

    await (await benchRow(page, name)).getByRole('button', { name: 'Bearbeiten' }).click()
    await benchApi.rename(bench, `${name} (geändert)`) // someone else saves first

    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Beschreibung').fill('meine Änderung')
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    await expect(dialog.getByText('inzwischen von jemand anderem geändert')).toBeVisible()

    await dialog.getByRole('button', { name: 'Neu laden' }).click()
    await expect(dialog.getByLabel('Name')).toHaveValue(`${name} (geändert)`)
  })
})

test.describe('authentication', () => {
  test('anonymous visitors can read but see no modifying controls', async ({ page, benchApi }) => {
    const name = uniqueName('E2E Anonym')
    await benchApi.create(name, { location: { latitude: 53.55, longitude: 7.85 } }) // alone there: no cluster

    await page.goto('/benches')
    await expect(await benchRow(page, name)).toBeVisible()
    await expect(page.getByRole('button', { name: 'Mitfahrbank anlegen' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Bearbeiten' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Löschen' })).toHaveCount(0)

    await page.goto('/map')
    await page.locator(`.leaflet-marker-icon[title="${name}"]`).click()
    await expect(page.locator('.leaflet-popup', { hasText: name })).toBeVisible()
    await expect(page.locator('.leaflet-popup').getByRole('button', { name: 'Bearbeiten' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Mitfahrbank anlegen' })).toHaveCount(0)
  })

  test('controls appear after login and disappear after logout', async ({ page }, testInfo) => {
    await page.goto('/benches')
    await login(page, testInfo)
    await expect(page.getByRole('button', { name: 'Mitfahrbank anlegen' })).toBeVisible()

    if (testInfo.project.name === 'mobile') {
      await page.getByRole('button', { name: 'Einstellungen' }).click()
    } else {
      await page.getByRole('button', { name: TEST_USER.displayName }).click()
    }
    await page.locator('.v-list-item').filter({ hasText: 'Abmelden' }).click()
    await page.waitForURL(`${APP_URL}/**`)
    await expect(page.getByRole('button', { name: 'Anmelden' }).or(page.getByRole('button', { name: 'Einstellungen' }))).toBeVisible()
    await page.goto('/benches')
    await expect(page.getByRole('button', { name: 'Mitfahrbank anlegen' })).toHaveCount(0)
  })

  test('the backend rejects modifications without a token', async ({ request }) => {
    const body = { name: 'x', location: { latitude: 50, longitude: 7 } }
    expect((await request.post('/api/v1/benches', { data: body })).status()).toBe(401)
    expect((await request.put('/api/v1/benches/000000000000000000000000', { data: body })).status()).toBe(401)
    expect((await request.delete('/api/v1/benches/000000000000000000000000')).status()).toBe(401)
    expect((await request.get('/api/v1/benches')).status()).toBe(200)
  })
})

test.describe('bench map', () => {
  // Test benches far from any other (Friesland, Uckermark), so clustering is predictable.
  test('shows active benches as markers', async ({ page, benchApi }) => {
    const name = uniqueName('E2E Karte')
    await benchApi.create(name, { location: { latitude: 53.55, longitude: 7.85 } })
    await page.goto('/map')
    await expect(page.locator(`.leaflet-marker-icon[title="${name}"]`)).toBeVisible()
  })

  test('logged-in users edit a bench right from the map', async ({ page, benchApi }, testInfo) => {
    const name = uniqueName('E2E Karte bearbeiten')
    await benchApi.create(name, { location: { latitude: 53.55, longitude: 7.85 } }) // alone there
    await page.goto('/map')
    await login(page, testInfo)
    await expect(page).toHaveURL(/\/map$/)

    await page.locator(`.leaflet-marker-icon[title="${name}"]`).click()
    await page.locator('.leaflet-popup').getByRole('button', { name: 'Bearbeiten' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByText('Mitfahrbank bearbeiten')).toBeVisible()
    await expect(dialog.getByLabel('Name')).toHaveValue(name)

    const renamed = `${name} neu`
    await dialog.getByLabel('Name').fill(renamed)
    await dialog.getByRole('button', { name: 'Speichern' }).click()
    await expect(page.getByText('Änderungen gespeichert')).toBeVisible()

    // Reloaded in place: the renamed bench is on the map, the old name is gone.
    await expect(page.locator(`.leaflet-marker-icon[title="${renamed}"]`)).toBeVisible()
    await expect(page.locator(`.leaflet-marker-icon[title="${name}"]`)).toHaveCount(0)
  })

  test('the pin and the legend show the bench type', async ({ page, benchApi }) => {
    const name = uniqueName('E2E Parkplatz')
    await benchApi.create(name, { type: 'CARPOOL_PARKING', location: { latitude: 53.55, longitude: 7.85 } }) // alone there
    await page.goto('/map')
    const pin = page.locator(`.leaflet-marker-icon[title="${name}"]`)
    await expect(pin).toHaveClass(/bench-pin--carpool-parking/)
    await expect(pin.locator('.mdi-parking')).toBeVisible()
    await expect(page.getByTestId('bench-legend')).toContainText('Pendler-/Mitfahrerparkplatz')
    await pin.click()
    await expect(page.locator('.leaflet-popup', { hasText: name })).toContainText('Pendler-/Mitfahrerparkplatz')
  })

  test('benches close together form a cluster that opens on click', async ({ page, benchApi }) => {
    const names = [1, 2, 3].map((i) => uniqueName(`E2E Cluster ${i}`))
    for (const [i, name] of names.entries()) {
      await benchApi.create(name, { location: { latitude: 53.2 + i * 0.002, longitude: 13.9 } }) // ~200 m apart
    }
    await page.goto('/map')
    const cluster = page.locator('.bench-cluster', { hasText: /^3$/ })
    await expect(cluster).toBeVisible()
    await expect(cluster).toHaveAttribute('aria-label', '3 Mitfahrbänke — zum Vergrößern anklicken')
    await expect(page.locator(`.leaflet-marker-icon[title="${names[0]}"]`)).toHaveCount(0)

    await cluster.click() // zooms in until the benches separate
    for (const name of names) await expect(page.locator(`.leaflet-marker-icon[title="${name}"]`)).toBeVisible()
  })

  test('switches language with the dropdown, sorted by name', async ({ page }, testInfo) => {
    // Desktop: dropdown in the app bar. Mobile: in the settings menu.
    const chooseLanguage = async (settingsLabel: string, language: string) => {
      if (testInfo.project.name === 'mobile') await page.getByRole('button', { name: settingsLabel }).click()
      await page.getByTestId('language-select').click()
      await expect(page.getByRole('option')).toHaveText(['Deutsch', 'English'])
      await page.getByRole('option', { name: language }).click()
      await expect(page.getByRole('option')).toHaveCount(0)
      // Mobile: the menu closes by itself — wait for it before it is reopened.
      if (testInfo.project.name === 'mobile') await expect(page.getByTestId('language-select')).toBeHidden()
    }
    await page.goto('/map')
    const title = page.locator('.v-app-bar-title')
    await expect(title).toHaveText('Mitfahrbank') // browser language de-DE (playwright.config.ts)
    await chooseLanguage('Einstellungen', 'English')
    await expect(title).toHaveText('Ride-share bench')
    await chooseLanguage('Settings', 'Deutsch')
    await expect(title).toHaveText('Mitfahrbank')
    // The choice is kept.
    await page.reload()
    await expect(title).toHaveText('Mitfahrbank')
  })
})

test.describe('first visit', () => {
  // A new browser context: nothing stored yet, so the browser's languages decide.
  for (const [browser, expected] of [
    ['en-US', 'Ride-share bench'],
    ['de-AT', 'Mitfahrbank'],
    ['fr-FR', 'Ride-share bench'], // not offered: English
  ] as const) {
    test.describe(browser, () => {
      test.use({ locale: browser })
      test(`browser language ${browser} -> ${expected}`, async ({ page }) => {
        await page.goto('/map')
        await expect(page.locator('.v-app-bar-title')).toHaveText(expected)
      })
    })
  }
})

test.describe('region scope', () => {
  /** Small screens: the region bar is collapsed into a summary button. */
  async function openRegionBar(page: import('@playwright/test').Page, testInfo: import('@playwright/test').TestInfo) {
    if (testInfo.project.name === 'mobile') await page.getByTestId('region-summary').click()
  }

  test('clearing the area with (x) empties the field', async ({ page }, testInfo) => {
    const errors: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    // A circle: the backend resolves it without Nominatim (the search itself is stubbed).
    const region = {
      id: 'circle:50.03490,10.51150,10000', name: 'Landkreis Haßberge', kind: 'RADIUS', context: null,
      latitude: 50.0349, longitude: 10.5115, bounds: { south: 49.945, west: 10.371, north: 50.125, east: 10.652 }, radiusMeters: 10000,
    }
    await page.route('**/api/v1/regions/search**', (r) => r.fulfill({ json: { regions: [region], complete: true } }))
    await page.goto('/benches')
    await openRegionBar(page, testInfo)
    const area = page.getByTestId('region-area')
    await page.getByRole('combobox', { name: 'Gebiet oder Umkreis' }).fill('Haßberge')
    await page.getByRole('option', { name: /Landkreis Haßberge/ }).click()
    await expect(area).toContainText('Landkreis Haßberge')
    // Let the menu close first (a click on (x) during its leave transition loses Vuetify's focus state).
    await expect(page.getByRole('option')).toHaveCount(0)

    await area.locator('.v-field__clearable').click()
    await expect(area).not.toContainText('Landkreis Haßberge')
    expect(JSON.parse((await page.evaluate(() => localStorage.getItem('ride-sharing-bench-region')))!).region).toBeNull()
    // …and a new search works (typed like a user — fill() would race the clearing).
    await page.getByRole('combobox', { name: 'Gebiet oder Umkreis' }).pressSequentially('Haßb', { delay: 50 })
    await expect(page.getByRole('option', { name: /Landkreis Haßberge/ })).toBeVisible()
    expect(errors).toEqual([])
  })

  test('same-named results show their nearest town; reopening offers what was typed', async ({ page }, testInfo) => {
    const circle = (lat: number, lon: number, near: string, km: number) => ({
      id: `circle:${lat.toFixed(5)},${lon.toFixed(5)},10000`, name: 'Münchenreuth', kind: 'RADIUS', context: null,
      latitude: lat, longitude: lon, bounds: { south: lat - 0.09, west: lon - 0.14, north: lat + 0.09, east: lon + 0.14 },
      radiusMeters: 10000, near: { name: near, distanceKm: km },
    })
    let searches = 0
    await page.route('**/api/v1/regions/search**', (r) => {
      searches++
      return r.fulfill({ json: { regions: [circle(50.0359, 12.283, 'Waldsassen', 4), circle(50.4138, 11.9222, 'Gefell', 5)], complete: true } })
    })
    await page.goto('/benches')
    await openRegionBar(page, testInfo)
    await page.getByRole('combobox', { name: 'Gebiet oder Umkreis' }).pressSequentially('Münchenr', { delay: 30 })
    await expect(page.getByRole('option')).toHaveCount(2)
    await expect(page.getByRole('option').nth(0)).toContainText('bei Waldsassen (4 km)')
    await expect(page.getByRole('option').nth(1)).toContainText('bei Gefell (5 km)')
    await page.getByRole('option').nth(1).click()
    const area = page.getByTestId('region-area')
    await expect(area).toContainText('bei Gefell')
    await expect(page.getByRole('option')).toHaveCount(0)

    // "v": the suggestions for what was typed — not only the chosen one.
    await area.locator('.v-autocomplete__menu-icon').click()
    await expect(page.getByRole('option')).toHaveCount(2)
    await page.keyboard.press('Escape')
    await expect(page.getByRole('option')).toHaveCount(0)

    // After a reload the last search is run again.
    const before = searches
    await page.reload()
    await openRegionBar(page, testInfo)
    await page.getByTestId('region-area').locator('.v-autocomplete__menu-icon').click()
    await expect(page.getByRole('option')).toHaveCount(2)
    expect(searches).toBe(before + 1)
  })

  test('show on map: centred on the bench, its target range drawn, popup open', async ({ page, benchApi }) => {
    const name = uniqueName('E2E Zeigen')
    const bench = await benchApi.create(name, { location: { latitude: 53.55, longitude: 7.85 } })
    await page.goto('/benches')
    await (await benchRow(page, name)).getByRole('button', { name: 'Auf der Karte zeigen' }).click()
    await expect(page).toHaveURL(new RegExp(`/map\\?bench=${bench.id}$`))
    // Outside the clusters, with the pulse, popup open.
    const pin = page.locator(`.leaflet-marker-icon[title="${name}"]`)
    await expect(pin).toBeVisible()
    await expect(pin.locator('.bench-pin__ring--pulse')).toHaveCount(1)
    await expect(page.locator('.leaflet-popup', { hasText: name })).toBeVisible()
    await expect(page.locator('path.leaflet-interactive, .leaflet-overlay-pane path')).not.toHaveCount(0) // the 20 km circle
  })

  test('country and state dropdowns are sorted; the scope filters list and map and is kept', async ({ page, benchApi }, testInfo) => {
    const prefix = uniqueName('E2E Region')
    const inside = `${prefix} Kirchberg`
    const outside = `${prefix} Friesland`
    await benchApi.create(inside) // Kirchberg (Hunsrück), Rheinland-Pfalz
    await benchApi.create(outside, { location: { latitude: 53.55, longitude: 7.85 } }) // Niedersachsen

    await page.goto('/benches')
    await openRegionBar(page, testInfo)
    await page.getByTestId('region-country').click()
    await expect(page.getByRole('option')).toHaveText(['Deutschland'])
    await page.keyboard.press('Escape')
    await expect(page.getByRole('option')).toHaveCount(0)
    // All 16, sorted ignoring case and umlauts (the menu renders only the visible rows).
    const states = ((await (await page.request.get('/api/v1/regions/subdivisions?country=DE')).json()) as { name: string }[]).map((s) => s.name)
    expect(states).toHaveLength(16)
    expect(states).toEqual([...states].sort((a, b) => a.localeCompare(b, 'de', { sensitivity: 'base' })))
    await page.getByTestId('region-state').click()
    await expect(page.getByRole('option').first()).toHaveText('Baden-Württemberg')
    await expect(page.getByRole('option').nth(1)).toHaveText('Bayern')
    // The menu renders only its visible rows: scroll to Rheinland-Pfalz.
    const rlp = page.getByRole('option', { name: 'Rheinland-Pfalz' })
    await page.getByRole('option').first().hover()
    for (let i = 0; i < 10 && !(await rlp.isVisible()); i++) await page.mouse.wheel(0, 150)
    await rlp.click()

    await page.getByTestId('bench-search').locator('input').fill(prefix)
    await expect(page.getByRole('row', { name: new RegExp(inside) })).toBeVisible()
    await expect(page.getByRole('row', { name: new RegExp(outside) })).toHaveCount(0)

    // A circle around a place: "Kirchberg, 5 km".
    await page.getByRole('combobox', { name: 'Gebiet oder Umkreis' }).fill('Kirchberg, 5 km')
    const option = page.getByRole('option').filter({ hasText: '5 km Umkreis' }).first()
    await expect(option).toContainText('Kirchberg')
    await option.click()
    await expect(page.getByRole('row', { name: new RegExp(inside) })).toBeVisible()

    // The same scope on the map — and after a reload.
    await page.goto('/map')
    await expect(page.locator(`.leaflet-marker-icon[title="${inside}"]`)).toBeVisible()
    await expect(page.locator(`.leaflet-marker-icon[title="${outside}"]`)).toHaveCount(0)
    await page.reload()
    await openRegionBar(page, testInfo)
    await expect(page.getByTestId('region-area')).toContainText('Kirchberg')
    await expect(page.getByTestId('region-state')).toContainText('Rheinland-Pfalz')

    // Clearing the state clears the area too: everything again.
    await page.getByTestId('region-state').locator('.v-field__clearable').click()
    await expect(page.getByTestId('region-area')).not.toContainText('Kirchberg')
    await expect(page.locator(`.leaflet-marker-icon[title="${outside}"]`)).toBeVisible()
  })
})

<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { getBench, nearbyBenches, searchBenches } from '../api/benches'
import type { Bench, NearbyBench, Trip } from '../api/client'
import { ApiError } from '../api/problem'
import { acceptTrip, countView, offersAt, withdrawAcceptance } from '../api/trips'
import { myRideRequests, saveRideRequest } from '../api/rideRequests'
import { isAuthenticated, login } from '../auth/authService'
import { useToast } from '../composables/useToast'
import { forgetReminders, inboxRevision } from '../notifications/notificationCenter'
import {
  benchHistory,
  ignoredDriverRefs,
  rememberBench,
  setDriverIgnored,
  timeWindowMinutes,
} from '../storage/passengerStore'
import { currentPosition } from '../utils/geolocation'
import { benchTypeStyle } from '../utils/benchTypes'
import { formatKm, placeLabel } from '../utils/places'
import { registerDiagnostics } from '../diagnostics/diagnostics'

// Kept alive (App.vue): switching tabs must not lose the chosen bench and time.
defineOptions({ name: 'RideView' })

type Source = 'nearby' | 'history' | 'search'
type TimeMode = 'now' | 'in15' | 'in60' | 'at'

const { t, d, locale } = useI18n()
const toast = useToast()
const route = useRoute()
const router = useRouter()

// --- bench -------------------------------------------------------------------------
/** List icon of a bench: its type symbol and colour, the type as tooltip. */
const typeIcon = (type: Bench['type']) => ({ icon: benchTypeStyle(type).icon, color: benchTypeStyle(type).color, title: t(`benchType.${type}`) })
const source = ref<Source>(benchHistory.value.length ? 'history' : 'nearby')
const bench = shallowRef<Bench | null>(null)
const nearby = shallowRef<NearbyBench[]>([])
const nearbyLoading = ref(false)
const nearbyError = ref('')
const query = ref('')
const found = shallowRef<Bench[]>([])
const searching = ref(false)
let searchTimer: ReturnType<typeof setTimeout> | undefined
let searchAbort: AbortController | undefined

async function loadNearby() {
  nearbyLoading.value = true
  nearbyError.value = ''
  try {
    const position = await currentPosition()
    nearby.value = await nearbyBenches(position.latitude, position.longitude)
  } catch (error) {
    nearbyError.value = error instanceof ApiError ? error.message : t('drive.locationFailed')
  } finally {
    nearbyLoading.value = false
  }
}

watch(
  source,
  (value) => {
    if (value === 'nearby' && !nearby.value.length) void loadNearby()
  },
  { immediate: true },
)

watch(query, (text) => {
  clearTimeout(searchTimer)
  searchAbort?.abort()
  if (text.trim().length < 2) {
    found.value = []
    return
  }
  searchTimer = setTimeout(async () => {
    searchAbort = new AbortController()
    searching.value = true
    try {
      found.value = await searchBenches(text.trim(), searchAbort.signal)
    } catch {
      // aborted or failed — the list just stays
    } finally {
      searching.value = false
    }
  }, 300)
})

async function selectBench(choice: Bench | { id: string }) {
  try {
    bench.value = 'targets' in choice ? choice : await getBench(choice.id)
  } catch (error) {
    toast.error((error as Error).message)
    return
  }
  targetId.value = bench.value.targets.length === 1 ? bench.value.targets[0]!.id : null
  await rememberBench({ id: bench.value.id, name: bench.value.name })
}

// --- target (one of the bench's targets) -------------------------------------------
const targetId = ref<string | null>(null)
const target = computed(() => bench.value?.targets.find((p) => p.id === targetId.value) ?? null)

// --- time --------------------------------------------------------------------------
const timeMode = ref<TimeMode>('now')
const timeInput = ref(defaultTimeInput())

function defaultTimeInput(): string {
  const date = new Date(Date.now() + 2 * 3600_000)
  date.setMinutes(0, 0, 0)
  return toLocalInput(date)
}

/** The value of a datetime-local input (local time, minutes). */
function toLocalInput(date: Date): string {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}

function requestedTime(): Date {
  switch (timeMode.value) {
    case 'in15':
      return new Date(Date.now() + 15 * 60_000)
    case 'in60':
      return new Date(Date.now() + 60 * 60_000)
    case 'at':
      return new Date(timeInput.value)
    default:
      return new Date()
  }
}

// --- saved requests (e.g. one for today, one for tomorrow) ---------------------------
/** A request opened from "Fahrten" keeps its own window until the time is changed. */
const requestWindow = ref<number | null>(null)
const windowMinutes = computed(() => requestWindow.value ?? timeWindowMinutes.value)
/** What was saved last — the button shows "saved" while bench, target and time stay. */
const savedFor = ref<string | null>(null)
const savingRequest = ref(false)
const selectionKey = computed(() => `${bench.value?.id}|${targetId.value}|${timeMode.value}|${timeInput.value}`)
const requestSaved = computed(() => savedFor.value === selectionKey.value)
/** Set while a saved request fills the form (its time must not reset its window). */
let applyingRequest = false

watch([timeMode, timeInput], () => {
  if (!applyingRequest) requestWindow.value = null
})

async function saveRequest() {
  if (!bench.value || !targetId.value) return
  const time = requestedTime()
  if (Number.isNaN(time.getTime())) return
  savingRequest.value = true
  try {
    await saveRideRequest(bench.value.id, targetId.value, time, windowMinutes.value)
    savedFor.value = selectionKey.value
    toast.success(t('ride.requestSaved'))
  } catch (error) {
    toast.error(error instanceof ApiError && error.isUnauthenticated ? t('auth.sessionExpired') : (error as Error).message)
  } finally {
    savingRequest.value = false
  }
}

/** "Anzeigen" in Fahrten: /ride?request=<id> fills bench, target and time. */
async function openRequest(id: string) {
  try {
    const request = (await myRideRequests()).find((r) => r.id === id)
    if (!request) return
    await selectBench({ id: request.benchId })
    applyingRequest = true
    targetId.value = request.targetId
    timeMode.value = 'at'
    timeInput.value = toLocalInput(new Date(request.time))
    requestWindow.value = request.windowMinutes
    savedFor.value = selectionKey.value
    await nextTick()
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    applyingRequest = false
    void router.replace({ query: {} }) // the same request can be opened again
  }
}

watch(
  () => route.query.request,
  (id) => {
    if (typeof id === 'string' && id) void openRequest(id)
  },
  { immediate: true },
)

// --- offers ------------------------------------------------------------------------
const offers = shallowRef<Trip[]>([])
const searchWindow = shallowRef<{ from: Date; to: Date } | null>(null)
const offersLoading = ref(false)
const offersError = ref('')
const busy = ref<string | null>(null)
const counted = new Set<string>()
let offersAbort: AbortController | undefined

async function loadOffers() {
  offersAbort?.abort()
  offersError.value = ''
  if (!bench.value) {
    offers.value = []
    return
  }
  const time = requestedTime()
  if (Number.isNaN(time.getTime())) return
  const from = new Date(time.getTime() - windowMinutes.value * 60_000)
  const to = new Date(time.getTime() + windowMinutes.value * 60_000)
  searchWindow.value = { from, to }
  offersAbort = new AbortController()
  offersLoading.value = true
  try {
    offers.value = await offersAt(bench.value.id, from, to, offersAbort.signal)
    countViews()
  } catch (error) {
    if ((error as Error).name !== 'AbortError') offersError.value = (error as Error).message
  } finally {
    offersLoading.value = false
  }
}

/** Each offer a logged-in passenger sees counts once per app session. */
function countViews() {
  if (!isAuthenticated.value) return
  for (const trip of offers.value) {
    if (trip.mine || counted.has(trip.id)) continue
    counted.add(trip.id)
    countView(trip.id).catch(() => counted.delete(trip.id))
  }
}

watch([bench, timeMode, timeInput, windowMinutes, inboxRevision, isAuthenticated], loadOffers)

const stopAt = (trip: Trip) => trip.stops.find((s) => s.benchId === bench.value?.id)
const isIgnored = (trip: Trip) => ignoredDriverRefs.value.has(trip.driverRef)

function replace(updated: Trip) {
  offers.value = offers.value.map((trip) => (trip.id === updated.id ? updated : trip))
}

async function accept(trip: Trip) {
  if (!bench.value || !targetId.value) return
  busy.value = trip.id
  try {
    replace(await acceptTrip(trip.id, bench.value.id, targetId.value))
    toast.success(t('ride.requested', { driver: trip.driverName }))
  } catch (error) {
    toast.error(error instanceof ApiError && error.isUnauthenticated ? t('auth.sessionExpired') : (error as Error).message)
  } finally {
    busy.value = null
  }
}

async function withdraw(trip: Trip) {
  busy.value = trip.id
  try {
    await withdrawAcceptance(trip.id)
    await forgetReminders(trip.id)
    toast.success(t('ride.withdrawn'))
    await loadOffers()
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    busy.value = null
  }
}

async function toggleDriver(trip: Trip) {
  await setDriverIgnored({ ref: trip.driverRef, name: trip.driverName }, !isIgnored(trip))
}

// Back on the tab (kept alive, App.vue): the chosen bench is still there, offers reloaded.
let firstActivation = true
onActivated(() => {
  if (firstActivation) firstActivation = false
  else void loadOffers()
})

// For problem reports: what the passenger sees right now (benches are public places).
const unregisterDiagnostics = registerDiagnostics('ride', () => ({
  source: source.value,
  query: query.value,
  nearby: { count: nearby.value.length, loading: nearbyLoading.value, error: nearbyError.value || undefined },
  found: found.value.length,
  bench: bench.value && { id: bench.value.id, name: bench.value.name, type: bench.value.type, targets: bench.value.targets.map((p) => placeLabel(p)) },
  target: target.value && placeLabel(target.value),
  time: { mode: timeMode.value, input: timeInput.value, windowMinutes: windowMinutes.value, fromRequest: requestWindow.value !== null },
  requestSaved: requestSaved.value,
  searchWindow: searchWindow.value && { from: searchWindow.value.from.toISOString(), to: searchWindow.value.to.toISOString() },
  offers: offers.value.map((o) => ({ id: o.id, status: o.status, driverRef: o.driverRef, target: placeLabel(o.target), mine: o.myAcceptance?.status })),
  offersLoading: offersLoading.value,
  offersError: offersError.value || undefined,
}))

onBeforeUnmount(() => {
  unregisterDiagnostics()
  clearTimeout(searchTimer)
  searchAbort?.abort()
  offersAbort?.abort()
})

// Null for times the backend hides (see TripResponse): only the time at this bench is given.
const time = (iso: string | Date | null) => (iso ? d(new Date(iso), 'time') : '')
const statusColor = { PENDING: 'warning', CONFIRMED: 'success', REJECTED: 'error' } as const
</script>

<template>
  <v-container class="pa-3 ride">
    <!-- 1. Bench -->
    <v-card class="mb-3" :title="$t('ride.bench')" :prepend-icon="benchTypeStyle(bench?.type).icon">
      <v-card-text v-if="bench" class="d-flex align-center" data-testid="selected-bench">
        <div class="flex-grow-1">
          <div class="text-subtitle-1">{{ bench.name }}</div>
          <div v-if="bench.type !== 'BENCH'" class="text-body-2" :style="{ color: benchTypeStyle(bench.type).color }" data-testid="bench-type">
            <v-icon :icon="benchTypeStyle(bench.type).icon" size="small" /> {{ $t(`benchType.${bench.type}`) }}
          </div>
          <div v-if="bench.direction" class="text-body-2 text-orange-darken-4" data-testid="bench-direction">
            <v-icon icon="mdi-arrow-decision" size="small" /> {{ $t('ride.towards', { name: placeLabel(bench.direction) }) }}
          </div>
          <div v-if="bench.description" class="text-caption text-medium-emphasis">{{ bench.description }}</div>
        </div>
        <v-btn variant="text" size="small" @click="bench = null">{{ $t('ride.changeBench') }}</v-btn>
      </v-card-text>
      <template v-else>
        <v-tabs v-model="source" grow density="compact">
          <v-tab value="nearby" prepend-icon="mdi-crosshairs-gps">{{ $t('ride.nearby') }}</v-tab>
          <v-tab value="history" prepend-icon="mdi-history">{{ $t('ride.history') }}</v-tab>
          <v-tab value="search" prepend-icon="mdi-magnify">{{ $t('ride.search') }}</v-tab>
        </v-tabs>
        <v-card-text>
          <template v-if="source === 'nearby'">
            <v-progress-linear v-if="nearbyLoading" indeterminate />
            <v-alert v-else-if="nearbyError" type="warning" variant="tonal">{{ nearbyError }}</v-alert>
            <p v-else-if="!nearby.length" class="text-medium-emphasis">{{ $t('ride.noneNearby') }}</p>
            <v-list v-else density="compact" class="pa-0" data-testid="nearby-benches">
              <v-list-item
                v-for="item in nearby"
                :key="item.bench.id"
                :title="item.bench.name"
                :subtitle="
                  $t('ride.distance', { km: formatKm(item.distanceMeters) }) +
                  (item.bench.direction ? ' · ' + $t('ride.towards', { name: placeLabel(item.bench.direction) }) : '')
                "
                @click="selectBench(item.bench)"
              >
                <template #prepend>
                  <v-icon v-bind="typeIcon(item.bench.type)" />
                </template>
              </v-list-item>
            </v-list>
          </template>
          <template v-else-if="source === 'history'">
            <p v-if="!benchHistory.length" class="text-medium-emphasis">{{ $t('ride.noHistory') }}</p>
            <v-list v-else density="compact" class="pa-0" data-testid="bench-history">
              <v-list-item v-for="item in benchHistory" :key="item.id" :title="item.name" prepend-icon="mdi-history" @click="selectBench(item)" />
            </v-list>
          </template>
          <template v-else>
            <v-text-field
              v-model="query"
              :label="$t('ride.searchLabel')"
              prepend-inner-icon="mdi-magnify"
              :loading="searching"
              clearable
              hide-details
              autofocus
              data-testid="bench-search"
            />
            <v-list density="compact" class="pa-0 mt-1" data-testid="bench-results">
              <v-list-item
                v-for="item in found"
                :key="item.id"
                :title="item.name"
                :subtitle="item.direction ? $t('ride.towards', { name: placeLabel(item.direction) }) : undefined"
                @click="selectBench(item)"
              >
                <template #prepend>
                  <v-icon v-bind="typeIcon(item.type)" />
                </template>
              </v-list-item>
            </v-list>
          </template>
        </v-card-text>
      </template>
    </v-card>

    <template v-if="bench">
      <!-- 2. Target: one of the bench's targets -->
      <v-card class="mb-3" :title="$t('ride.target')" prepend-icon="mdi-flag-checkered">
        <v-card-text>
          <v-alert v-if="!bench.targets.length" type="info" variant="tonal">{{ $t('ride.noTargets') }}</v-alert>
          <v-chip-group v-else v-model="targetId" column selected-class="text-primary" data-testid="ride-targets">
            <v-chip v-for="place in bench.targets" :key="place.id" :value="place.id" filter>{{ placeLabel(place) }}</v-chip>
          </v-chip-group>
        </v-card-text>
      </v-card>

      <!-- 3. Time -->
      <v-card class="mb-3" :title="$t('ride.when')" prepend-icon="mdi-clock-outline">
        <v-card-text>
          <v-chip-group v-model="timeMode" mandatory selected-class="text-primary" column>
            <v-chip value="now" filter>{{ $t('drive.now') }}</v-chip>
            <v-chip value="in15" filter>{{ $t('drive.in15') }}</v-chip>
            <v-chip value="in60" filter>{{ $t('drive.in60') }}</v-chip>
            <v-chip value="at" filter>{{ $t('drive.at') }}</v-chip>
          </v-chip-group>
          <v-text-field v-if="timeMode === 'at'" v-model="timeInput" type="datetime-local" :label="$t('ride.time')" hide-details class="mt-2" />
        </v-card-text>
      </v-card>

      <!-- 4. Offers around that time -->
      <div class="d-flex align-center mb-2">
        <span class="text-subtitle-1">{{ $t('ride.offers') }}</span>
        <v-spacer />
        <span v-if="searchWindow" class="text-caption text-medium-emphasis">{{ time(searchWindow.from) }} – {{ time(searchWindow.to) }}</span>
        <v-btn icon="mdi-refresh" variant="text" size="small" :loading="offersLoading" :aria-label="$t('action.refresh')" @click="loadOffers" />
      </div>
      <v-alert v-if="offersError" type="error" variant="tonal" class="mb-2">{{ offersError }}</v-alert>
      <v-alert v-if="!isAuthenticated" type="info" variant="tonal" class="mb-2">
        {{ $t('ride.loginHint') }}
        <template #append>
          <v-btn color="primary" variant="flat" @click="login(locale)">{{ $t('auth.login') }}</v-btn>
        </template>
      </v-alert>
      <v-card v-if="!offersLoading && !offers.length && !offersError" variant="tonal" class="pa-4 text-center mb-3" data-testid="no-offers">
        {{ $t('ride.noOffers') }}
      </v-card>

      <v-card
        v-for="trip in offers"
        :key="trip.id"
        class="mb-3"
        :class="{ 'offer--ignored': isIgnored(trip) }"
        data-testid="offer"
        :data-trip-id="trip.id"
      >
        <v-card-item>
          <v-card-title>{{ $t('ride.offerTitle', { driver: trip.driverName, target: placeLabel(trip.target) }) }}</v-card-title>
          <v-card-subtitle v-if="stopAt(trip)">
            {{ $t('ride.pickupAt', { time: time(stopAt(trip)!.expectedArrivalAt) }) }}
            <template v-if="trip.expectedArrivalAt">· {{ $t('ride.arrival', { time: time(trip.expectedArrivalAt) }) }}</template>
          </v-card-subtitle>
          <template #append>
            <v-menu v-if="!trip.mine">
              <template #activator="{ props: menuProps }">
                <v-btn v-bind="menuProps" icon="mdi-dots-vertical" variant="text" size="small" :aria-label="$t('ride.driverMenu')" />
              </template>
              <v-list>
                <v-list-item
                  :prepend-icon="isIgnored(trip) ? 'mdi-account-check' : 'mdi-account-off'"
                  :title="isIgnored(trip) ? $t('ride.unignoreDriver', { driver: trip.driverName }) : $t('ride.ignoreDriver', { driver: trip.driverName })"
                  @click="toggleDriver(trip)"
                />
              </v-list>
            </v-menu>
          </template>
        </v-card-item>
        <v-card-text class="pt-0">
          <div class="d-flex flex-wrap ga-2 align-center">
            <v-chip v-if="isIgnored(trip)" size="small" prepend-icon="mdi-account-off">{{ $t('ride.driverIgnored') }}</v-chip>
            <v-chip v-if="trip.myAcceptance" size="small" :color="statusColor[trip.myAcceptance.status]" data-testid="acceptance-status">
              {{ $t(`acceptance.${trip.myAcceptance.status}`) }}
            </v-chip>
            <span v-if="stopAt(trip)?.waitingPassengers" class="text-body-2">
              <v-icon icon="mdi-account-multiple" size="small" />
              {{ $t('ride.waiting', { count: stopAt(trip)!.waitingPassengers }, stopAt(trip)!.waitingPassengers) }}
            </span>
            <span v-if="trip.mine" class="text-caption">{{ $t('ride.yourOffer') }}</span>
          </div>
        </v-card-text>
        <v-card-actions v-if="!trip.mine">
          <v-spacer />
          <v-btn
            v-if="trip.myAcceptance"
            color="error"
            :loading="busy === trip.id"
            @click="withdraw(trip)"
          >
            {{ $t('ride.withdraw') }}
          </v-btn>
          <v-btn
            v-else-if="!trip.myAcceptance"
            color="primary"
            variant="flat"
            prepend-icon="mdi-hand-back-right"
            :disabled="isIgnored(trip) || !isAuthenticated || !targetId"
            :loading="busy === trip.id"
            data-testid="accept"
            @click="accept(trip)"
          >
            {{ $t('ride.accept') }}
          </v-btn>
        </v-card-actions>
        <p v-if="!trip.mine && !trip.myAcceptance && !targetId && !isIgnored(trip)" class="text-caption text-medium-emphasis px-4 pb-3">
          {{ $t('ride.chooseTargetFirst') }}
        </p>
      </v-card>
      <p class="text-caption text-medium-emphasis">{{ $t('ride.matchHint', { target: target ? placeLabel(target) : '…' }) }}</p>

      <!-- 5. Save the request: later offers notify the passenger -->
      <v-card variant="tonal" class="mt-3 pa-3" data-testid="save-request">
        <p class="text-body-2 mb-2">{{ $t('ride.saveRequestHint') }}</p>
        <div class="d-flex align-center flex-wrap ga-2">
          <v-btn
            v-if="!requestSaved"
            color="primary"
            variant="flat"
            prepend-icon="mdi-bookmark-plus-outline"
            :disabled="!isAuthenticated || !targetId"
            :loading="savingRequest"
            data-testid="save-request-button"
            @click="saveRequest"
          >
            {{ $t('ride.saveRequest') }}
          </v-btn>
          <v-chip v-else color="success" prepend-icon="mdi-bookmark-check" data-testid="request-saved">{{ $t('ride.requestSavedChip') }}</v-chip>
          <v-btn variant="text" to="/trips" size="small">{{ $t('ride.toMyRequests') }}</v-btn>
        </div>
        <p v-if="!targetId && isAuthenticated" class="text-caption text-medium-emphasis mt-2">{{ $t('ride.chooseTargetToSave') }}</p>
      </v-card>
    </template>
  </v-container>
</template>

<style scoped>
.ride {
  max-width: 640px;
}
.offer--ignored {
  opacity: 0.55;
}
</style>

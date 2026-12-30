<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onMounted, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { deleteRideRequest, myRideRequests, type RideRequest } from '../api/rideRequests'
import type { Trip, TripPassenger } from '../api/client'
import { ApiError } from '../api/problem'
import { acceptedTrips, cancelTrip, confirmPassenger, myTrips, rejectPassenger, withdrawAcceptance } from '../api/trips'
import { isAuthenticated, login } from '../auth/authService'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import PickupCountdown from '../components/PickupCountdown.vue'
import { useToast } from '../composables/useToast'
import { forgetReminders, inboxRevision, syncReminders } from '../notifications/notificationCenter'
import { placeLabel } from '../utils/places'

const { t, d, locale } = useI18n()
const toast = useToast()
const router = useRouter()

const driving = shallowRef<Trip[]>([])
const riding = shallowRef<Trip[]>([])
const requests = shallowRef<RideRequest[]>([])
const loading = ref(false)
const error = ref('')
const busy = ref<string | null>(null)
const toCancel = ref<Trip | null>(null)
const confirmOpen = ref(false)
const cancelling = ref(false)

async function load() {
  if (!isAuthenticated.value) return
  loading.value = true
  error.value = ''
  try {
    const [mine, accepted, saved] = await Promise.all([myTrips(), acceptedTrips(), myRideRequests()])
    driving.value = mine
    requests.value = saved
    // Rides still on first (soonest first, as delivered), cancelled ones after. Trips whose
    // driver rejected us aren't delivered at all (the ACCEPTANCE_REJECTED notification tells).
    const active = (trip: Trip) => trip.status === 'OFFERED'
    riding.value = [...accepted.filter(active), ...accepted.filter((trip) => !active(trip))]
    await syncReminders(accepted)
  } catch (e) {
    error.value = e instanceof ApiError && e.isUnauthenticated ? t('auth.sessionExpired') : (e as Error).message
  } finally {
    loading.value = false
  }
}

async function run(key: string, action: () => Promise<unknown>, success: string) {
  busy.value = key
  try {
    await action()
    toast.success(success)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    busy.value = null
  }
}

// --- as a driver ---
function askCancel(trip: Trip) {
  toCancel.value = trip
  confirmOpen.value = true
}

async function confirmCancel() {
  if (!toCancel.value) return
  cancelling.value = true
  await run(toCancel.value.id, () => cancelTrip(toCancel.value!.id), t('trips.cancelled'))
  cancelling.value = false
  confirmOpen.value = false
}

const decide = (trip: Trip, passenger: TripPassenger, confirm: boolean) =>
  run(
    passenger.id,
    () => (confirm ? confirmPassenger(trip.id, passenger.id) : rejectPassenger(trip.id, passenger.id)),
    t(confirm ? 'trips.confirmed' : 'trips.rejected', { name: passenger.name }),
  )

// --- as a passenger ---
const canWithdraw = (trip: Trip) =>
  trip.status === 'OFFERED' &&
  !!trip.myAcceptance &&
  new Date(trip.myAcceptance.withdrawableUntil).getTime() > Date.now()

const withdraw = (trip: Trip) =>
  run(
    trip.id,
    async () => {
      await withdrawAcceptance(trip.id)
      await forgetReminders(trip.id)
    },
    t('ride.withdrawn'),
  )

// --- saved ride requests ---
const showRequest = (request: RideRequest) => router.push({ path: '/ride', query: { request: request.id } })
const removeRequest = (request: RideRequest) => run(request.id, () => deleteRideRequest(request.id), t('trips.requestDeleted'))

onMounted(load)
watch([isAuthenticated, inboxRevision], load)

// Null only for values the backend hides from non-drivers (measured from the driver's start).
const when = (iso: string | null) => (iso ? `${d(new Date(iso), 'day')}, ${d(new Date(iso), 'time')}` : '')
const time = (iso: string | null) => (iso ? d(new Date(iso), 'time') : '')
const statusColor = { PENDING: 'warning', CONFIRMED: 'success', REJECTED: 'error' } as const
</script>

<template>
  <v-container class="pa-3 trips">
    <v-alert v-if="!isAuthenticated" type="info" variant="tonal">
      {{ $t('trips.loginHint') }}
      <template #append>
        <v-btn color="primary" variant="flat" @click="login(locale)">{{ $t('auth.login') }}</v-btn>
      </template>
    </v-alert>

    <template v-else>
      <div class="d-flex align-center mb-2">
        <v-spacer />
        <v-btn icon="mdi-refresh" variant="text" :loading="loading" :aria-label="$t('action.refresh')" @click="load" />
      </div>
      <v-alert v-if="error" type="error" variant="tonal" class="mb-2">{{ error }}</v-alert>

      <!-- Saved ride requests -->
      <div class="text-subtitle-1 mb-2">{{ $t('trips.requests') }}</div>
      <p v-if="!loading && !requests.length" class="text-body-2 text-medium-emphasis mb-4" data-testid="no-requests">{{ $t('trips.noRequests') }}</p>
      <v-card v-for="request in requests" :key="request.id" class="mb-3" data-testid="request-card" :data-request-id="request.id">
        <v-card-item>
          <v-card-title class="text-wrap">{{ $t('trips.requestTitle', { bench: request.benchName, target: request.targetName }) }}</v-card-title>
          <v-card-subtitle>{{ $t('trips.requestTime', { time: when(request.time), minutes: request.windowMinutes }) }}</v-card-subtitle>
          <template #append>
            <v-chip v-if="request.matchingOffers" color="success" size="small" data-testid="matching-offers">
              {{ $t('trips.matchingOffers', { count: request.matchingOffers }, request.matchingOffers) }}
            </v-chip>
            <v-chip v-else size="small" data-testid="matching-offers">{{ $t('trips.noMatch') }}</v-chip>
          </template>
        </v-card-item>
        <v-card-actions>
          <v-btn color="error" variant="text" :loading="busy === request.id" data-testid="delete-request" @click="removeRequest(request)">
            {{ $t('trips.deleteRequest') }}
          </v-btn>
          <v-spacer />
          <v-btn color="primary" variant="flat" prepend-icon="mdi-magnify" data-testid="show-request" @click="showRequest(request)">
            {{ $t('trips.showRequest') }}
          </v-btn>
        </v-card-actions>
      </v-card>

      <!-- As a passenger -->
      <div class="text-subtitle-1 mb-2 mt-4">{{ $t('trips.asPassenger') }}</div>
      <p v-if="!loading && !riding.length" class="text-body-2 text-medium-emphasis mb-4">{{ $t('trips.noRides') }}</p>
      <v-card v-for="trip in riding" :key="trip.id" class="mb-3" data-testid="ride-card" :data-trip-id="trip.id">
        <template v-if="trip.myAcceptance">
          <v-card-item>
            <v-card-title>{{ $t('ride.offerTitle', { driver: trip.driverName, target: placeLabel(trip.target) }) }}</v-card-title>
            <v-card-subtitle class="text-wrap">
              {{ $t('trips.pickup', { bench: trip.myAcceptance.benchName, time: when(trip.myAcceptance.expectedArrivalAt) }) }}
            </v-card-subtitle>
            <template #append>
              <v-chip v-if="trip.status === 'CANCELLED'" color="error" size="small">{{ $t('trips.status.CANCELLED') }}</v-chip>
              <v-chip v-else size="small" :color="statusColor[trip.myAcceptance.status]" data-testid="acceptance-status">
                {{ $t(`acceptance.${trip.myAcceptance.status}`) }}
              </v-chip>
            </template>
          </v-card-item>
          <v-card-text class="pt-0">
            <p class="text-body-2 mb-1">{{ $t('trips.yourTarget', { target: trip.myAcceptance.targetName }) }}</p>
            <p class="text-body-2 mb-2" data-testid="passengers-at-bench">
              <v-icon icon="mdi-account-multiple" size="small" />
              {{ $t('trips.atBench', { count: trip.myAcceptance.passengersAtBench }, trip.myAcceptance.passengersAtBench) }}
            </p>
            <PickupCountdown
              v-if="trip.status === 'OFFERED' && trip.myAcceptance.status === 'CONFIRMED'"
              :eta="trip.myAcceptance.expectedArrivalAt"
            />
          </v-card-text>
          <v-card-actions v-if="canWithdraw(trip)">
            <v-spacer />
            <v-btn color="error" :loading="busy === trip.id" data-testid="withdraw" @click="withdraw(trip)">{{ $t('ride.withdraw') }}</v-btn>
          </v-card-actions>
        </template>
      </v-card>

      <!-- As a driver -->
      <div class="text-subtitle-1 mb-2 mt-4">{{ $t('trips.asDriver') }}</div>
      <v-card v-if="!loading && !driving.length && !error" variant="tonal" class="pa-4 text-center">
        <p class="mb-3">{{ $t('trips.none') }}</p>
        <v-btn color="primary" to="/drive" prepend-icon="mdi-car">{{ $t('drive.offer') }}</v-btn>
      </v-card>

      <v-card v-for="trip in driving" :key="trip.id" class="mb-3" data-testid="trip-card" :data-trip-id="trip.id">
        <v-card-item>
          <v-card-title>{{ $t('trips.to', { target: placeLabel(trip.target) }) }}</v-card-title>
          <v-card-subtitle>{{ when(trip.departureAt) }} → {{ $t('trips.arrival', { time: time(trip.expectedArrivalAt) }) }}</v-card-subtitle>
        </v-card-item>
        <v-card-text class="pt-0">
          <div class="d-flex flex-wrap ga-3 text-body-2">
            <span><v-icon icon="mdi-seat-passenger" size="small" /> {{ $t('trips.benches', { count: trip.stops.length }, trip.stops.length) }}</span>
            <span><v-icon icon="mdi-eye" size="small" /> {{ $t('trips.views', { count: trip.views }, trip.views) }}</span>
            <span><v-icon icon="mdi-account-multiple" size="small" /> {{ $t('trips.passengers', { count: trip.passengerCount }, trip.passengerCount) }}</span>
          </div>

          <!-- Passengers: confirm or reject -->
          <v-list v-if="trip.passengers.length" density="compact" class="pa-0 mt-2" data-testid="passenger-list">
            <v-list-item v-for="p in trip.passengers" :key="p.id" class="px-0" :data-acceptance-id="p.id">
              <v-list-item-title>{{ $t('trips.passengerLine', { name: p.name, target: p.targetName }) }}</v-list-item-title>
              <v-list-item-subtitle>{{ p.benchName }}</v-list-item-subtitle>
              <template #append>
                <template v-if="p.status === 'PENDING'">
                  <v-btn size="small" variant="text" color="error" :loading="busy === p.id" @click="decide(trip, p, false)">
                    {{ $t('trips.reject') }}
                  </v-btn>
                  <v-btn size="small" variant="flat" color="success" :loading="busy === p.id" @click="decide(trip, p, true)">
                    {{ $t('trips.confirm') }}
                  </v-btn>
                </template>
                <v-chip v-else size="small" :color="statusColor[p.status]">{{ $t(`acceptance.${p.status}`) }}</v-chip>
              </template>
            </v-list-item>
          </v-list>

          <v-list density="compact" class="pa-0 mt-2">
            <v-list-item v-for="stop in trip.stops" :key="stop.benchId" class="px-0" min-height="32">
              <template #prepend><span class="text-medium-emphasis mr-3">{{ time(stop.expectedArrivalAt) }}</span></template>
              <v-list-item-title class="text-body-2">{{ stop.benchName }}</v-list-item-title>
              <template #append>
                <v-chip v-if="stop.waitingPassengers" size="x-small" color="primary" prepend-icon="mdi-account">{{ stop.waitingPassengers }}</v-chip>
              </template>
            </v-list-item>
          </v-list>
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn color="error" prepend-icon="mdi-cancel" @click="askCancel(trip)">{{ $t('trips.cancel') }}</v-btn>
        </v-card-actions>
      </v-card>
    </template>

    <ConfirmDialog
      v-model="confirmOpen"
      :title="$t('trips.cancelTitle')"
      :text="$t('trips.cancelText', { target: toCancel ? placeLabel(toCancel.target) : '' })"
      :confirm-text="$t('trips.cancel')"
      :loading="cancelling"
      @confirm="confirmCancel"
    />
  </v-container>
</template>

<style scoped>
.trips {
  max-width: 640px;
}
</style>

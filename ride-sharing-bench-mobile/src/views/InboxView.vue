<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { describe, inbox, markInboxRead, refreshInbox } from '../notifications/notificationCenter'

const { d } = useI18n()

const icons = {
  PASSENGER_ACCEPTED: 'mdi-hand-back-right',
  PASSENGER_CANCELLED: 'mdi-account-remove',
  ACCEPTANCE_CONFIRMED: 'mdi-check-circle',
  ACCEPTANCE_REJECTED: 'mdi-close-circle',
  TRIP_CANCELLED: 'mdi-cancel',
  RIDE_REQUEST_MATCHED: 'mdi-bookmark-check',
} as const

/** A matching offer opens the saved request under "Mitfahren" (to accept it there), the rest "Fahrten". */
const linkOf = (n: (typeof inbox.value)[number]) =>
  n.type === 'RIDE_REQUEST_MATCHED' && n.params.requestId ? { path: '/ride', query: { request: n.params.requestId } } : '/trips'

/** Unread when the inbox was opened — marked "new" until the next visit. */
const fresh = ref(new Set<string>())

onMounted(async () => {
  await refreshInbox()
  fresh.value = new Set(inbox.value.filter((n) => !n.read).map((n) => n.id))
  await markInboxRead().catch(() => undefined) // clears the badge
})
</script>

<template>
  <v-container class="pa-3" style="max-width: 640px">
    <p v-if="!inbox.length" class="text-medium-emphasis">{{ $t('inbox.empty') }}</p>
    <v-list v-else lines="three" data-testid="inbox">
      <v-list-item
        v-for="n in inbox"
        :key="n.id"
        :prepend-icon="icons[n.type]"
        :title="describe(n).title"
        :to="linkOf(n)"
        :data-type="n.type"
        :data-trip-id="n.tripId"
      >
        <v-list-item-subtitle class="text-wrap">{{ describe(n).text }}</v-list-item-subtitle>
        <template #append>
          <div class="d-flex flex-column align-end">
            <span class="text-caption text-medium-emphasis">{{ d(new Date(n.createdAt), 'time') }}</span>
            <v-badge v-if="fresh.has(n.id)" color="primary" dot inline />
          </div>
        </template>
      </v-list-item>
    </v-list>
  </v-container>
</template>

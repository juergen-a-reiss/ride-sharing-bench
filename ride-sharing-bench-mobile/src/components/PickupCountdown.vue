<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { countdown } from '../notifications/reminders'

// "Pick-up in 12 min" — appears 30 minutes before the driver's ETA at the bench.
const props = defineProps<{ eta: string }>()

const now = ref(new Date())
const timer = setInterval(() => (now.value = new Date()), 15_000)
onBeforeUnmount(() => clearInterval(timer))

const state = computed(() => countdown(new Date(props.eta), now.value))
</script>

<template>
  <v-alert v-if="state.visible" type="success" variant="tonal" density="compact" icon="mdi-timer-sand" data-testid="pickup-countdown">
    {{ state.minutes > 0 ? $t('ride.countdown', { minutes: state.minutes }, state.minutes) : $t('ride.countdownNow') }}
  </v-alert>
</template>

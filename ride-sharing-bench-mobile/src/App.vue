<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useLocale } from 'vuetify'
import { isAuthenticated } from './auth/authService'
import ToastHost from './components/ToastHost.vue'
import { unreadCount } from './notifications/notificationCenter'
import { LOCALE_STORAGE_KEY } from './plugins/i18n'

const { locale, t } = useI18n()
const vuetifyLocale = useLocale()
const route = useRoute()
const router = useRouter()

const title = computed(() => (typeof route.meta.title === 'string' ? t(route.meta.title) : t('app.title')))

watch(
  locale,
  (value) => {
    vuetifyLocale.current.value = value
    document.documentElement.lang = value
    localStorage.setItem(LOCALE_STORAGE_KEY, value)
  },
  { immediate: true },
)
</script>

<template>
  <v-app>
    <v-app-bar color="primary" density="comfortable" class="safe-top">
      <template #prepend>
        <v-btn v-if="route.meta.back" icon="mdi-arrow-left" :aria-label="$t('action.back')" @click="router.back()" />
        <v-icon v-else icon="mdi-seat-passenger" class="ml-2" />
      </template>
      <v-app-bar-title>{{ title }}</v-app-bar-title>
      <template #append>
        <v-btn v-if="isAuthenticated" to="/inbox" :aria-label="$t('inbox.title')" icon data-testid="inbox-button">
          <v-badge :model-value="unreadCount > 0" :content="unreadCount" color="error">
            <v-icon icon="mdi-bell" />
          </v-badge>
        </v-btn>
      </template>
    </v-app-bar>

    <v-main>
      <!-- The ride and drive forms survive switching tabs (e.g. a look at the trips). -->
      <router-view v-slot="{ Component }">
        <keep-alive :include="['RideView', 'DriveView']">
          <component :is="Component" />
        </keep-alive>
      </router-view>
    </v-main>

    <!-- One account, two roles: the same person rides today and drives tomorrow. -->
    <v-bottom-navigation grow color="primary" class="safe-bottom">
      <v-btn to="/ride" prepend-icon="mdi-human-greeting-variant">{{ $t('nav.ride') }}</v-btn>
      <v-btn to="/drive" prepend-icon="mdi-car">{{ $t('nav.drive') }}</v-btn>
      <v-btn to="/trips" prepend-icon="mdi-calendar-clock">{{ $t('nav.tripsShort') }}</v-btn>
      <v-btn to="/settings" prepend-icon="mdi-cog">{{ $t('nav.settings') }}</v-btn>
    </v-bottom-navigation>

    <ToastHost />
  </v-app>
</template>

<style>
/* Notch / gesture bar (viewport-fit=cover in index.html). */
.safe-top {
  padding-top: env(safe-area-inset-top);
}
.safe-bottom {
  padding-bottom: env(safe-area-inset-bottom);
}
</style>

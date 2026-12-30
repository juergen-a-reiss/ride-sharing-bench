<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDisplay, useLocale, useTheme } from 'vuetify'
import { changePassword, displayName, isAuthenticated, login, logout, register } from './auth/authService'
import LanguageSelect from './components/LanguageSelect.vue'
import ToastHost from './components/ToastHost.vue'
import { LOCALE_STORAGE_KEY } from './plugins/i18n'
import { THEME_STORAGE_KEY } from './plugins/vuetify'

const theme = useTheme()
const { mobile } = useDisplay()
const { locale } = useI18n()
const vuetifyLocale = useLocale()

function toggleTheme() {
  const next = theme.global.current.value.dark ? 'light' : 'dark'
  theme.change(next)
  localStorage.setItem(THEME_STORAGE_KEY, next)
}

// Small screens: the overflow menu (language dropdown inside) closes once a language is chosen.
const menuOpen = ref(false)

// One language for both our texts and Vuetify's built-in ones (pagination, etc.).
watch(
  locale,
  (value) => {
    vuetifyLocale.current.value = value
    document.documentElement.lang = value
    localStorage.setItem(LOCALE_STORAGE_KEY, value)
    menuOpen.value = false
  },
  { immediate: true },
)
</script>

<template>
  <v-app>
    <v-app-bar color="primary" density="comfortable">
      <template #prepend>
        <v-icon icon="mdi-seat-passenger" class="ml-2" />
      </template>
      <v-app-bar-title>{{ $t('app.title') }}</v-app-bar-title>
      <!-- Desktop: tabs in the bar. Mobile: bottom navigation (thumb reach) instead. -->
      <v-tabs v-if="!mobile">
        <v-tab to="/map" prepend-icon="mdi-map">{{ $t('nav.map') }}</v-tab>
        <v-tab to="/benches" prepend-icon="mdi-format-list-bulleted">{{ $t('nav.list') }}</v-tab>
      </v-tabs>
      <template #append>
        <template v-if="!mobile">
          <template v-if="!isAuthenticated">
            <v-btn variant="text" prepend-icon="mdi-login" @click="login(locale)">
              {{ $t('auth.login') }}
            </v-btn>
            <v-btn variant="text" prepend-icon="mdi-account-plus" class="mr-2" @click="register(locale)">
              {{ $t('auth.register') }}
            </v-btn>
          </template>
          <v-menu v-else>
            <template #activator="{ props: menuProps }">
              <v-btn v-bind="menuProps" variant="text" prepend-icon="mdi-account-circle" class="mr-2">
                {{ displayName }}
              </v-btn>
            </template>
            <v-list>
              <v-list-item :title="$t('auth.changePassword')" prepend-icon="mdi-lock-reset" @click="changePassword(locale)" />
              <v-list-item :title="$t('auth.logout')" prepend-icon="mdi-logout" @click="logout" />
            </v-list>
          </v-menu>
          <LanguageSelect variant="solo-filled" class="mr-2" />
          <v-btn
            :icon="theme.global.current.value.dark ? 'mdi-weather-sunny' : 'mdi-weather-night'"
            variant="text"
            :title="$t('theme.toggle')"
            @click="toggleTheme"
          />
        </template>
        <v-menu v-else v-model="menuOpen">
          <template #activator="{ props: menuProps }">
            <v-btn v-bind="menuProps" icon="mdi-dots-vertical" :aria-label="$t('settings.title')" />
          </template>
          <v-list>
            <template v-if="!isAuthenticated">
              <v-list-item :title="$t('auth.login')" prepend-icon="mdi-login" @click="login(locale)" />
              <v-list-item :title="$t('auth.register')" prepend-icon="mdi-account-plus" @click="register(locale)" />
            </template>
            <template v-else>
              <v-list-item :title="displayName" prepend-icon="mdi-account-circle" disabled />
              <v-list-item :title="$t('auth.changePassword')" prepend-icon="mdi-lock-reset" @click="changePassword(locale)" />
              <v-list-item :title="$t('auth.logout')" prepend-icon="mdi-logout" @click="logout" />
            </template>
            <v-divider />
            <!-- .stop: opening the dropdown must not close the menu; choosing does (see menuOpen). -->
            <v-list-item @click.stop>
              <LanguageSelect />
            </v-list-item>
            <v-divider />
            <v-list-item
              :title="$t('theme.toggle')"
              :prepend-icon="theme.global.current.value.dark ? 'mdi-weather-sunny' : 'mdi-weather-night'"
              @click="toggleTheme"
            />
          </v-list>
        </v-menu>
      </template>
    </v-app-bar>

    <v-main>
      <router-view />
    </v-main>

    <v-bottom-navigation v-if="mobile" grow color="primary">
      <v-btn to="/map" prepend-icon="mdi-map" stacked>{{ $t('nav.map') }}</v-btn>
      <v-btn to="/benches" prepend-icon="mdi-format-list-bulleted" stacked>{{ $t('nav.list') }}</v-btn>
    </v-bottom-navigation>

    <ToastHost />
  </v-app>
</template>

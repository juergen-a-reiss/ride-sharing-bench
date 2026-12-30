<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useTheme } from 'vuetify'
import { changePassword, displayName, isAuthenticated, login, logout, register } from '../auth/authService'
import LanguageSelect from '../components/LanguageSelect.vue'
import { THEME_STORAGE_KEY } from '../plugins/vuetify'
import { ignoredBenches, setBenchIgnored, startPoints } from '../storage/driverStore'
import { ignoredDrivers, setDriverIgnored, setTimeWindow, TIME_WINDOW_OPTIONS, timeWindowMinutes } from '../storage/passengerStore'

const { locale } = useI18n()
const theme = useTheme()

function setTheme(dark: boolean) {
  const next = dark ? 'dark' : 'light'
  theme.change(next)
  localStorage.setItem(THEME_STORAGE_KEY, next)
}
</script>

<template>
  <v-container class="pa-3 settings">
    <v-list>
      <v-list-subheader>{{ $t('settings.account') }}</v-list-subheader>
      <template v-if="isAuthenticated">
        <v-list-item prepend-icon="mdi-account-circle" :title="displayName" :subtitle="$t('auth.stayLoggedIn')" data-testid="account" />
        <v-list-item prepend-icon="mdi-lock-reset" :title="$t('auth.changePassword')" data-testid="change-password" @click="changePassword(locale)" />
        <v-list-item prepend-icon="mdi-logout" :title="$t('auth.logout')" data-testid="logout" @click="logout" />
      </template>
      <template v-else>
        <v-list-item prepend-icon="mdi-account-off" :title="$t('settings.notLoggedIn')">
          <template #append>
            <v-btn color="primary" variant="flat" prepend-icon="mdi-login" @click="login(locale)">{{ $t('auth.login') }}</v-btn>
          </template>
        </v-list-item>
        <v-list-item prepend-icon="mdi-account-plus" :title="$t('auth.register')" data-testid="register" @click="register(locale)" />
      </template>

      <v-list-subheader>{{ $t('settings.passenger') }}</v-list-subheader>
      <v-list-item prepend-icon="mdi-clock-outline" :title="$t('settings.timeWindow')" :subtitle="$t('settings.timeWindowHint')">
        <template #append>
          <v-select
            :model-value="timeWindowMinutes"
            :items="TIME_WINDOW_OPTIONS.map((m) => ({ title: $t('settings.plusMinus', { minutes: m }), value: m }))"
            density="compact"
            variant="outlined"
            hide-details
            style="min-width: 128px"
            data-testid="time-window"
            @update:model-value="setTimeWindow"
          />
        </template>
      </v-list-item>
      <v-list-item prepend-icon="mdi-account-off" :title="$t('settings.ignoredDrivers')" :subtitle="ignoredDrivers.length ? '' : $t('settings.noIgnoredDrivers')" />
      <v-list-item v-for="driver in ignoredDrivers" :key="driver.ref" :title="driver.name" class="pl-12" data-testid="ignored-driver">
        <template #append>
          <v-btn variant="text" size="small" @click="setDriverIgnored(driver, false)">{{ $t('settings.unignore') }}</v-btn>
        </template>
      </v-list-item>

      <v-list-subheader>{{ $t('settings.driver') }}</v-list-subheader>
      <v-list-item
        prepend-icon="mdi-home-map-marker"
        :title="$t('startPoints.title')"
        :subtitle="$t('settings.startPointCount', { count: startPoints.length }, startPoints.length)"
        to="/start-points"
        append-icon="mdi-chevron-right"
      />
      <v-list-item prepend-icon="mdi-eye-off" :title="$t('settings.ignoredBenches')" :subtitle="ignoredBenches.length ? '' : $t('settings.noIgnoredBenches')" />
      <v-list-item v-for="bench in ignoredBenches" :key="bench.id" :title="bench.name" class="pl-12" data-testid="ignored-bench">
        <template #append>
          <v-btn variant="text" size="small" @click="setBenchIgnored(bench, false)">{{ $t('settings.unignore') }}</v-btn>
        </template>
      </v-list-item>

      <v-list-subheader>{{ $t('report.help') }}</v-list-subheader>
      <v-list-item
        prepend-icon="mdi-bug-outline"
        :title="$t('report.menu')"
        :subtitle="$t('report.menuHint')"
        to="/report"
        data-testid="report-problem"
      />

      <v-list-subheader>{{ $t('settings.display') }}</v-list-subheader>
      <v-list-item prepend-icon="mdi-web" :title="$t('settings.language')">
        <template #append>
          <LanguageSelect />
        </template>
      </v-list-item>
      <v-list-item prepend-icon="mdi-theme-light-dark" :title="$t('settings.darkMode')">
        <template #append>
          <v-switch
            :model-value="theme.global.current.value.dark"
            color="primary"
            hide-details
            density="compact"
            @update:model-value="setTheme(!!$event)"
          />
        </template>
      </v-list-item>
    </v-list>
  </v-container>
</template>

<style scoped>
.settings {
  max-width: 640px;
}
</style>

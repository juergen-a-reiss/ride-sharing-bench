<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Capacitor } from '@capacitor/core'
import { ApiError } from '../api/problem'
import { PROBLEM_CATEGORIES, sendProblemReport, type ProblemCategory, type ProblemReportCreated } from '../api/problemReports'
import { isAuthenticated, login } from '../auth/authService'
import { APP_VERSION, collectDiagnostics } from '../diagnostics/diagnostics'
import { currentPosition } from '../utils/geolocation'

// A problem report: the user's description plus what the app collected on the phone
// (src/diagnostics). The user sees exactly what is sent; location data only if they agree.

const MIN_LENGTH = 10
const MAX_LENGTH = 4000

const { t, locale } = useI18n()

const category = ref<ProblemCategory | null>(null)
const description = ref('')
const includeLocation = ref(false)
const showData = ref(false)
const sending = ref(false)
const error = ref('')
const sent = ref<ProblemReportCreated | null>(null)

const categories = computed(() => PROBLEM_CATEGORIES.map((value) => ({ value, title: t(`report.category.${value}`) })))
const valid = computed(() => !!category.value && description.value.trim().length >= MIN_LENGTH && description.value.length <= MAX_LENGTH)

// The current GPS position — asked for only when the user allows location data.
const gps = ref<unknown>(null)
watch(includeLocation, async (allowed) => {
  gps.value = null
  if (!allowed) return
  try {
    gps.value = await currentPosition()
  } catch (e) {
    gps.value = { error: (e as Error).message || String(e) }
  }
})

function diagnostics() {
  return collectDiagnostics({ includeLocation: includeLocation.value }, includeLocation.value ? { gps: gps.value } : {})
}

// What would be sent, refreshed whenever it is looked at or the consent changes.
const preview = ref('')
watch([showData, includeLocation, gps], () => {
  if (showData.value) preview.value = JSON.stringify(diagnostics(), null, 2)
})

async function send() {
  if (!valid.value) return
  sending.value = true
  error.value = ''
  try {
    sent.value = await sendProblemReport({
      category: category.value!,
      description: description.value.trim(),
      appVersion: APP_VERSION,
      platform: Capacitor.getPlatform(),
      includesLocation: includeLocation.value,
      diagnostics: diagnostics(),
    })
  } catch (e) {
    error.value = e instanceof ApiError && e.isUnauthenticated ? t('auth.sessionExpired') : (e as Error).message
  } finally {
    sending.value = false
  }
}

function another() {
  sent.value = null
  description.value = ''
  category.value = null
  includeLocation.value = false
  showData.value = false
}
</script>

<template>
  <v-container class="pa-3 report">
    <v-alert v-if="!isAuthenticated" type="info" variant="tonal" class="mb-3">
      {{ $t('report.loginHint') }}
      <template #append>
        <v-btn color="primary" variant="flat" @click="login(locale)">{{ $t('auth.login') }}</v-btn>
      </template>
    </v-alert>

    <v-card v-if="sent" prepend-icon="mdi-check-circle" :title="$t('report.thanks')" data-testid="report-sent">
      <v-card-text>
        <p class="mb-2">{{ $t('report.sentText') }}</p>
        <p>
          {{ $t('report.reference') }} <strong class="text-mono" data-testid="report-id">{{ sent.id }}</strong>
        </p>
      </v-card-text>
      <v-card-actions>
        <v-btn variant="text" @click="another">{{ $t('report.another') }}</v-btn>
      </v-card-actions>
    </v-card>

    <v-card v-else :title="$t('report.title')" prepend-icon="mdi-bug-outline">
      <v-card-text>
        <p class="text-body-2 mb-3">{{ $t('report.intro') }}</p>
        <v-select
          v-model="category"
          :items="categories"
          :label="$t('report.categoryLabel')"
          class="mb-2"
          data-testid="report-category"
        />
        <v-textarea
          v-model="description"
          :label="$t('report.description')"
          :hint="$t('report.descriptionHint')"
          persistent-hint
          :counter="MAX_LENGTH"
          :rules="[(v: string) => v.trim().length >= MIN_LENGTH || $t('report.tooShort', { min: MIN_LENGTH })]"
          rows="5"
          auto-grow
          data-testid="report-description"
        />
        <v-checkbox v-model="includeLocation" hide-details class="mt-2" data-testid="report-location">
          <template #label>
            <span>
              {{ $t('report.includeLocation') }}
              <span class="d-block text-caption text-medium-emphasis">{{ $t('report.includeLocationHint') }}</span>
            </span>
          </template>
        </v-checkbox>

        <v-expansion-panels v-model="showData" class="mt-3" flat>
          <v-expansion-panel :value="true" data-testid="report-data">
            <v-expansion-panel-title>{{ $t('report.showData') }}</v-expansion-panel-title>
            <v-expansion-panel-text>
              <p class="text-caption text-medium-emphasis mb-2">{{ $t('report.dataHint') }}</p>
              <pre class="report__data" data-testid="report-data-json">{{ preview }}</pre>
            </v-expansion-panel-text>
          </v-expansion-panel>
        </v-expansion-panels>

        <v-alert v-if="error" type="error" variant="tonal" class="mt-3">{{ error }}</v-alert>
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn
          color="primary"
          variant="flat"
          prepend-icon="mdi-send"
          :disabled="!valid || !isAuthenticated"
          :loading="sending"
          data-testid="report-send"
          @click="send"
        >
          {{ $t('report.send') }}
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-container>
</template>

<style scoped>
.report {
  max-width: 640px;
}
.report__data {
  font-size: 11px;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
}
.text-mono {
  font-family: monospace;
}
</style>

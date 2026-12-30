<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { LANGUAGES } from '../i18n/languages'

/** The language dropdown: each language named in itself, alphabetically. Stored by App.vue. */
defineProps<{ variant?: 'outlined' | 'solo-filled' | 'plain' | 'underlined' }>()
const { locale } = useI18n()
</script>

<template>
  <v-select
    v-model="locale"
    :items="LANGUAGES"
    item-title="name"
    item-value="code"
    :aria-label="$t('settings.language')"
    :variant="variant ?? 'outlined'"
    density="compact"
    hide-details
    class="language-select"
    data-testid="language-select"
  />
</template>

<style scoped>
.language-select {
  min-width: 160px;
  max-width: 200px;
}
</style>

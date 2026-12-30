<!--
  Copyright 2026 Dr. Juergen A. Reiss
  SPDX-License-Identifier: EUPL-1.2
-->
<script setup lang="ts">
import { useToast } from '../composables/useToast'

const { message, color, visible } = useToast()
</script>

<template>
  <v-snackbar v-model="visible" :color="color" location="bottom right" :timeout="6000">
    {{ message }}
  </v-snackbar>
</template>

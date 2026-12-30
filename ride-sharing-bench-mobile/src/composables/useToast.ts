// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { nextTick, ref } from 'vue'

type ToastColor = 'success' | 'error' | 'info'

// Module-level state shared by every caller, rendered once by ToastHost in App.vue.
const message = ref('')
const color = ref<ToastColor>('info')
const visible = ref(false)

export function useToast() {
  async function show(text: string, kind: ToastColor = 'info') {
    if (visible.value) {
      visible.value = false // restart the auto-dismiss timer for the new message
      await nextTick()
    }
    message.value = text
    color.value = kind
    visible.value = true
  }

  return {
    message,
    color,
    visible,
    success: (text: string) => show(text, 'success'),
    error: (text: string) => show(text, 'error'),
  }
}

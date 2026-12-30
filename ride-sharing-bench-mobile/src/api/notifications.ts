// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type AppNotification } from './client'
import { unwrap } from './problem'

export async function fetchInbox(since?: string): Promise<AppNotification[]> {
  return unwrap(await api.GET('/api/v1/notifications', { params: { query: since ? { since } : {} } }))
}

export async function markAllRead(): Promise<void> {
  unwrap(await api.POST('/api/v1/notifications/read'))
}

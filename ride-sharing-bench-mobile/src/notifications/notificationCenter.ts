// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { LocalNotifications } from '@capacitor/local-notifications'
import { computed, ref, shallowRef, watch } from 'vue'
import type { AppNotification, Trip } from '../api/client'
import { fetchInbox, markAllRead } from '../api/notifications'
import { isAuthenticated } from '../auth/authService'
import { i18n } from '../plugins/i18n'
import { readPref, writePref } from '../storage/prefs'
import { numericId, upcomingReminders } from './reminders'

// Until real push exists (FCM / APNs), the app polls its inbox while it's open and turns
// new entries into local notifications. ETA reminders for a confirmed pickup are local
// notifications scheduled on the phone, so they also fire while the app is closed.

const POLL_INTERVAL_MS = 30_000
const SHOWN_KEY = 'notifications.shown'
const REMINDERS_KEY = 'notifications.reminders'
const SHOWN_LIMIT = 200

export const inbox = shallowRef<AppNotification[]>([])
export const unreadCount = computed(() => inbox.value.filter((n) => !n.read).length)
/** Increases whenever new notifications arrived — views watch it to reload their data. */
export const inboxRevision = ref(0)

let shown: string[] = []
/** tripId -> ISO eta the reminders were scheduled for */
let reminders: Record<string, string> = {}
let timer: ReturnType<typeof setInterval> | undefined
let permission: Promise<boolean> | undefined

/** Title and text of a notification, in the current language. */
export function describe(n: AppNotification): { title: string; text: string } {
  const { t, d } = i18n.global
  const p = n.params
  const time = p.eta ? d(new Date(p.eta), 'time') : ''
  const others = Number(p.othersWaiting ?? 0)
  const count = Number(p.passengersAtBench ?? 0)
  // Plural forms: "0 | 1 | n" — the number that matters depends on the type.
  const plural = n.type === 'PASSENGER_CANCELLED' ? others : count
  return {
    title: t(`notification.${n.type}.title`, { ...p, time }),
    text: t(`notification.${n.type}.text`, { ...p, time, others, count }, plural),
  }
}

async function mayNotify(): Promise<boolean> {
  permission ??= (async () => {
    try {
      const current = await LocalNotifications.checkPermissions()
      if (current.display === 'granted') return true
      if (current.display === 'denied') return false
      return (await LocalNotifications.requestPermissions()).display === 'granted'
    } catch {
      return false // e.g. a browser without the Notification API
    }
  })()
  return permission
}

async function showLocal(id: number, title: string, body: string, at?: Date) {
  if (!(await mayNotify())) return
  try {
    await LocalNotifications.schedule({
      notifications: [{ id, title, body, schedule: at ? { at, allowWhileIdle: true } : undefined }],
    })
  } catch (error) {
    console.warn('Local notification failed', error)
  }
}

/** Reminders 30, 10 and 0 minutes before the driver arrives at the bench. */
async function scheduleReminders(tripId: string, eta: string, benchName: string) {
  if (reminders[tripId] === eta) return
  await cancelReminders(tripId)
  const { t } = i18n.global
  for (const r of upcomingReminders(new Date(eta))) {
    const text = r.minutesBefore === 0 ? t('reminder.now', { bench: benchName }) : t('reminder.soon', { bench: benchName, minutes: r.minutesBefore })
    await showLocal(numericId(`${tripId}:${r.minutesBefore}`), t('reminder.title'), text, r.at)
  }
  reminders = { ...reminders, [tripId]: eta }
  await writePref(REMINDERS_KEY, reminders)
}

async function cancelReminders(tripId: string) {
  if (!(tripId in reminders)) return
  try {
    await LocalNotifications.cancel({ notifications: [30, 10, 0].map((m) => ({ id: numericId(`${tripId}:${m}`) })) })
  } catch {
    // nothing scheduled (e.g. no permission)
  }
  const { [tripId]: _removed, ...rest } = reminders
  reminders = rest
  await writePref(REMINDERS_KEY, reminders)
}

/** Keeps the reminders in line with the passenger's accepted trips (call after loading them). */
export async function syncReminders(accepted: Trip[]) {
  const active = new Set<string>()
  for (const trip of accepted) {
    const acceptance = trip.myAcceptance
    if (trip.status === 'OFFERED' && acceptance?.status === 'CONFIRMED') {
      active.add(trip.id)
      await scheduleReminders(trip.id, acceptance.expectedArrivalAt, acceptance.benchName)
    }
  }
  for (const tripId of Object.keys(reminders)) if (!active.has(tripId)) await cancelReminders(tripId)
}

/** Forgets the reminders of a trip the passenger withdrew from. */
export const forgetReminders = cancelReminders

export async function refreshInbox(): Promise<void> {
  if (!isAuthenticated.value) {
    inbox.value = []
    return
  }
  try {
    inbox.value = await fetchInbox()
  } catch {
    return // offline or session ended — try again next time
  }
  const fresh = inbox.value.filter((n) => !n.read && !shown.includes(n.id))
  if (!fresh.length) return
  for (const n of [...fresh].reverse()) {
    const { title, text } = describe(n)
    await showLocal(numericId(n.id), title, text)
    if (n.type === 'ACCEPTANCE_CONFIRMED' && n.params.eta) await scheduleReminders(n.tripId, n.params.eta, n.params.benchName ?? '')
    if (n.type === 'ACCEPTANCE_REJECTED' || n.type === 'TRIP_CANCELLED') await cancelReminders(n.tripId)
  }
  shown = [...fresh.map((n) => n.id), ...shown].slice(0, SHOWN_LIMIT)
  await writePref(SHOWN_KEY, shown)
  inboxRevision.value++
}

export async function markInboxRead(): Promise<void> {
  if (!unreadCount.value) return
  await markAllRead()
  inbox.value = inbox.value.map((n) => ({ ...n, read: true }))
}

/** Called once at startup: polls while the app is open and logged in. */
export async function startNotificationCenter(): Promise<void> {
  shown = await readPref(SHOWN_KEY, [])
  reminders = await readPref(REMINDERS_KEY, {})
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') void refreshInbox()
  })
  watch(
    isAuthenticated,
    (loggedIn) => {
      clearInterval(timer)
      void refreshInbox()
      if (loggedIn) timer = setInterval(() => void refreshInbox(), POLL_INTERVAL_MS)
    },
    { immediate: true },
  )
}

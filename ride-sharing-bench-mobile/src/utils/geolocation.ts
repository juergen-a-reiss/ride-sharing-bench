// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { Geolocation } from '@capacitor/geolocation'

export interface Position {
  latitude: number
  longitude: number
}

/** The device's position — native GPS in the app, the browser's geolocation on the web. */
export async function currentPosition(): Promise<Position> {
  const position = await Geolocation.getCurrentPosition({ enableHighAccuracy: true, timeout: 15_000, maximumAge: 60_000 })
  return { latitude: position.coords.latitude, longitude: position.coords.longitude }
}

/** API points are typed nullable (the request DTO shares the type); responses always carry both. */
export function toPosition(point: { latitude: number | null; longitude: number | null }): Position {
  return { latitude: point.latitude as number, longitude: point.longitude as number }
}

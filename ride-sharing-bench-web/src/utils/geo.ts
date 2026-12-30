// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

const EARTH_RADIUS_METERS = 6_371_008.8

/** Line-of-sight distance in meters — the same formula the backend validates with. */
export function distanceMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180
  const dLat = toRad(lat2 - lat1)
  const dLon = toRad(lon2 - lon1)
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2
  return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(a))
}

const toRad = (deg: number) => (deg * Math.PI) / 180
const toDeg = (rad: number) => (rad * 180) / Math.PI

// Mirror the backend (RideSharingBenchProperties.Benches, BenchDirection.kt); the backend
// validates, these give immediate feedback while editing.
export const DIRECTION_TOLERANCE_DEGREES = 60
export const DIRECTION_NEAR_METERS = 1_000
export const MAX_DIRECTION_DISTANCE_METERS = 50_000

/** Initial compass bearing from point 1 to point 2 (0 = north, 90 = east). */
export function bearingDegrees(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const phi1 = toRad(lat1)
  const phi2 = toRad(lat2)
  const dLon = toRad(lon2 - lon1)
  const y = Math.sin(dLon) * Math.cos(phi2)
  const x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon)
  return (toDeg(Math.atan2(y, x)) + 360) % 360
}

/** Smallest angle between two bearings, 0..180. */
export function angleBetween(a: number, b: number): number {
  const difference = Math.abs(a - b) % 360
  return difference > 180 ? 360 - difference : difference
}

interface Point {
  latitude: number
  longitude: number
}

/** Whether [place] lies in the direction of [direction] as seen from [bench] (one side of the road). */
export function isInDirection(bench: Point, direction: Point, place: Point, toleranceDegrees = DIRECTION_TOLERANCE_DEGREES): boolean {
  if (distanceMeters(bench.latitude, bench.longitude, place.latitude, place.longitude) <= DIRECTION_NEAR_METERS) return true
  const towardsDirection = bearingDegrees(bench.latitude, bench.longitude, direction.latitude, direction.longitude)
  const towardsPlace = bearingDegrees(bench.latitude, bench.longitude, place.latitude, place.longitude)
  return angleBetween(towardsDirection, towardsPlace) <= toleranceDegrees
}

/** The point [meters] away from [start] in direction [bearing] (for drawing). */
export function destinationPoint(start: Point, bearing: number, meters: number): Point {
  const delta = meters / EARTH_RADIUS_METERS
  const theta = toRad(bearing)
  const phi1 = toRad(start.latitude)
  const lambda1 = toRad(start.longitude)
  const phi2 = Math.asin(Math.sin(phi1) * Math.cos(delta) + Math.cos(phi1) * Math.sin(delta) * Math.cos(theta))
  const lambda2 = lambda1 + Math.atan2(Math.sin(theta) * Math.sin(delta) * Math.cos(phi1), Math.cos(delta) - Math.sin(phi1) * Math.sin(phi2))
  return { latitude: toDeg(phi2), longitude: toDeg(lambda2) }
}

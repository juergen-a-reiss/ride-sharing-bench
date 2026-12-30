// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

/** RFC 9457 Problem Details, as returned by the backend for every error. */
export interface ProblemDetail {
  type?: string
  title?: string
  status?: number
  detail?: string
  instance?: string
}

export class ApiError extends Error {
  readonly status: number
  readonly problem: ProblemDetail | undefined

  constructor(status: number, problem: ProblemDetail | undefined, fallback: string) {
    super(problem?.detail || problem?.title || fallback)
    this.name = 'ApiError'
    this.status = status
    this.problem = problem
  }

  get isConflict() {
    return this.status === 409
  }

  /** Not (or no longer) logged in, e.g. the session ended in the meantime. */
  get isUnauthenticated() {
    return this.status === 401
  }
}

function isProblem(value: unknown): value is ProblemDetail {
  return typeof value === 'object' && value !== null && ('title' in value || 'detail' in value || 'status' in value)
}

/** Unwraps an openapi-fetch result: returns data, or throws an ApiError. */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.error !== undefined || !result.response.ok) {
    const problem = isProblem(result.error) ? result.error : undefined
    throw new ApiError(result.response.status, problem, result.response.statusText || 'Request failed')
  }
  return result.data as T
}

// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api } from './client'
import type { components } from './schema'
import { unwrap } from './problem'

export type ProblemReportRequest = components['schemas']['ProblemReportRequest']
export type ProblemCategory = NonNullable<ProblemReportRequest['category']>
export type ProblemReportCreated = components['schemas']['ProblemReportCreatedResponse']

export const PROBLEM_CATEGORIES: ProblemCategory[] = ['DRIVE', 'RIDE', 'TRIPS', 'ACCOUNT', 'MAP', 'OTHER']

export async function sendProblemReport(report: ProblemReportRequest): Promise<ProblemReportCreated> {
  return unwrap(await api.POST('/api/v1/problem-reports', { body: report }))
}

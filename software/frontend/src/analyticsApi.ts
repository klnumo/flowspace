import { api, request, type ProcessAnalytics, type TaskAnalytics } from './api'

export interface StepAnalytics extends TaskAnalytics {
  overdueCount: number
}

export interface InstanceSummary {
  startedCount: number
  completedCount: number
  activeCount: number
  averageDurationSeconds: number
}

export interface OverdueSummary {
  completedTaskCount: number
  openTaskCount: number
  tasksWithDueDateCount: number
  completedLateCount: number
  openOverdueCount: number
  overdueCount: number
  /** Доля 0..1 среди задач со сроком. */
  overdueShare: number
}

export interface DailyAnalytics {
  /** Календарный день UTC в формате yyyy-MM-dd. */
  date: string
  startedInstances: number
  completedInstances: number
  completedTasks: number
  lateTasks: number
}

export interface AnalyticsReport extends Omit<ProcessAnalytics, 'tasks'> {
  tasks: StepAnalytics[]
  instances: InstanceSummary
  overdue: OverdueSummary
  daily: DailyAnalytics[]
  /** Истории за период больше, чем сервер читает за раз: детали посчитаны по самым новым записям. */
  truncated: boolean
}

export const analyticsApi = {
  getReport: (token: string, days: number) =>
    request<AnalyticsReport>(token, `/api/v1/analytics/processes?days=${days}`),
  downloadCsv: (token: string, days: number) => api.downloadAnalyticsCsv(token, days),
}

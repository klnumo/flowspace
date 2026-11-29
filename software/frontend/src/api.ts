import { t } from './i18n'

export interface FormField {
  id: string
  label: string
  type: 'string' | 'number' | 'integer' | 'boolean' | 'date' | 'file'
  required: boolean
  minLength?: number
  maxLength?: number
  minimum?: number
  maximum?: number
  options: Array<string | number | boolean>
}

export interface ProcessDefinition {
  id: string
  key: string
  name: string
  version: number
  tenantId: string
  startFormFields: FormField[]
}

export interface ProcessInstance {
  id: string
  processDefinitionKey: string
  businessKey?: string
  tenantId: string
  status: 'RUNNING' | 'COMPLETED'
}

export interface ProcessTask {
  id: string
  name: string
  processInstanceId: string
  assignee: string | null
  createdAt?: string
  dueDate?: string | null
  overdue: boolean
  claimable: boolean
  candidateGroups: string[]
  candidateUsers: string[]
  formFields: FormField[]
}

export interface ProcessVersion {
  id: string
  key: string
  name: string
  version: number
  deployedAt?: string | null
}

export interface TaskPage {
  page: number
  size: number
  hasNext: boolean
  overdueTotal: number
  items: ProcessTask[]
}

export interface ProcessDraft {
  dsl: {
    process: { key: string; name: string; version: number }
    [key: string]: unknown
  }
  bpmnXml: string
  warnings: string[]
}

export interface TaskAnalytics {
  processDefinitionKey: string
  taskDefinitionKey: string
  taskName: string
  completedCount: number
  averageDurationSeconds: number
  medianDurationSeconds: number
  maxDurationSeconds: number
}

export interface ProcessAnalytics {
  generatedAt: string
  from: string
  to: string
  tasks: TaskAnalytics[]
}

interface ApiProblem {
  detail?: string
  title?: string
}

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL ?? ''

export async function request<T>(token: string, path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${apiBaseUrl}${path}`, {
    ...init,
    headers: {
      Authorization: token.startsWith('Basic ') ? token : `Bearer ${token}`,
      ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
      ...init?.headers,
    },
  })

  if (!response.ok) {
    let message = response.status === 403
      ? t('Недостаточно прав: для этого действия нужна роль process:write.')
      : t('Ошибка API ({status})', { status: response.status })
    try {
      const problem = (await response.json()) as ApiProblem
      message = problem.detail || problem.title || message
    } catch {
      // Some HTTP errors have no response body.
    }
    throw new Error(message)
  }

  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

async function download(token: string, path: string, filename: string): Promise<void> {
  const response = await fetch(`${apiBaseUrl}${path}`, {
    headers: {
      Authorization: token.startsWith('Basic ') ? token : `Bearer ${token}`,
    },
  })
  if (!response.ok) throw new Error(t('Ошибка API ({status})', { status: response.status }))
  const blob = await response.blob()
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}

export const api = {
  listDefinitions: (token: string) =>
    request<ProcessDefinition[]>(token, '/api/v1/process-definitions'),

  listTasks: (token: string, page = 0, size = 20) =>
    request<TaskPage>(token, `/api/v1/tasks?page=${page}&size=${size}`),

  deployDefinition: (token: string, body: { processKey: string; name: string; bpmnXml: string }) =>
    request<ProcessDefinition>(token, '/api/v1/process-definitions', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  generateProcessDraft: (token: string, description: string) =>
    request<ProcessDraft>(token, '/api/v1/ai/process-drafts', {
      method: 'POST',
      body: JSON.stringify({ description }),
    }),

  startInstance: (
    token: string,
    processKey: string,
    body: { businessKey?: string; variables: Record<string, unknown> },
  ) =>
    request<ProcessInstance>(
      token,
      `/api/v1/process-definitions/${encodeURIComponent(processKey)}/instances`,
      { method: 'POST', body: JSON.stringify(body) },
    ),

  claimTask: (token: string, taskId: string) =>
    request<void>(token, `/api/v1/tasks/${encodeURIComponent(taskId)}/claim`, { method: 'POST' }),

  unclaimTask: (token: string, taskId: string) =>
    request<void>(token, `/api/v1/tasks/${encodeURIComponent(taskId)}/unclaim`, { method: 'POST' }),

  listVersions: (token: string, processKey: string) =>
    request<ProcessVersion[]>(token, `/api/v1/process-definitions/${encodeURIComponent(processKey)}/versions`),

  getVersionXml: (token: string, processKey: string, version: number) =>
    request<{ key: string; version: number; bpmnXml: string }>(
      token,
      `/api/v1/process-definitions/${encodeURIComponent(processKey)}/versions/${version}`,
    ),

  completeTask: (token: string, taskId: string, variables: Record<string, unknown>) =>
    request<void>(token, `/api/v1/tasks/${encodeURIComponent(taskId)}/complete`, {
      method: 'POST',
      body: JSON.stringify({ variables }),
    }),

  getInstance: (token: string, instanceId: string) =>
    request<ProcessInstance>(
      token,
      `/api/v1/process-instances/${encodeURIComponent(instanceId)}`,
    ),

  getAnalytics: (token: string, days = 30) =>
    request<ProcessAnalytics>(token, `/api/v1/analytics/processes?days=${days}`),
  downloadAnalyticsCsv: (token: string, days = 30) =>
    download(token, `/api/v1/analytics/processes.csv?days=${days}`, `process-analytics-${days}d.csv`),
}

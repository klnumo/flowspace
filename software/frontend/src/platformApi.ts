import { request } from './api'
import { t } from './i18n'

/** Notifications, delegation, comments, attachments, profile and tariffs of the backend. */
export type NotificationType =
  | 'TASK_ASSIGNED' | 'TASK_AVAILABLE' | 'TASK_OVERDUE' | 'TASK_ESCALATED' | 'TASK_DELEGATED'
  | 'TASK_RETURNED' | 'COMMENT_ADDED' | 'PROCESS_MESSAGE' | 'DOCUMENT_READY'

export interface AppNotification {
  id: number
  type: NotificationType
  subject: string
  message?: string | null
  taskId?: string | null
  processInstanceId?: string | null
  createdAt: string
  read: boolean
}

export interface NotificationPage {
  unreadCount: number
  items: AppNotification[]
}

export interface Colleague {
  userId: string
  username?: string | null
  displayName: string
  groups: string[]
}

export interface TaskComment {
  id: string
  taskId?: string | null
  taskName?: string | null
  authorId?: string | null
  authorName?: string | null
  text: string
  createdAt: string
}

export interface Attachment {
  id: string
  name: string
  contentType: string
  size: number
  taskId?: string | null
  taskName?: string | null
  uploadedByName?: string | null
  createdAt?: string | null
  generated: boolean
  deletable: boolean
}

export interface Preferences {
  language: 'ru' | 'kk' | 'en'
  emailEnabled: boolean
  mutedTypes: NotificationType[]
}

export interface MyProfile {
  userId: string
  username?: string | null
  displayName: string
  email?: string | null
  tenantId: string
  groups: string[]
  canWrite: boolean
  tenantAdmin: boolean
  stats: {
    openTasks: number
    overdueTasks: number
    availableTasks: number
    completedTasks: number
    runningProcesses: number
    finishedProcesses: number
  }
  preferences: Preferences
  emailAvailable: boolean
  notificationTypes: NotificationType[]
}

export interface OwnProcess {
  id: string
  processDefinitionKey: string
  processName: string
  businessKey?: string | null
  startedAt?: string | null
  endedAt?: string | null
}

export type PlanId = 'FREE' | 'PRO' | 'ENTERPRISE'

export interface PlanInfo {
  id: PlanId
  title: string
  monthlyPriceKzt: number
  /** null means unlimited. */
  maxProcesses: number | null
  maxUsers: number | null
  maxAiGenerations: number | null
}

export interface Billing {
  plan: PlanId
  plans: PlanInfo[]
  usage: { processes: number; users: number; aiGenerations: number }
  periodStart: string
  periodEnd: string
  canChangePlan: boolean
  hasSeat: boolean
  enforced: boolean
  demoPayment: boolean
}

/** Same limit and types as the backend; checked here only to answer faster. */
export const MAX_ATTACHMENT_BYTES = 5 * 1024 * 1024
export const ATTACHMENT_ACCEPT = '.pdf,.png,.jpg,.jpeg,.gif,.txt,.csv,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.odt,.ods'

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL ?? ''

/** For bodies and responses that are not JSON; errors read like those of `request`. */
async function send(token: string, path: string, init?: RequestInit): Promise<Response> {
  let response: Response
  try {
    response = await fetch(`${apiBaseUrl}${path}`, {
      ...init,
      headers: { Authorization: token.startsWith('Basic ') ? token : `Bearer ${token}` },
    })
  } catch {
    throw new Error(t('Нет связи с сервером. Проверьте интернет и что backend запущен, затем нажмите «Обновить».'))
  }
  if (!response.ok) {
    let message = response.status === 413 ? t('Файл слишком большой: максимум 5 МБ.') : t('Ошибка API ({status})', { status: response.status })
    try {
      const problem = (await response.json()) as { detail?: string }
      message = problem.detail || message
    } catch {
      // The error has no JSON body.
    }
    throw new Error(message)
  }
  return response
}

const id = encodeURIComponent
const json = (method: string, body: unknown): RequestInit => ({ method, body: JSON.stringify(body) })

export const platformApi = {
  notifications: (token: string) => request<NotificationPage>(token, '/api/v1/notifications?limit=30'),
  markNotificationsRead: (token: string, ids?: number[]) =>
    request<void>(token, '/api/v1/notifications/read', json('POST', { ids: ids ?? [] })),

  colleagues: (token: string) => request<Colleague[]>(token, '/api/v1/users'),
  delegateTask: (token: string, taskId: string, userId: string, comment: string) =>
    request<void>(token, `/api/v1/tasks/${id(taskId)}/delegate`, json('POST', { userId, comment })),
  returnTask: (token: string, taskId: string, comment: string) =>
    request<void>(token, `/api/v1/tasks/${id(taskId)}/return`, json('POST', { comment })),

  taskComments: (token: string, taskId: string) =>
    request<TaskComment[]>(token, `/api/v1/tasks/${id(taskId)}/comments`),
  addComment: (token: string, taskId: string, text: string) =>
    request<TaskComment>(token, `/api/v1/tasks/${id(taskId)}/comments`, json('POST', { text })),
  instanceComments: (token: string, instanceId: string) =>
    request<TaskComment[]>(token, `/api/v1/process-instances/${id(instanceId)}/comments`),

  taskAttachments: (token: string, taskId: string) =>
    request<Attachment[]>(token, `/api/v1/tasks/${id(taskId)}/attachments`),
  instanceAttachments: (token: string, instanceId: string) =>
    request<Attachment[]>(token, `/api/v1/process-instances/${id(instanceId)}/attachments`),
  uploadAttachment: async (token: string, taskId: string, file: File) => {
    if (file.size > MAX_ATTACHMENT_BYTES) throw new Error(t('Файл слишком большой: максимум 5 МБ.'))
    const body = new FormData()
    body.append('file', file)
    // The browser sets the multipart Content-Type with its boundary itself.
    await send(token, `/api/v1/tasks/${id(taskId)}/attachments`, { method: 'POST', body })
  },
  downloadAttachment: async (token: string, attachment: Attachment) => {
    const response = await send(token, `/api/v1/attachments/${id(attachment.id)}/content`)
    const url = URL.createObjectURL(await response.blob())
    const link = document.createElement('a')
    link.href = url
    link.download = attachment.name
    link.click()
    URL.revokeObjectURL(url)
  },
  deleteAttachment: (token: string, attachmentId: string) =>
    request<void>(token, `/api/v1/attachments/${id(attachmentId)}`, { method: 'DELETE' }),

  me: (token: string) => request<MyProfile>(token, '/api/v1/me'),
  myProcesses: (token: string) => request<OwnProcess[]>(token, '/api/v1/me/processes?limit=20'),
  savePreferences: (token: string, preferences: Partial<Preferences>) =>
    request<Preferences>(token, '/api/v1/me/preferences', json('PUT', preferences)),

  billing: (token: string) => request<Billing>(token, '/api/v1/billing'),
  changePlan: (token: string, plan: PlanId) => request<Billing>(token, '/api/v1/billing/plan', json('PUT', { plan })),
}

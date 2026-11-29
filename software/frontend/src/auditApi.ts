import { request } from './api'

export interface AuditEntry {
  id: number
  occurredAt: string
  actor: string
  actorName?: string | null
  action: string
  targetType: string
  targetId: string
  details?: string | null
}

export interface AuditPage {
  page: number
  size: number
  hasNext: boolean
  items: AuditEntry[]
}

export function listAudit(token: string, page = 0, size = 20, action = ''): Promise<AuditPage> {
  const query = new URLSearchParams({ page: String(page), size: String(size) })
  if (action) query.set('action', action)
  return request<AuditPage>(token, `/api/v1/audit?${query}`)
}

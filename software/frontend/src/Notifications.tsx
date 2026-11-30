import { useCallback, useEffect, useRef, useState } from 'react'
import { AlarmClock, Bell, FileText, Inbox, MessageSquare, Send, Settings2, TrendingUp, UserRoundCheck, Undo2 } from 'lucide-react'
import { platformApi, type AppNotification, type NotificationPage, type NotificationType } from './platformApi'
import { notificationLabels } from './notificationLabels'
import { locale, t } from './i18n'
import './notifications.css'

const POLL_MS = 30_000

const icons: Record<NotificationType, typeof Inbox> = {
  TASK_ASSIGNED: Inbox,
  TASK_AVAILABLE: Inbox,
  TASK_OVERDUE: AlarmClock,
  TASK_ESCALATED: TrendingUp,
  TASK_DELEGATED: UserRoundCheck,
  TASK_RETURNED: Undo2,
  COMMENT_ADDED: MessageSquare,
  PROCESS_MESSAGE: Send,
  DOCUMENT_READY: FileText,
}

function when(value: string) {
  const date = new Date(value)
  const today = date.toDateString() === new Date().toDateString()
  return date.toLocaleString(locale(), today
    ? { hour: '2-digit', minute: '2-digit' }
    : { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })
}

/**
 * In-app notifications kept by the backend (new, overdue, escalated and delegated tasks, comments, documents).
 * The list is polled. Mount with key={token} so that another session starts with an empty list.
 */
export default function Notifications({ token, onOpenTasks, onOpenInstance, onOpenSettings }: {
  token: string
  onOpenTasks: () => void
  onOpenInstance: (instanceId: string) => void
  onOpenSettings: () => void
}) {
  const [page, setPage] = useState<NotificationPage>({ unreadCount: 0, items: [] })
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)

  const load = useCallback(() => {
    if (!token) return
    // A failed poll is retried by the next one; API errors are shown by the screens themselves.
    void platformApi.notifications(token).then(setPage).catch(() => undefined)
  }, [token])

  useEffect(() => {
    load()
    const timer = window.setInterval(load, POLL_MS)
    window.addEventListener('focus', load)
    return () => {
      window.clearInterval(timer)
      window.removeEventListener('focus', load)
    }
  }, [load])

  useEffect(() => {
    if (!open) return
    const close = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false)
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', escape)
    }
  }, [open])

  const markRead = (ids?: number[]) => {
    void platformApi.markNotificationsRead(token, ids).then(load).catch(() => undefined)
  }

  const choose = (item: AppNotification) => {
    setOpen(false)
    if (!item.read) markRead([item.id])
    if (item.taskId && item.type !== 'COMMENT_ADDED') onOpenTasks()
    else if (item.processInstanceId) onOpenInstance(item.processInstanceId)
  }

  if (!token) return null

  return (
    <div className="notifications" ref={rootRef}>
      <button type="button" className="icon-button notifications-button" aria-label={t('Уведомления: {count}', { count: page.unreadCount })} aria-expanded={open} onClick={() => { if (!open) load(); setOpen(!open) }}>
        <Bell size={18} />
        {page.unreadCount > 0 && <span className="notifications-count">{page.unreadCount > 9 ? '9+' : page.unreadCount}</span>}
      </button>
      {open && (
        <div className="notifications-panel" role="dialog" aria-label={t('Уведомления')}>
          <header>
            <strong>{t('Уведомления')}</strong>
            <span className="notifications-actions">
              {page.unreadCount > 0 && <button type="button" className="text-button" onClick={() => markRead()}>{t('Прочитать все')}</button>}
              <button type="button" className="icon-button" aria-label={t('Настройки уведомлений')} title={t('Настройки уведомлений')} onClick={() => { setOpen(false); onOpenSettings() }}><Settings2 size={15} /></button>
            </span>
          </header>
          {page.items.length === 0 ? <p className="notifications-empty">{t('Уведомлений пока нет.')}</p> : (
            <ul>
              {page.items.map((item) => {
                const Icon = icons[item.type] ?? Inbox
                return (
                  <li key={item.id} className={item.read ? '' : 'unread'}>
                    <button type="button" onClick={() => choose(item)}>
                      <Icon size={16} className={item.type === 'TASK_OVERDUE' || item.type === 'TASK_ESCALATED' ? 'notifications-overdue' : ''} />
                      <span>
                        <strong>{t(notificationLabels[item.type] ?? item.type)}</strong>
                        <small>{item.subject} · {when(item.createdAt)}</small>
                        {item.message && <small className="notifications-message">{item.message}</small>}
                      </span>
                    </button>
                  </li>
                )
              })}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}

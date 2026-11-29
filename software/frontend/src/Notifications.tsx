import { useEffect, useRef, useState } from 'react'
import { AlarmClock, Bell, Inbox } from 'lucide-react'
import { api, type ProcessTask } from './api'
import { locale, t } from './i18n'
import './notifications.css'

const POLL_MS = 30_000
const MAX_PAGES = 5

interface Item {
  key: string
  kind: 'new' | 'overdue'
  taskName: string
  at: Date
  read: boolean
}

async function loadTasks(token: string): Promise<ProcessTask[]> {
  const tasks: ProcessTask[] = []
  for (let page = 0; page < MAX_PAGES; page += 1) {
    const result = await api.listTasks(token, page, 100)
    tasks.push(...result.items)
    if (!result.hasNext) break
  }
  return tasks
}

/**
 * In-app notifications about new and overdue tasks. The backend is polled; nothing is sent by e-mail.
 * Mount with key={token} so that another session starts with an empty list.
 */
export default function Notifications({ token, onOpenTasks }: { token: string; onOpenTasks: () => void }) {
  const [items, setItems] = useState<Item[]>([])
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!token) return
    let disposed = false
    const progress = { first: true }
    const seen = new Set<string>()
    const overdueSeen = new Set<string>()

    const poll = async () => {
      let tasks: ProcessTask[]
      try {
        tasks = await loadTasks(token)
      } catch {
        return // the next poll retries; API errors are shown by the screens themselves
      }
      if (disposed) return
      const fresh: Item[] = []
      for (const task of tasks) {
        // Tasks that already existed at sign-in are not "new".
        if (!seen.has(task.id) && !progress.first) {
          fresh.push({ key: `new-${task.id}`, kind: 'new', taskName: task.name, at: new Date(), read: false })
        }
        seen.add(task.id)
        if (task.overdue && !overdueSeen.has(task.id)) {
          overdueSeen.add(task.id)
          fresh.push({ key: `overdue-${task.id}`, kind: 'overdue', taskName: task.name, at: new Date(), read: false })
        }
      }
      progress.first = false
      if (fresh.length) setItems((current) => [...fresh, ...current].slice(0, 50))
    }

    void poll()
    const timer = window.setInterval(() => void poll(), POLL_MS)
    const onFocus = () => void poll()
    window.addEventListener('focus', onFocus)
    return () => {
      disposed = true
      window.clearInterval(timer)
      window.removeEventListener('focus', onFocus)
    }
  }, [token])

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

  const unread = items.filter((item) => !item.read).length

  const toggle = () => {
    // Opening shows what is unread; closing marks everything as read.
    if (open) setItems((current) => current.map((item) => ({ ...item, read: true })))
    setOpen(!open)
  }

  if (!token) return null

  return (
    <div className="notifications" ref={rootRef}>
      <button type="button" className="icon-button notifications-button" aria-label={t('Уведомления: {count}', { count: unread })} aria-expanded={open} onClick={toggle}>
        <Bell size={18} />
        {unread > 0 && <span className="notifications-count">{unread > 9 ? '9+' : unread}</span>}
      </button>
      {open && (
        <div className="notifications-panel" role="dialog" aria-label={t('Уведомления')}>
          <header>
            <strong>{t('Уведомления')}</strong>
            {items.length > 0 && <button type="button" className="text-button" onClick={() => setItems([])}>{t('Очистить')}</button>}
          </header>
          {items.length === 0 ? <p className="notifications-empty">{t('Новых и просроченных задач нет.')}</p> : (
            <ul>
              {items.map((item) => (
                <li key={item.key} className={item.read ? '' : 'unread'}>
                  <button type="button" onClick={() => { setOpen(false); setItems((current) => current.map((entry) => ({ ...entry, read: true }))); onOpenTasks() }}>
                    {item.kind === 'overdue' ? <AlarmClock size={16} className="notifications-overdue" /> : <Inbox size={16} />}
                    <span>
                      <strong>{item.kind === 'overdue' ? t('Задача просрочена') : t('Новая задача')}</strong>
                      <small>{item.taskName} · {item.at.toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' })}</small>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}

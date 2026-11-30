import { useEffect, useState } from 'react'
import { ChevronLeft, ChevronRight, CircleHelp, History, LockKeyhole, RefreshCw } from 'lucide-react'
import { listAudit, type AuditPage } from './auditApi'
import { locale, t } from './i18n'
import './audit.css'

const PAGE_SIZE = 20

const actionLabels: Record<string, string> = {
  PROCESS_PUBLISHED: 'Опубликовал процесс',
  PROCESS_UPDATED: 'Изменил процесс (новая версия)',
  INSTANCE_STARTED: 'Запустил процесс',
  TASK_CLAIMED: 'Взял задачу',
  TASK_UNCLAIMED: 'Вернул задачу',
  TASK_COMPLETED: 'Выполнил задачу',
  AI_DRAFT_GENERATED: 'Создал AI-черновик',
  AI_DRAFT_REFINED: 'Доработал схему с AI',
  TASK_DELEGATED: 'Делегировал задачу',
  TASK_RETURNED: 'Вернул делегированную задачу',
  TASK_ESCALATED: 'Эскалация задачи',
  PLAN_CHANGED: 'Сменил тариф',
}

const targetLabels: Record<string, string> = {
  PROCESS_DEFINITION: 'Процесс',
  PROCESS_INSTANCE: 'Экземпляр',
  TASK: 'Задача',
  AI_DRAFT: 'AI-черновик',
  TENANT: 'Организация',
}

const detailLabels: Record<string, string> = {
  version: 'Версия',
  processKey: 'Процесс',
  taskKey: 'Шаг',
  processInstanceId: 'Экземпляр',
  plan: 'Тариф',
}

function describe(details: string) {
  return details.split('; ').map((part) => {
    const [key, ...rest] = part.split('=')
    const label = detailLabels[key]
    return label && rest.length > 0 ? `${t(label)}: ${rest.join('=')}` : part
  })
}

interface LoadError {
  forbidden: boolean
  message: string
}

function toLoadError(reason: unknown): LoadError {
  const message = reason instanceof Error ? reason.message : ''
  // The shared API client reports a 403 without a response body with this text (possibly translated).
  const forbidden = message.startsWith('Недостаточно прав')
    || message === t('Недостаточно прав: для этого действия нужна роль process:write.')
  return { forbidden, message }
}

/** Translated at render time, so that the text follows the selected language. */
function errorMessage({ forbidden, message }: LoadError) {
  if (forbidden) {
    return t('Журнал действий доступен только пользователям с ролью process:write. Обратитесь к администратору.')
  }
  return message || t('Не удалось загрузить журнал действий.')
}

export default function AuditScreen({ token, onConnect }: { token: string; onConnect: () => void }) {
  const [action, setAction] = useState('')
  const [page, setPage] = useState(0)
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<{ key: string; data?: AuditPage; error?: LoadError } | null>(null)
  const requestKey = JSON.stringify([token, action, page, revision])

  useEffect(() => {
    if (!token) return
    let active = true
    void listAudit(token, page, PAGE_SIZE, action)
      .then((data) => { if (active) setResult({ key: requestKey, data }) })
      .catch((reason: unknown) => { if (active) setResult({ key: requestKey, error: toLoadError(reason) }) })
    return () => { active = false }
  }, [token, action, page, requestKey])

  if (!token) {
    return (
      <section className="panel audit-state">
        <LockKeyhole size={20} />
        <span>{t('Подключите backend API, чтобы увидеть журнал действий.')}</span>
        <button className="button button-secondary button-small" onClick={onConnect}>{t('Подключить')}</button>
      </section>
    )
  }

  // Results of an earlier request (another filter, page or user) are never shown.
  const current = result?.key === requestKey ? result : null
  const items = current?.data?.items ?? []
  const dateFormat = new Intl.DateTimeFormat(locale(), { dateStyle: 'medium', timeStyle: 'medium' })

  return (
    <section className="panel audit-panel">
      <div className="audit-toolbar">
        <label className="audit-filter">
          <span>{t('Действие')}</span>
          <select value={action} onChange={(event) => { setAction(event.target.value); setPage(0) }}>
            <option value="">{t('Все действия')}</option>
            {Object.entries(actionLabels).map(([value, label]) => <option key={value} value={value}>{t(label)}</option>)}
          </select>
        </label>
        <button className="button button-secondary button-small" onClick={() => setRevision((value) => value + 1)} disabled={!current}>
          <RefreshCw size={14} className={current ? '' : 'spin'} />{t('Обновить журнал')}
        </button>
      </div>

      {!current ? (
        <div className="audit-state" role="status"><RefreshCw size={20} className="spin" /><span>{t('Загрузка журнала…')}</span></div>
      ) : current.error ? (
        <div className="audit-state" role="alert"><CircleHelp size={20} /><span>{errorMessage(current.error)}</span></div>
      ) : items.length === 0 ? (
        <div className="audit-state"><History size={20} /><span>{action || page > 0 ? t('По этим условиям записей нет.') : t('Записей пока нет.')}</span></div>
      ) : (
        <div className="audit-scroll">
          <table className="audit-table">
            <thead><tr><th>{t('Время')}</th><th>{t('Пользователь')}</th><th>{t('Действие')}</th><th>{t('Объект')}</th><th>{t('Подробности')}</th></tr></thead>
            <tbody>
              {items.map((entry) => (
                <tr key={entry.id}>
                  <td><time dateTime={entry.occurredAt}>{dateFormat.format(new Date(entry.occurredAt))}</time></td>
                  <td><strong title={entry.actor}>{entry.actorName || entry.actor}</strong></td>
                  <td><span className="audit-action">{t(actionLabels[entry.action] ?? entry.action)}</span></td>
                  <td><span>{t(targetLabels[entry.targetType] ?? entry.targetType)}</span><code>{entry.targetId}</code></td>
                  <td>{entry.details ? describe(entry.details).map((line) => <small key={line}>{line}</small>) : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <div className="audit-pagination">
        <span>{t('Страница {page}', { page: page + 1 })}</span>
        <div>
          <button className="button button-secondary button-small" onClick={() => setPage(page - 1)} disabled={page === 0 || !current}><ChevronLeft size={14} />{t('Назад')}</button>
          <button className="button button-secondary button-small" onClick={() => setPage(page + 1)} disabled={!current?.data?.hasNext}>{t('Вперёд')}<ChevronRight size={14} /></button>
        </div>
      </div>
    </section>
  )
}

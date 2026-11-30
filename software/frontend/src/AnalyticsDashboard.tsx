import { useEffect, useRef, useState, type KeyboardEvent, type PointerEvent, type ReactNode } from 'react'
import { Activity, AlarmClock, CheckCircle2, CircleHelp, Clock3, Download, LockKeyhole, Play, RefreshCw, ShieldCheck, Workflow } from 'lucide-react'
import { analyticsApi, type AnalyticsReport, type DailyAnalytics, type StepAnalytics } from './analyticsApi'
import { locale, t } from './i18n'
import './analytics.css'

interface LoadResult {
  key: string
  token: string
  report: AnalyticsReport | null
  /** null — без ошибки; пустая строка — ошибка без сообщения. */
  error: string | null
}

const periods = [
  { days: 7, label: '7 дней' },
  { days: 30, label: '30 дней' },
  { days: 90, label: '90 дней' },
  { days: 365, label: 'Год' },
]

function formatNumber(value: number) {
  return new Intl.NumberFormat(locale(), { maximumFractionDigits: 1 }).format(value)
}

function formatDuration(seconds: number) {
  if (!seconds) return t('{value} с', { value: 0 })
  if (seconds < 60) return t('{value} с', { value: formatNumber(seconds) })
  const minutes = seconds / 60
  if (minutes < 60) return t('{value} мин', { value: formatNumber(minutes) })
  const hours = minutes / 60
  if (hours < 48) return t('{value} ч', { value: formatNumber(hours) })
  return t('{value} дн.', { value: formatNumber(hours / 24) })
}

/** Дата приходит как yyyy-MM-dd (UTC); разбираем строкой, чтобы часовой пояс не сдвигал день. */
function shortDate(value: string) {
  const [, month, day] = value.split('-')
  return `${day}.${month}`
}

function fullDate(value: string) {
  const [year, month, day] = value.split('-')
  return `${day}.${month}.${year}`
}

const stepId = (step: StepAnalytics) => `${step.processDefinitionKey}/${step.taskDefinitionKey}`

export default function AnalyticsDashboard({ token, onConnect }: { token: string; onConnect: () => void }) {
  const [days, setDays] = useState(30)
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)
  const [exportError, setExportError] = useState<string | null>(null)
  const [exporting, setExporting] = useState(false)
  const requestKey = `${days}:${revision}`

  useEffect(() => {
    if (!token) return
    let active = true
    analyticsApi.getReport(token, days)
      .then((report) => { if (active) setResult({ key: requestKey, token, report, error: null }) })
      .catch((reason: unknown) => {
        const error = reason instanceof Error ? reason.message : ''
        if (active) setResult({ key: requestKey, token, report: null, error })
      })
    return () => { active = false }
  }, [token, days, requestKey])

  if (!token) {
    return <div className="connect-hint"><LockKeyhole size={18} /><div><strong>{t('Подключите backend API')}</strong><span>{t('Нужен действующий access token, выданный Keycloak.')}</span></div><button className="button button-secondary button-small" onClick={onConnect}>{t('Подключить')}</button></div>
  }

  // Данные, загруженные под другим токеном, не показываем.
  const current = result?.token === token ? result : null
  const loading = current?.key !== requestKey
  const report = current?.report ?? null

  const exportCsv = async () => {
    setExporting(true)
    setExportError(null)
    try {
      await analyticsApi.downloadCsv(token, days)
    } catch (reason) {
      setExportError(reason instanceof Error ? reason.message : '')
    } finally {
      setExporting(false)
    }
  }

  return (
    <div className="an-layout">
      <section className="panel an-toolbar">
        <div className="an-toolbar-title"><strong>{t('Период анализа')}</strong><span>{t('Процессы и пользовательские задачи вашего tenant')}</span></div>
        <div className="an-toolbar-actions">
          <div className="an-periods" role="group" aria-label={t('Период анализа')}>
            {periods.map((period) => <button key={period.days} type="button" aria-pressed={days === period.days} onClick={() => { setDays(period.days); setExportError(null) }}>{t(period.label)}</button>)}
          </div>
          <button className="button button-secondary button-small" type="button" onClick={() => setRevision((value) => value + 1)} disabled={loading}><RefreshCw size={14} className={loading ? 'spin' : ''} />{t('Обновить')}</button>
          <button className="button button-secondary button-small" type="button" onClick={() => void exportCsv()} disabled={exporting}><Download size={14} />{exporting ? t('Экспорт…') : t('Скачать CSV')}</button>
        </div>
      </section>

      {exportError !== null && <div className="an-error" role="alert"><CircleHelp size={16} />{exportError || t('Не удалось экспортировать отчёт.')}</div>}
      {!loading && current && current.error !== null && <div className="an-error" role="alert"><CircleHelp size={16} />{current.error || t('Не удалось загрузить аналитику.')}</div>}
      {loading && !report && <section className="panel an-state" role="status"><RefreshCw className="spin" size={20} /><span>{t('Загрузка исторических данных…')}</span></section>}
      {report && <div className={`an-content ${loading ? 'an-content-stale' : ''}`} aria-busy={loading}><Report report={report} /></div>}
    </div>
  )
}

function Report({ report }: { report: AnalyticsReport }) {
  const { instances, overdue, tasks, daily } = report
  const periodDays = Math.round((new Date(report.to).getTime() - new Date(report.from).getTime()) / 86_400_000)
  const completedSteps = tasks.filter((task) => task.completedCount > 0)
  const totalCompleted = completedSteps.reduce((sum, task) => sum + task.completedCount, 0)
  const averageStep = totalCompleted === 0
    ? 0
    : completedSteps.reduce((sum, task) => sum + task.averageDurationSeconds * task.completedCount, 0) / totalCompleted
  const bottlenecks = [...completedSteps].sort((a, b) => b.averageDurationSeconds - a.averageDurationSeconds)
  const longest = bottlenecks[0]
  const overdueSteps = tasks.filter((task) => task.overdueCount > 0).sort((a, b) => b.overdueCount - a.overdueCount)
  const hasSla = overdue.tasksWithDueDateCount > 0
  const sharePercent = overdue.overdueShare * 100

  return (
    <>
      {report.truncated && <div className="an-notice" role="status"><CircleHelp size={16} />{t('Данных за период слишком много: длительности, шаги и динамика посчитаны только по самым новым записям. Выберите меньший период.')}</div>}
      <h2 className="an-section-title">{t('Экземпляры процессов')}</h2>
      <div className="an-tiles">
        <Tile label={t('Запущено')} value={String(instances.startedCount)} hint={t('За последние {days} дн.', { days: periodDays })} icon={<Play size={16} />} />
        <Tile label={t('Завершено')} value={String(instances.completedCount)} hint={t('За последние {days} дн.', { days: periodDays })} icon={<CheckCircle2 size={16} />} />
        <Tile label={t('Активно')} value={String(instances.activeCount)} hint={t('На текущий момент')} icon={<Activity size={16} />} />
        <Tile label={t('Средняя длительность процесса')} value={instances.completedCount ? formatDuration(instances.averageDurationSeconds) : '—'} hint={t('По завершённым за период')} icon={<Clock3 size={16} />} />
      </div>

      <h2 className="an-section-title">{t('Задачи')}</h2>
      <div className="an-tiles">
        <Tile label={t('Завершено задач')} value={String(overdue.completedTaskCount)} hint={t('Открыто сейчас: {count}', { count: overdue.openTaskCount })} icon={<CheckCircle2 size={16} />} />
        <Tile label={t('Среднее время шага')} value={totalCompleted ? formatDuration(averageStep) : '—'} hint={t('Взвешенное по завершениям')} icon={<Clock3 size={16} />} />
        <Tile label={t('Самый долгий шаг')} value={longest ? formatDuration(longest.averageDurationSeconds) : '—'} hint={longest?.taskName ?? t('Нет исторических данных')} icon={<Activity size={16} />} />
        <Tile label={t('Шагов в отчёте')} value={String(tasks.length)} hint={t('Уникальные userTask')} icon={<Workflow size={16} />} />
      </div>

      <section className="panel an-panel">
        <div className="an-panel-head"><div><h3>{t('Доля просроченных задач')}</h3><p>{t('Завершённые позже срока и открытые с прошедшим сроком — среди задач со сроком (SLA)')}</p></div><AlarmClock size={18} /></div>
        <div className="an-sla">
          <strong className="an-sla-value">{hasSla ? t('{value} %', { value: formatNumber(sharePercent) }) : '—'}</strong>
          <div className="an-sla-body">
            <svg className="an-meter" width="100%" height="12" role="img" aria-label={hasSla ? t('Задач со сроком: {total}, из них просрочено: {count}', { total: overdue.tasksWithDueDateCount, count: overdue.overdueCount }) : t('Нет задач со сроком')}>
              <rect className="an-meter-track" width="100%" height="12" rx="6" />
              {sharePercent > 0 && <rect className="an-meter-fill" width={`${Math.max(1, Math.min(100, sharePercent))}%`} height="12" rx="6" />}
            </svg>
            <span>{hasSla ? t('Задач со сроком: {total}, из них просрочено: {count}', { total: overdue.tasksWithDueDateCount, count: overdue.overdueCount }) : t('Нет задач с заданным сроком: долю рассчитать не из чего.')}</span>
            <div className="an-sla-split"><span>{t('Завершены с опозданием:')} <b>{overdue.completedLateCount}</b></span><span>{t('Открыты и просрочены:')} <b>{overdue.openOverdueCount}</b></span></div>
          </div>
        </div>
      </section>

      <div className="an-grid">
        <DailyChart title={t('Экземпляры по дням')} description={t('Запуски и завершения процессов, дни по UTC')} daily={daily} series={[
          { label: t('Запущено'), tone: 'primary', value: (day) => day.startedInstances },
          { label: t('Завершено'), tone: 'secondary', value: (day) => day.completedInstances },
        ]} />
        <DailyChart title={t('Задачи по дням')} description={t('Все завершённые и из них с опозданием, дни по UTC')} daily={daily} series={[
          { label: t('Завершено задач'), tone: 'primary', value: (day) => day.completedTasks },
          { label: t('С опозданием'), tone: 'late', value: (day) => day.lateTasks },
        ]} />
      </div>

      <div className="an-grid">
        <section className="panel an-panel">
          <div className="an-panel-head"><div><h3>{t('Узкие места')}</h3><p>{t('Средняя длительность шага; вертикальная метка — медиана')}</p></div><span className="soft-count">{bottlenecks.length}</span></div>
          {bottlenecks.length === 0 ? <p className="an-empty">{t('За выбранный период завершённых задач нет.')}</p> : <Ranking items={bottlenecks.map((task) => ({
            id: stepId(task),
            name: task.taskName,
            value: task.averageDurationSeconds,
            marker: task.medianDurationSeconds,
            valueText: formatDuration(task.averageDurationSeconds),
            detail: t('{process} · завершено: {count} · медиана {median} · макс. {max}', {
              process: task.processDefinitionKey,
              count: task.completedCount,
              median: formatDuration(task.medianDurationSeconds),
              max: formatDuration(task.maxDurationSeconds),
            }),
          }))} />}
        </section>
        <section className="panel an-panel">
          <div className="an-panel-head"><div><h3>{t('Просрочки по шагам')}</h3><p>{t('Количество просроченных задач на каждом шаге')}</p></div><span className="soft-count">{overdueSteps.length}</span></div>
          {overdueSteps.length === 0 ? <p className="an-empty">{t('Просроченных задач нет.')}</p> : <Ranking late items={overdueSteps.map((task) => ({
            id: stepId(task),
            name: task.taskName,
            value: task.overdueCount,
            valueText: t('просрочено: {count}', { count: task.overdueCount }),
            detail: t('{process} · завершено: {count}', { process: task.processDefinitionKey, count: task.completedCount }),
          }))} />}
        </section>
      </div>

      {tasks.length > 0 && <details className="panel an-panel an-details">
        <summary>{t('Таблица по шагам')}</summary>
        <div className="an-table-scroll"><table className="an-table">
          <thead><tr><th>{t('Процесс')}</th><th>{t('Шаг')}</th><th>{t('Завершено')}</th><th>{t('Среднее')}</th><th>{t('Медиана')}</th><th>{t('Максимум')}</th><th>{t('Просрочено')}</th></tr></thead>
          <tbody>{tasks.map((task) => <tr key={stepId(task)}><td>{task.processDefinitionKey}</td><td>{task.taskName}</td><td>{task.completedCount}</td><td>{task.completedCount ? formatDuration(task.averageDurationSeconds) : '—'}</td><td>{task.completedCount ? formatDuration(task.medianDurationSeconds) : '—'}</td><td>{task.completedCount ? formatDuration(task.maxDurationSeconds) : '—'}</td><td>{task.overdueCount}</td></tr>)}</tbody>
        </table></div>
      </details>}

      <div className="an-note"><ShieldCheck size={18} /><p><strong>{t('О расчёте SLA.')}</strong> {t('Срок берётся из dueDate задачи; задачи без срока в долю просрочек не входят. Открытые задачи и активные экземпляры показаны на текущий момент, остальные показатели — за выбранный период.')}</p></div>
    </>
  )
}

function Tile({ label, value, hint, icon }: { label: string; value: string; hint: string; icon: ReactNode }) {
  return <div className="panel an-tile"><div className="an-tile-head"><span>{label}</span><i aria-hidden="true">{icon}</i></div><strong>{value}</strong><small title={hint}>{hint}</small></div>
}

interface RankingItem {
  id: string
  name: string
  value: number
  marker?: number
  valueText: string
  detail: string
}

function Ranking({ items, late = false }: { items: RankingItem[]; late?: boolean }) {
  const max = Math.max(...items.map((item) => item.value), ...items.map((item) => item.marker ?? 0))
  const percent = (value: number) => (max > 0 ? (value / max) * 100 : 0)
  return <ol className="an-ranking">{items.map((item) => (
    <li key={item.id} title={`${item.name}: ${item.valueText}. ${item.detail}`}>
      <div className="an-ranking-head"><strong>{item.name}</strong><span>{late && <AlarmClock size={12} aria-hidden="true" />}{item.valueText}</span></div>
      <svg width="100%" height="14" aria-hidden="true">
        <rect className="an-bar-track" y="3" width="100%" height="8" rx="4" />
        <rect className={late ? 'an-bar an-bar-late' : 'an-bar'} y="3" width={`${Math.max(1, percent(item.value))}%`} height="8" rx="4" />
        {item.marker !== undefined && <rect className="an-bar-marker" x={`${Math.min(99.5, percent(item.marker))}%`} width="2" height="14" rx="1" />}
      </svg>
      <small>{item.detail}</small>
    </li>
  ))}</ol>
}

interface Series {
  label: string
  tone: 'primary' | 'secondary' | 'late'
  value: (day: DailyAnalytics) => number
}

const chartHeight = 200
const margin = { top: 10, right: 12, bottom: 24, left: 36 }

function DailyChart({ title, description, daily, series }: { title: string; description: string; daily: DailyAnalytics[]; series: Series[] }) {
  const frameRef = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(520)
  const [hovered, setHovered] = useState<number | null>(null)

  useEffect(() => {
    const frame = frameRef.current
    if (!frame) return
    const observer = new ResizeObserver(([entry]) => setWidth(Math.max(240, entry.contentRect.width)))
    observer.observe(frame)
    return () => observer.disconnect()
  }, [])

  const plotWidth = width - margin.left - margin.right
  const plotHeight = chartHeight - margin.top - margin.bottom
  const peak = Math.max(0, ...daily.flatMap((day) => series.map((item) => item.value(day))))
  // Значения — целые счётчики, поэтому шаг оси не меньше 1.
  const rawStep = Math.max(1, peak / 4)
  const magnitude = 10 ** Math.floor(Math.log10(rawStep))
  const step = magnitude * ([1, 2, 5, 10].find((factor) => factor * magnitude >= rawStep) ?? 10)
  const top = Math.max(step, Math.ceil(peak / step) * step)
  const ticks = Array.from({ length: Math.round(top / step) + 1 }, (_, index) => index * step)
  const x = (index: number) => margin.left + (daily.length > 1 ? (index / (daily.length - 1)) * plotWidth : plotWidth / 2)
  const y = (value: number) => margin.top + plotHeight - (value / top) * plotHeight
  const labelEvery = Math.max(1, Math.ceil(daily.length / Math.max(2, Math.floor(plotWidth / 60))))
  const active = hovered !== null && hovered < daily.length ? hovered : null

  const onPointerMove = (event: PointerEvent<SVGSVGElement>) => {
    const offset = event.clientX - event.currentTarget.getBoundingClientRect().left - margin.left
    const index = Math.round((offset / plotWidth) * (daily.length - 1))
    setHovered(Math.max(0, Math.min(daily.length - 1, index)))
  }
  const onKeyDown = (event: KeyboardEvent<SVGSVGElement>) => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
    event.preventDefault()
    const delta = event.key === 'ArrowLeft' ? -1 : 1
    setHovered(Math.max(0, Math.min(daily.length - 1, (active ?? daily.length - 1) + delta)))
  }

  return (
    <section className="panel an-panel">
      <div className="an-panel-head"><div><h3>{title}</h3><p>{description}</p></div></div>
      <ul className="an-legend">{series.map((item) => <li key={item.tone}><svg width="18" height="8" aria-hidden="true"><line className={`an-line an-line-${item.tone}`} x1="1" y1="4" x2="17" y2="4" /></svg>{item.label}<b>{daily.reduce((sum, day) => sum + item.value(day), 0)}</b></li>)}</ul>
      <div className="an-chart" ref={frameRef}>
        <svg width={width} height={chartHeight} tabIndex={0} role="img" aria-label={t('{title}. Значения по дням доступны в таблице под графиком; стрелки влево и вправо переключают день.', { title })}
          onPointerMove={onPointerMove} onPointerLeave={() => setHovered(null)} onKeyDown={onKeyDown} onBlur={() => setHovered(null)}>
          {ticks.map((tick) => <g key={tick}><line className="an-gridline" x1={margin.left} x2={width - margin.right} y1={y(tick)} y2={y(tick)} /><text className="an-axis" x={margin.left - 8} y={y(tick) + 4} textAnchor="end">{tick}</text></g>)}
          {/* Подписи отсчитываются от последнего дня, чтобы «сегодня» было видно всегда. */}
          {daily.map((day, index) => (daily.length - 1 - index) % labelEvery === 0 && <text className="an-axis" key={day.date} x={x(index)} y={chartHeight - 6} textAnchor={index === daily.length - 1 ? 'end' : 'middle'}>{shortDate(day.date)}</text>)}
          {active !== null && <line className="an-crosshair" x1={x(active)} x2={x(active)} y1={margin.top} y2={margin.top + plotHeight} />}
          {series.map((item) => <polyline className={`an-line an-line-${item.tone}`} key={item.tone} points={daily.map((day, index) => `${x(index)},${y(item.value(day))}`).join(' ')} />)}
          {active !== null && series.map((item) => <circle className={`an-point an-point-${item.tone}`} key={item.tone} cx={x(active)} cy={y(item.value(daily[active]))} r="4.5" />)}
        </svg>
        {active !== null && <div className={`an-tooltip ${x(active) > width / 2 ? 'an-tooltip-left' : ''}`} style={{ left: x(active) }} role="status">
          <strong>{fullDate(daily[active].date)}</strong>
          {series.map((item) => <span key={item.tone}><i className={`an-key-${item.tone}`} />{item.label}<b>{item.value(daily[active])}</b></span>)}
        </div>}
      </div>
      <details className="an-details">
        <summary>{t('Данные таблицей')}</summary>
        <div className="an-table-scroll an-table-limited"><table className="an-table">
          <thead><tr><th>{t('Дата')}</th>{series.map((item) => <th key={item.tone}>{item.label}</th>)}</tr></thead>
          <tbody>{daily.map((day) => <tr key={day.date}><td>{fullDate(day.date)}</td>{series.map((item) => <td key={item.tone}>{item.value(day)}</td>)}</tr>)}</tbody>
        </table></div>
      </details>
    </section>
  )
}

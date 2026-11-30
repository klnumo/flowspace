import { useEffect, useState } from 'react'
import { ArrowRight, Bell, CreditCard, LockKeyhole, UserRound } from 'lucide-react'
import { platformApi, type MyProfile, type NotificationType, type OwnProcess, type Preferences } from './platformApi'
import { notificationLabels } from './notificationLabels'
import { initialsOf, type UserProfile } from './userProfile'
import { languages, locale, setLang, t, useLang } from './i18n'
import './account.css'

function formatTime(value?: string | null) {
  return value ? new Date(value).toLocaleString(locale(), { dateStyle: 'medium', timeStyle: 'short' }) : '—'
}

/** The signed-in user: identity, roles and groups, own tasks and processes, notification settings. */
export default function ProfilePage({ token, session, onConnect, onOpenTasks, onOpenInstance, onOpenPlans }: {
  token: string
  /** What the credential itself tells about the user (token claims). */
  session: UserProfile | null
  onConnect: () => void
  onOpenTasks: () => void
  onOpenInstance: (instanceId: string) => void
  onOpenPlans: () => void
}) {
  const lang = useLang()
  const [profile, setProfile] = useState<MyProfile | null>(null)
  const [processes, setProcesses] = useState<OwnProcess[]>([])
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!token) return
    let active = true
    Promise.all([platformApi.me(token), platformApi.myProcesses(token)])
      .then(([me, own]) => {
        if (!active) return
        setProfile(me)
        setProcesses(own)
        setError('')
      })
      .catch((reason: unknown) => {
        if (active) setError(reason instanceof Error ? reason.message : t('Не удалось загрузить профиль.'))
      })
    return () => { active = false }
  }, [token])

  if (!token) {
    return <div className="connect-hint"><LockKeyhole size={18} /><div><strong>{t('Войдите, чтобы увидеть профиль')}</strong><span>{t('Нужен действующий access token, выданный Keycloak.')}</span></div><button className="button button-secondary button-small" onClick={onConnect}>{t('Подключить')}</button></div>
  }
  if (!profile) {
    return <section className="panel account-panel">{error ? <div className="connect-error" role="alert">{error}</div> : <p role="status">{t('Загрузка…')}</p>}</section>
  }

  const save = async (change: Partial<Preferences>) => {
    setSaving(true)
    setError('')
    try {
      const preferences = await platformApi.savePreferences(token, change)
      setProfile((current) => current && { ...current, preferences })
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось сохранить настройки.'))
    } finally {
      setSaving(false)
    }
  }

  const toggleType = (type: NotificationType, enabled: boolean) => {
    const muted = profile.preferences.mutedTypes.filter((item) => item !== type)
    void save({ mutedTypes: enabled ? muted : [...muted, type] })
  }

  const roles = [
    ...(profile.canWrite ? [t('Редактор процессов')] : [t('Наблюдатель')]),
    ...(profile.tenantAdmin ? [t('Администратор организации')] : []),
  ]
  const details = [
    { label: t('Логин'), value: profile.username },
    { label: t('Эл. почта'), value: profile.email },
    { label: t('Роль'), value: roles.join(', ') },
    { label: t('Группы'), value: profile.groups.join(', ') || '—' },
    { label: t('Роли в токене'), value: session?.roles.join(', ') },
    { label: t('Организация (tenant)'), value: profile.tenantId },
  ].filter((item) => item.value)

  const stats = [
    { label: t('Мои открытые задачи'), value: profile.stats.openTasks },
    { label: t('Просрочено'), value: profile.stats.overdueTasks },
    { label: t('Можно взять'), value: profile.stats.availableTasks },
    { label: t('Выполнено задач'), value: profile.stats.completedTasks },
    { label: t('Мои процессы в работе'), value: profile.stats.runningProcesses },
    { label: t('Мои завершённые процессы'), value: profile.stats.finishedProcesses },
  ]

  return (
    <div className="account">
      {error && <div className="connect-error" role="alert">{error}</div>}

      <section className="panel account-panel account-identity">
        <span className="account-avatar" aria-hidden="true">{initialsOf(profile.displayName, profile.email ?? '') || <UserRound size={22} />}</span>
        <div>
          <h2>{profile.displayName}</h2>
          <dl>{details.map((item) => <div key={item.label}><dt>{item.label}</dt><dd>{item.value}</dd></div>)}</dl>
        </div>
        <button className="button button-secondary button-small" onClick={onOpenPlans}><CreditCard size={14} />{t('Тариф организации')}</button>
      </section>

      <div className="stats-grid">
        {stats.map((item) => <div className="stat-card" key={item.label}><div className="stat-top"><span>{item.label}</span></div><div className="stat-value">{item.value}</div></div>)}
      </div>

      <div className="account-columns">
        <section className="panel account-panel">
          <h2><Bell size={17} />{t('Настройки уведомлений')}</h2>
          <label className="field"><span>{t('Язык интерфейса и писем')}</span>
            <select value={lang} onChange={(event) => {
              const next = event.target.value as Preferences['language']
              setLang(next)
              void save({ language: next })
            }}>
              {languages.map((language) => <option key={language.id} value={language.id}>{language.name}</option>)}
            </select>
          </label>
          <label className="account-check">
            <input type="checkbox" checked={profile.preferences.emailEnabled} disabled={saving} onChange={(event) => void save({ emailEnabled: event.target.checked })} />
            <span>{t('Присылать копии на e-mail')}</span>
          </label>
          {!profile.emailAvailable && <p className="account-note">{t('Отправка писем на сервере не настроена (SMTP): уведомления приходят только в приложении.')}</p>}
          {profile.emailAvailable && !profile.email && <p className="account-note">{t('В учётной записи нет e-mail: письма приходить не будут.')}</p>}
          <fieldset disabled={saving}>
            <legend>{t('О чём уведомлять')}</legend>
            {profile.notificationTypes.map((type) => (
              <label className="account-check" key={type}>
                <input type="checkbox" checked={!profile.preferences.mutedTypes.includes(type)} onChange={(event) => toggleType(type, event.target.checked)} />
                <span>{t(notificationLabels[type] ?? type)}</span>
              </label>
            ))}
          </fieldset>
        </section>

        <section className="panel account-panel">
          <h2>{t('Мои процессы')}</h2>
          {processes.length === 0 ? <p className="account-note">{t('Вы ещё не запускали процессы.')}</p> : (
            <ul className="account-list">
              {processes.map((process) => (
                <li key={process.id}>
                  <span>
                    <strong>{process.processName}</strong>
                    <small>{[process.businessKey, formatTime(process.startedAt)].filter(Boolean).join(' · ')}</small>
                  </span>
                  <span className={`status-pill ${process.endedAt ? 'status-complete' : 'status-active'}`}><i />{process.endedAt ? t('Завершён') : t('В работе')}</span>
                  <button className="button button-secondary button-small" onClick={() => onOpenInstance(process.id)}>{t('Открыть')}</button>
                </li>
              ))}
            </ul>
          )}
          <button className="panel-footer-link" onClick={onOpenTasks}>{t('Мои задачи')} <ArrowRight size={15} /></button>
        </section>
      </div>
    </div>
  )
}

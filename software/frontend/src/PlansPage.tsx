import { useEffect, useState } from 'react'
import { Check, CreditCard, LockKeyhole, ShieldCheck, X } from 'lucide-react'
import { platformApi, type Billing, type PlanInfo } from './platformApi'
import { locale, t } from './i18n'
import './account.css'

function limit(value: number | null) {
  return value === null ? t('без ограничений') : String(value)
}

function price(plan: PlanInfo) {
  return plan.monthlyPriceKzt === 0
    ? t('Бесплатно')
    : t('{price} ₸ в месяц', { price: plan.monthlyPriceKzt.toLocaleString(locale()) })
}

function Meter({ label, used, max }: { label: string; used: number; max: number | null }) {
  const percent = max ? Math.min(100, Math.round((used / max) * 100)) : 0
  const full = max !== null && used >= max
  return (
    <div className={`usage ${full ? 'usage-full' : ''}`}>
      <div><span>{label}</span><strong>{used} / {limit(max)}</strong></div>
      {max !== null && <div className="usage-bar" role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={max} aria-valuenow={Math.min(used, max)}><i style={{ width: `${percent}%` }} /></div>}
    </div>
  )
}

/** Tariff of the organisation: usage, plans and a demonstration "purchase" without any payment. */
export default function PlansPage({ token, onConnect }: { token: string; onConnect: () => void }) {
  const [billing, setBilling] = useState<Billing | null>(null)
  const [chosen, setChosen] = useState<PlanInfo | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  useEffect(() => {
    if (!token) return
    let active = true
    platformApi.billing(token)
      .then((result) => { if (active) { setBilling(result); setError('') } })
      .catch((reason: unknown) => { if (active) setError(reason instanceof Error ? reason.message : t('Не удалось загрузить тариф.')) })
    return () => { active = false }
  }, [token])

  if (!token) {
    return <div className="connect-hint"><LockKeyhole size={18} /><div><strong>{t('Войдите, чтобы увидеть тариф')}</strong><span>{t('Нужен действующий access token, выданный Keycloak.')}</span></div><button className="button button-secondary button-small" onClick={onConnect}>{t('Подключить')}</button></div>
  }
  if (!billing) {
    return <section className="panel account-panel">{error ? <div className="connect-error" role="alert">{error}</div> : <p role="status">{t('Загрузка…')}</p>}</section>
  }

  const current = billing.plans.find((plan) => plan.id === billing.plan) ?? billing.plans[0]
  const until = new Date(new Date(billing.periodEnd).getTime() - 1).toLocaleDateString(locale(), { timeZone: 'UTC' })

  const confirm = async () => {
    if (!chosen) return
    setBusy(true)
    setError('')
    setNotice('')
    try {
      setBilling(await platformApi.changePlan(token, chosen.id))
      setNotice(t('Тариф изменён на {plan}. Деньги не списывались.', { plan: chosen.title }))
      setChosen(null)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось сменить тариф.'))
      setChosen(null)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="account">
      {error && <div className="connect-error" role="alert">{error}</div>}
      {notice && <div className="account-success" role="status">{notice}</div>}
      <div className="account-demo"><ShieldCheck size={16} /><span>{t('Демонстрационные тарифы: настоящей оплаты нет, данные карты не запрашиваются.')}</span></div>
      {!billing.hasSeat && <div className="connect-error" role="alert">{t('Мест на тарифе не хватает: вам доступен только просмотр, пока администратор не сменит тариф.')}</div>}

      <section className="panel account-panel">
        <h2><CreditCard size={17} />{t('Текущий тариф: {plan}', { plan: current.title })}</h2>
        <p className="account-note">{t('AI-генерации считаются за календарный месяц, по {date} (UTC).', { date: until })}</p>
        <div className="usage-grid">
          <Meter label={t('Процессы')} used={billing.usage.processes} max={current.maxProcesses} />
          <Meter label={t('Пользователи с правом изменений')} used={billing.usage.users} max={current.maxUsers} />
          <Meter label={t('AI-генерации в этом месяце')} used={billing.usage.aiGenerations} max={current.maxAiGenerations} />
        </div>
        {!billing.enforced && <p className="account-note">{t('Проверка лимитов на сервере отключена.')}</p>}
      </section>

      <div className="plan-grid">
        {billing.plans.map((plan) => (
          <section className={`panel account-panel plan-card ${plan.id === billing.plan ? 'plan-current' : ''}`} key={plan.id}>
            <h2>{plan.title}</h2>
            <p className="plan-price">{price(plan)}</p>
            <ul>
              <li><Check size={14} />{t('Процессов: {value}', { value: limit(plan.maxProcesses) })}</li>
              <li><Check size={14} />{t('Пользователей: {value}', { value: limit(plan.maxUsers) })}</li>
              <li><Check size={14} />{t('AI-генераций в месяц: {value}', { value: limit(plan.maxAiGenerations) })}</li>
            </ul>
            {plan.id === billing.plan
              ? <span className="status-pill status-active"><i />{t('Подключён')}</span>
              : <button className="button button-primary button-full" disabled={!billing.canChangePlan || busy} onClick={() => setChosen(plan)}>{t('Выбрать')}</button>}
          </section>
        ))}
      </div>
      {!billing.canChangePlan && <p className="account-note">{t('Менять тариф может только администратор организации (роль tenant:admin).')}</p>}

      {chosen && (
        <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setChosen(null) }}>
          <section className="modal" role="dialog" aria-modal="true" aria-labelledby="plan-title">
            <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={() => setChosen(null)}><X size={18} /></button>
            <div className="modal-icon"><CreditCard size={21} /></div>
            <h2 id="plan-title">{t('Демонстрационная оплата')}</h2>
            <p className="modal-description"><strong>{chosen.title}</strong> — {price(chosen)}<br />{t('Это демонстрация: деньги не списываются, платёжный провайдер не подключён, данные карты не нужны. Тариф изменится сразу.')}</p>
            <div className="modal-actions"><button className="button button-secondary" type="button" onClick={() => setChosen(null)}>{t('Отмена')}</button><button className="button button-primary" type="button" disabled={busy} onClick={() => void confirm()}>{t('Подтвердить без оплаты')}</button></div>
          </section>
        </div>
      )}
    </div>
  )
}

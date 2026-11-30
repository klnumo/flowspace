import { useState } from 'react'
import { ArrowRight, Check, CircleHelp, X } from 'lucide-react'
import { t } from './i18n'
import './onboarding.css'

type Target = 'modeler' | 'processes' | 'tasks' | 'instances'

const HIDDEN_KEY = 'flowspace.onboarding.hidden'

function readHidden(): boolean {
  try {
    return window.localStorage.getItem(HIDDEN_KEY) === '1'
  } catch {
    return false
  }
}

function writeHidden(value: boolean) {
  try {
    if (value) window.localStorage.setItem(HIDDEN_KEY, '1')
    else window.localStorage.removeItem(HIDDEN_KEY)
  } catch {
    // Storage may be unavailable; the card then simply comes back after reload.
  }
}

interface Step {
  title: string
  text: string
  action: string
  target?: Target
  done?: boolean
}

function buildSteps(connected: boolean, hasDefinitions: boolean): Step[] {
  return [
    { title: 'Подключитесь', text: 'Нажмите «Подключиться» и войдите. Без входа данные не загрузятся.', action: 'Подключить', done: connected },
    { title: 'Создайте процесс', text: 'Опишите процесс словами (его нарисует AI) или выберите готовый шаблон в редакторе.', action: 'Открыть редактор', target: 'modeler' },
    { title: 'Опубликуйте', text: 'В конце страницы редактора введите название и нажмите «Опубликовать». Пока вы этого не сделали, процесс нельзя запустить.', action: 'Перейти к публикации', target: 'modeler', done: hasDefinitions },
    { title: 'Запустите', text: 'Откройте «Процессы» и нажмите «Запустить» рядом с нужным процессом.', action: 'Открыть каталог', target: 'processes' },
    { title: 'Выполните задачу', text: 'Задача появится в «Моих задачах». Нажмите «Взять себе» (если есть), затем «Открыть задачу» и «Подтвердить выполнение».', action: 'Мои задачи', target: 'tasks' },
  ]
}

function StepList({ connected, hasDefinitions, onConnect, onNavigate, onDone }: {
  connected: boolean
  hasDefinitions: boolean
  onConnect: () => void
  onNavigate: (screen: Target) => void
  onDone?: () => void
}) {
  const steps = buildSteps(connected, hasDefinitions)
  return (
    <ol className="onboarding-steps">
      {steps.map((step, index) => (
        <li key={step.title} className={step.done ? 'onboarding-step onboarding-step-done' : 'onboarding-step'}>
          <span className="onboarding-number">{step.done ? <Check size={14} /> : index + 1}</span>
          <div className="onboarding-copy">
            <strong>{t(step.title)}{step.done && <em>{t('готово')}</em>}</strong>
            <span>{t(step.text)}</span>
          </div>
          <button className="button button-secondary button-small" type="button" disabled={step.done && !step.target} onClick={() => {
            if (step.target) onNavigate(step.target)
            else onConnect()
            onDone?.()
          }}>{t(step.action)} <ArrowRight size={14} /></button>
        </li>
      ))}
    </ol>
  )
}

/** Short "what to do first" card on the overview screen. */
export function Onboarding(props: { connected: boolean; hasDefinitions: boolean; onConnect: () => void; onNavigate: (screen: Target) => void }) {
  const [hidden, setHidden] = useState(readHidden)
  if (hidden) {
    return <button className="text-button onboarding-restore" type="button" onClick={() => { writeHidden(false); setHidden(false) }}><CircleHelp size={14} />{t('Показать подсказку «С чего начать»')}</button>
  }
  return (
    <section className="panel onboarding" aria-label={t('С чего начать')}>
      <div className="panel-heading">
        <div><h2>{t('С чего начать')}</h2><p>{t('Пять шагов от идеи до выполненной задачи. Идите по порядку.')}</p></div>
        <button className="icon-button" type="button" aria-label={t('Скрыть подсказку')} title={t('Скрыть подсказку')} onClick={() => { writeHidden(true); setHidden(true) }}><X size={16} /></button>
      </div>
      <StepList connected={props.connected} hasDefinitions={props.hasDefinitions} onConnect={props.onConnect} onNavigate={props.onNavigate} />
    </section>
  )
}

/** Help dialog: the same steps plus a glossary of terms a newcomer will meet. */
export function HelpDialog(props: { connected: boolean; hasDefinitions: boolean; onClose: () => void; onConnect: () => void; onNavigate: (screen: Target) => void }) {
  const glossary: Array<[string, string]> = [
    ['Процесс', 'Схема из шагов: кто и что делает по порядку. Например, «Согласование заявки».'],
    ['Публикация', 'Сохранение схемы на сервере. После неё процесс можно запускать. Каждая публикация создаёт новую версию.'],
    ['Экземпляр', 'Один запуск процесса. У каждого запуска свой идентификатор (ID).'],
    ['Задача', 'Шаг процесса, который должен сделать человек. Задачи лежат в «Моих задачах».'],
    ['Бизнес-ключ', 'Ваша метка запуска, например номер заявки REQ-001. Нужна, чтобы потом легче найти запуск. Можно не заполнять.'],
    ['Срок (SLA)', 'Время, за которое задачу надо выполнить. Просроченные задачи подсвечиваются красным.'],
    ['Tenant', 'Ваша организация в системе. Вы видите только её процессы.'],
  ]
  return (
    <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) props.onClose() }}>
      <section className="modal help-modal" role="dialog" aria-modal="true" aria-labelledby="help-title">
        <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={props.onClose}><X size={18} /></button>
        <div className="modal-icon"><CircleHelp size={21} /></div>
        <h2 id="help-title">{t('Как пользоваться')}</h2>
        <StepList connected={props.connected} hasDefinitions={props.hasDefinitions} onConnect={props.onConnect} onNavigate={props.onNavigate} onDone={props.onClose} />
        <h3 className="help-subtitle">{t('Что значат слова')}</h3>
        <dl className="help-glossary">
          {glossary.map(([term, text]) => <div key={term}><dt>{t(term)}</dt><dd>{t(text)}</dd></div>)}
        </dl>
      </section>
    </div>
  )
}

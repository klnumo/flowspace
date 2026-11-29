import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { LoaderCircle, MessageSquare, Send, Undo2 } from 'lucide-react'
import type { ProcessDraft } from './api'
import { MAX_HISTORY_TURNS, MAX_INSTRUCTION_LENGTH, refineProcessDraft } from './aiRefineApi'
import { t } from './i18n'
import './ai-refine.css'

interface AiRefinePanelProps {
  token: string
  getXml: () => Promise<string>
  applyDraft: (draft: ProcessDraft) => Promise<void>
  applyXml: (xml: string) => Promise<void>
}

interface ChatMessage {
  id: number
  role: 'user' | 'assistant' | 'error'
  /** Sent to the model as history, so it is never re-translated. */
  content: string
  /** Renders app-generated messages in the current interface language. */
  text?: () => string
  warnings?: string[]
  /** Only exchanges that are still reflected in the diagram are sent to the model as history. */
  inHistory: boolean
}

interface AppliedChange {
  messageIds: number[]
  before: string
  after: string
}

/** Translated on render; a clicked example is sent in the language it is shown in. */
const examples = () => [
  t('Добавь согласование у директора перед завершением'),
  t('Установи срок 2 дня на проверку заявки'),
]

function describeChange(draft: ProcessDraft): { content: string; text: () => string } {
  const elements = Array.isArray(draft.dsl.elements) ? (draft.dsl.elements as Array<{ type?: string; name?: string }>) : []
  const tasks = elements.filter((element) => element.type === 'userTask').map((element) => element.name)
  const count = tasks.length
  const names = tasks.join(', ')
  return {
    content: `Изменения применены. Задачи в схеме (${count}): ${names || 'нет'}.`,
    text: () => t('Изменения применены. Задачи в схеме ({count}): {tasks}.', { count, tasks: names || t('нет') }),
  }
}

/** A message of the app itself: translated on every render. */
const appText = (text: () => string) => ({ content: text(), text })

const errorText = (reason: unknown, fallback: () => string) =>
  appText(reason instanceof Error ? () => reason.message : fallback)

export default function AiRefinePanel({ token, getXml, applyDraft, applyXml }: AiRefinePanelProps) {
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [changes, setChanges] = useState<AppliedChange[]>([])
  const [instruction, setInstruction] = useState('')
  const [busy, setBusy] = useState<'refine' | 'undo' | null>(null)
  const nextId = useRef(0)
  const logRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const log = logRef.current
    if (log) log.scrollTop = log.scrollHeight
  }, [messages, busy])

  const message = (
    role: ChatMessage['role'],
    body: Pick<ChatMessage, 'content' | 'text'>,
    extra: Partial<Pick<ChatMessage, 'warnings' | 'inHistory'>> = {},
  ): ChatMessage => ({ id: nextId.current++, role, inHistory: false, ...body, ...extra })

  const submit = async (event?: FormEvent) => {
    event?.preventDefault()
    const text = instruction.trim()
    if (!token || !text || busy) return
    const history = messages
      .filter((item) => item.inHistory)
      .slice(-MAX_HISTORY_TURNS)
      .map((item) => ({
        role: item.role === 'user' ? 'user' as const : 'assistant' as const,
        content: item.content.slice(0, MAX_INSTRUCTION_LENGTH),
      }))
    const question = message('user', { content: text })
    setMessages((current) => [...current, question])
    setInstruction('')
    setBusy('refine')
    try {
      const before = await getXml()
      const draft = await refineProcessDraft(token, { bpmnXml: before, instruction: text, history })
      if (await getXml() !== before) {
        throw new Error(t('Схема изменилась, пока AI готовил ответ. Результат не применён — отправьте запрос ещё раз.'))
      }
      await applyDraft(draft)
      const after = await getXml()
      const answer = message('assistant', describeChange(draft), { warnings: draft.warnings, inHistory: true })
      setMessages((current) => [
        ...current.map((item) => item.id === question.id ? { ...item, inHistory: true } : item),
        answer,
      ])
      setChanges((current) => [...current, { messageIds: [question.id, answer.id], before, after }])
    } catch (reason) {
      const failure = message('error', errorText(reason, () => t('Не удалось доработать схему.')))
      setMessages((current) => [...current, failure])
      setInstruction((current) => current || text)
    } finally {
      setBusy(null)
    }
  }

  const undo = async () => {
    const change = changes.at(-1)
    if (!change || busy) return
    setBusy('undo')
    try {
      if (await getXml() !== change.after
        && !window.confirm(t('После изменения AI схема менялась. Эти правки будут потеряны. Отменить изменение?'))) return
      await applyXml(change.before)
      setChanges((current) => current.slice(0, -1))
      const note = message('assistant', appText(() => t('Последнее изменение отменено.')))
      setMessages((current) => [
        ...current.map((item) => change.messageIds.includes(item.id) ? { ...item, inHistory: false } : item),
        note,
      ])
    } catch (reason) {
      const failure = message('error', errorText(reason, () => t('Не удалось отменить изменение.')))
      setMessages((current) => [...current, failure])
    } finally {
      setBusy(null)
    }
  }

  const onKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) void submit()
  }

  return (
    <section className="ai-refine" aria-label={t('Доработка схемы с помощью AI')}>
      <header className="ai-refine-header">
        <div className="ai-refine-title">
          <span className="ai-refine-icon"><MessageSquare size={17} /></span>
          <div>
            <h3>{t('Доработать схему диалогом')}</h3>
            <p>{t('AI изменяет схему, открытую в редакторе. Ничего не публикуется без вашей проверки.')}</p>
          </div>
        </div>
        <button className="button button-secondary button-small" type="button" disabled={!changes.length || busy !== null} onClick={() => void undo()}>
          <Undo2 size={14} />{t('Отменить последнее изменение')}
        </button>
      </header>

      <div className="ai-refine-log" ref={logRef} role="log" aria-live="polite">
        {messages.length === 0 && (
          <div className="ai-refine-empty">
            <span>{t('Например:')}</span>
            {examples().map((example) => <button key={example} type="button" onClick={() => setInstruction(example)}>{example}</button>)}
          </div>
        )}
        {messages.map((item) => (
          <article key={item.id} className={`ai-refine-message ai-refine-${item.role}`}>
            <strong>{item.role === 'user' ? t('Вы') : item.role === 'error' ? t('Ошибка') : 'AI'}</strong>
            <p>{item.text?.() ?? item.content}</p>
            {item.warnings && item.warnings.length > 0 && (
              <details open>
                <summary>{t('Предупреждения ({count})', { count: item.warnings.length })}</summary>
                <ul>{item.warnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>
              </details>
            )}
          </article>
        ))}
        {busy === 'refine' && <div className="ai-refine-pending"><LoaderCircle size={15} className="spin" />{t('Проверка и доработка схемы…')}</div>}
      </div>

      <form className="ai-refine-form" onSubmit={submit}>
        <textarea
          aria-label={t('Что изменить в схеме')}
          rows={2}
          maxLength={MAX_INSTRUCTION_LENGTH}
          value={instruction}
          onChange={(event) => setInstruction(event.target.value)}
          onKeyDown={onKeyDown}
          placeholder={t('Что изменить в схеме? Ctrl+Enter — отправить')}
        />
        <button className="button button-primary" type="submit" disabled={!token || !instruction.trim() || busy !== null}>
          <Send size={15} />{t('Изменить')}
        </button>
      </form>
      <p className="ai-refine-note">
        {token
          ? t('Схема и текст запроса отправляются AI-провайдеру, настроенному на backend. Раскладка элементов строится заново.')
          : t('Для доработки с AI подключите API с правом process:write.')}
      </p>
    </section>
  )
}

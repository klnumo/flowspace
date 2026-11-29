import { useEffect, useRef, useState, type RefObject } from 'react'
import { ArrowDown, ArrowUp, ListChecks, Plus, Trash2 } from 'lucide-react'
import type { BpmnEditorHandle, FormSnapshot } from './BpmnEditor'
import type { TaskAssignment } from './flowableModdle'
import {
  createDraft,
  EDITABLE_TYPES,
  makeFieldId,
  MAX_FIELDS,
  MAX_LABEL_LENGTH,
  optionLines,
  toDraft,
  TYPE_LABELS,
  validateDrafts,
  type DraftField,
  type FieldErrorKey,
  type FieldErrors,
} from './formSchema'
import { t } from './i18n'
import './form-builder.css'

interface FormBuilderProps {
  editorRef: RefObject<BpmnEditorHandle | null>
  selectedTask: TaskAssignment | null
}

type Mode = 'task' | 'start'

export default function FormBuilder({ editorRef, selectedTask }: FormBuilderProps) {
  const [mode, setMode] = useState<Mode>('task')
  const taskId = mode === 'task' ? selectedTask?.id ?? null : null

  return (
    <section className="form-builder" aria-labelledby="form-builder-title">
      <header className="fb-header">
        <div>
          <h3 id="form-builder-title"><ListChecks size={16} />{t('Конструктор форм')}</h3>
          <p>{mode === 'start'
            ? t('Поля, которые заполняются при запуске процесса.')
            : selectedTask
              ? t('Форма задачи «{name}»', { name: selectedTask.name || selectedTask.id })
              : t('Поля, которые исполнитель заполняет при выполнении задачи.')}</p>
        </div>
        <div className="fb-switch" role="group" aria-label={t('Какую форму редактировать')}>
          <button type="button" aria-pressed={mode === 'task'} onClick={() => setMode('task')}>{t('Форма выбранной задачи')}</button>
          <button type="button" aria-pressed={mode === 'start'} onClick={() => setMode('start')}>{t('Стартовая форма процесса')}</button>
        </div>
      </header>
      {mode === 'task' && taskId === null
        ? <p className="fb-empty">{t('Выберите пользовательскую задачу на схеме.')}</p>
        : <FormEditor key={`${mode}:${taskId}`} editorRef={editorRef} taskId={taskId} />}
    </section>
  )
}

interface FormState {
  drafts: DraftField[]
  loadError?: string
  /** Changes on every reload so that the preview forgets entered values. */
  revision: number
}

function FormEditor({ editorRef, taskId }: { editorRef: FormBuilderProps['editorRef']; taskId: string | null }) {
  const [form, setForm] = useState<FormState | null>(null)
  /** Only the reason is stored, so that the message follows the interface language. */
  const [writeError, setWriteError] = useState<{ reason: string } | null>(null)
  const documentationRef = useRef('')
  const revisionRef = useRef(0)
  const writingRef = useRef(false)

  const show = (snapshot: FormSnapshot) => {
    documentationRef.current = snapshot.documentation
    revisionRef.current += 1
    setForm({ drafts: snapshot.fields.map(toDraft), loadError: snapshot.error, revision: revisionRef.current })
    setWriteError(null)
  }
  const showRef = useRef(show)

  useEffect(() => {
    const editor = editorRef.current
    if (!editor) return
    const reload = (force: boolean) => {
      // Our own write also raises a change event; the draft on screen is already up to date then.
      if (writingRef.current) return
      const snapshot = editor.readFormFields(taskId)
      if (!snapshot) setForm(null)
      else if (force || snapshot.documentation !== documentationRef.current) showRef.current(snapshot)
    }
    reload(true)
    return editor.subscribeToChanges((change) => reload(change === 'import'))
  }, [editorRef, taskId])

  const write = (drafts: DraftField[]): FormSnapshot | null => {
    const { fields } = validateDrafts(drafts)
    if (!fields) return null
    writingRef.current = true
    try {
      const snapshot = editorRef.current?.writeFormFields(taskId, fields)
      if (!snapshot) throw new Error(t('Элемент схемы недоступен.'))
      documentationRef.current = snapshot.documentation
      setWriteError(null)
      return snapshot
    } catch (reason) {
      setWriteError({ reason: reason instanceof Error ? reason.message : '' })
      return null
    } finally {
      writingRef.current = false
    }
  }

  const writeErrorText = writeError && t('Не удалось записать форму в схему. {reason}', { reason: writeError.reason })

  if (!form) return <p className="fb-empty">{t('Диаграмма загружается или элемент недоступен.')}</p>

  if (form.loadError) {
    return (
      <div className="fb-alert" role="alert">
        <p>{t(form.loadError)} {t('Остальной текст описания элемента при сбросе сохранится, поля формы будут удалены.')}</p>
        <button type="button" className="button button-secondary button-small" onClick={() => {
          const snapshot = write([])
          if (snapshot) show(snapshot)
        }}>{t('Сбросить повреждённую форму')}</button>
        {writeErrorText && <p>{writeErrorText}</p>}
      </div>
    )
  }

  const { drafts } = form
  const { errors } = validateDrafts(drafts)

  const apply = (next: DraftField[]) => {
    setForm({ ...form, drafts: next })
    write(next)
  }
  const patch = (uid: string, changes: Partial<DraftField>) => apply(drafts.map((draft) => {
    if (draft.uid !== uid) return draft
    const next = { ...draft, ...changes }
    if (changes.label !== undefined && next.autoId) {
      next.id = makeFieldId(next.label, drafts.filter((other) => other.uid !== uid).map((other) => other.id))
    }
    return next
  }))
  const move = (index: number, offset: -1 | 1) => {
    const next = [...drafts]
    ;[next[index], next[index + offset]] = [next[index + offset], next[index]]
    apply(next)
  }

  return (
    <div className="fb-body">
      <div className="fb-fields">
        {errors.size > 0 && (
          <p className="fb-alert" role="alert">
            {t('Изменения пока не записаны в схему: исправьте ошибки в полях. При экспорте и публикации попадёт последняя корректная версия формы.')}
          </p>
        )}
        {drafts.length > MAX_FIELDS && <p className="fb-alert" role="alert">{t('В форме может быть не более {max} полей.', { max: MAX_FIELDS })}</p>}
        {writeErrorText && <p className="fb-alert" role="alert">{writeErrorText}</p>}
        {!drafts.length && <p className="fb-empty">{t('Полей пока нет. Без полей переменные передаются в виде JSON.')}</p>}
        <ol>
          {drafts.map((draft, index) => (
            <li key={draft.uid}>
              <FieldCard
                draft={draft}
                errors={errors.get(draft.uid) ?? {}}
                position={index + 1}
                isFirst={index === 0}
                isLast={index === drafts.length - 1}
                onChange={(changes) => patch(draft.uid, changes)}
                onMove={(offset) => move(index, offset)}
                onRemove={() => apply(drafts.filter((other) => other.uid !== draft.uid))}
              />
            </li>
          ))}
        </ol>
        <button
          type="button"
          className="button button-tonal button-small"
          disabled={drafts.length >= MAX_FIELDS}
          onClick={() => apply([...drafts, createDraft(drafts)])}
        ><Plus size={14} />{t('Добавить поле')}</button>
      </div>
      <Preview key={form.revision} drafts={drafts} />
    </div>
  )
}

interface FieldCardProps {
  draft: DraftField
  errors: FieldErrors
  position: number
  isFirst: boolean
  isLast: boolean
  onChange: (changes: Partial<DraftField>) => void
  onMove: (offset: -1 | 1) => void
  onRemove: () => void
}

function FieldCard({ draft, errors, position, isFirst, isLast, onChange, onMove, onRemove }: FieldCardProps) {
  const numeric = draft.type === 'number' || draft.type === 'integer'
  const showOptions = numeric || draft.type === 'string' || draft.options !== ''
  const supported = (EDITABLE_TYPES as readonly string[]).includes(draft.type)
  const name = draft.label.trim() || t('поле {position}', { position })

  const error = (key: FieldErrorKey) => errors[key] && <small className="fb-error" role="alert">{errors[key]}</small>
  const constraint = (key: 'minLength' | 'maxLength' | 'minimum' | 'maximum', label: string) => (
    <label className="field">
      <span>{label}</span>
      <input
        value={draft[key]}
        inputMode={key === 'minLength' || key === 'maxLength' ? 'numeric' : 'decimal'}
        placeholder={t('не задано')}
        aria-invalid={Boolean(errors[key])}
        onChange={(event) => onChange({ [key]: event.target.value })}
      />
      {error(key)}
    </label>
  )

  return (
    <fieldset className="fb-card">
      <legend className="sr-only">{t('Поле {position}: {name}', { position, name })}</legend>
      <div className="fb-card-head">
        <span className="fb-number">{position}</span>
        <strong>{name}</strong>
        <button type="button" disabled={isFirst} onClick={() => onMove(-1)} aria-label={t('Переместить выше: {name}', { name })} title={t('Выше')}><ArrowUp size={14} /></button>
        <button type="button" disabled={isLast} onClick={() => onMove(1)} aria-label={t('Переместить ниже: {name}', { name })} title={t('Ниже')}><ArrowDown size={14} /></button>
        <button type="button" className="fb-remove" onClick={onRemove} aria-label={t('Удалить: {name}', { name })} title={t('Удалить')}><Trash2 size={14} /></button>
      </div>
      <div className="fb-grid">
        <label className="field">
          <span>{t('Подпись')}</span>
          <input value={draft.label} maxLength={MAX_LABEL_LENGTH} aria-invalid={Boolean(errors.label)} onChange={(event) => onChange({ label: event.target.value })} />
          {error('label')}
        </label>
        <label className="field">
          <span>{t('Идентификатор')} <em>{t('переменная процесса')}</em></span>
          <input value={draft.id} maxLength={64} spellCheck={false} aria-invalid={Boolean(errors.id)} onChange={(event) => onChange({ id: event.target.value, autoId: false })} />
          {error('id') || <small>{t('Используется в условиях шлюзов')}</small>}
        </label>
        <label className="field">
          <span>{t('Тип')}</span>
          <select
            value={draft.type}
            aria-invalid={Boolean(errors.type)}
            onChange={(event) => {
              const type = event.target.value
              onChange(type === 'boolean' || type === 'date' ? { type, options: '' } : { type })
            }}
          >
            {!supported && <option value={draft.type} disabled>{t('{type} (не поддерживается)', { type: draft.type })}</option>}
            {EDITABLE_TYPES.map((type) => <option key={type} value={type}>{t(TYPE_LABELS[type])}</option>)}
          </select>
          {error('type')}
        </label>
        <label className="fb-check">
          <input type="checkbox" checked={draft.required} onChange={(event) => onChange({ required: event.target.checked })} />
          <span>{t('Обязательное поле')}{draft.type === 'boolean' && <small>{t('Значение «да» или «нет» передаётся всегда')}</small>}</span>
        </label>
        {draft.type === 'string' && <>{constraint('minLength', t('Мин. длина'))}{constraint('maxLength', t('Макс. длина'))}</>}
        {numeric && <>{constraint('minimum', t('Минимум'))}{constraint('maximum', t('Максимум'))}</>}
        {showOptions && (
          <label className="field fb-wide">
            <span>{t('Варианты выбора')} <em>{t('необязательно, по одному в строке')}</em></span>
            <textarea value={draft.options} rows={3} aria-invalid={Boolean(errors.options)} onChange={(event) => onChange({ options: event.target.value })} />
            {error('options') || <small>{t('Если заданы, поле отображается выпадающим списком')}</small>}
          </label>
        )}
      </div>
    </fieldset>
  )
}

/** Nothing here is submitted: the controls only show how the form will look. */
function Preview({ drafts }: { drafts: DraftField[] }) {
  return (
    <aside className="fb-preview" aria-label={t('Предпросмотр формы')}>
      <h4>{t('Предпросмотр')}</h4>
      {!drafts.length && <p className="fb-empty">{t('Добавьте поле, чтобы увидеть форму.')}</p>}
      {drafts.map((draft) => {
        const label = <span>{draft.label || t('Без подписи')}{draft.required && <em> {t('обязательно')}</em>}</span>
        const options = [...new Set(optionLines(draft.options))]
        const key = `${draft.uid}:${draft.type}`
        if (options.length && draft.type !== 'boolean') {
          return (
            <label className="field" key={key}>{label}
              <select defaultValue=""><option value="">{t('Выберите значение')}</option>{options.map((option) => <option key={option} value={option}>{option}</option>)}</select>
            </label>
          )
        }
        if (draft.type === 'boolean') {
          return <label className="fb-check" key={key}><input type="checkbox" />{label}</label>
        }
        return (
          <label className="field" key={key}>{label}
            <input type={draft.type === 'date' ? 'date' : draft.type === 'number' || draft.type === 'integer' ? 'number' : 'text'} step={draft.type === 'number' ? 'any' : undefined} />
          </label>
        )
      })}
    </aside>
  )
}

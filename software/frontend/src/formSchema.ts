// Form metadata stored in BPMN documentation; the format is read by the backend FormMetadataParser.
import type { FormField } from './api'
import { t } from './i18n'

export const FORM_MARKER = 'FLOWSPACE_FORM_SCHEMA_V1:'
/** The backend accepts at most 100 variables per start / complete request. */
export const MAX_FIELDS = 100
export const MAX_LABEL_LENGTH = 160
const MAX_INT = 2147483647

/** `file` is intentionally absent: it cannot be filled in at runtime. */
export const EDITABLE_TYPES = ['string', 'number', 'integer', 'boolean', 'date'] as const

/** Translation keys: render with t(). */
export const TYPE_LABELS: Record<(typeof EDITABLE_TYPES)[number], string> = {
  string: 'Строка',
  number: 'Число',
  integer: 'Целое число',
  boolean: 'Да / нет',
  date: 'Дата',
}

export type FieldOption = string | number | boolean

/** A field exactly as it is serialized to JSON (note `enum`, while the REST API returns `options`). */
export interface StoredField {
  id: string
  label: string
  type: FormField['type']
  required: boolean
  minLength?: number
  maxLength?: number
  minimum?: number
  maximum?: number
  enum?: FieldOption[]
  [key: string]: unknown
}

/** Editor state of a field: constraints are kept as typed text until they are valid. */
export interface DraftField {
  uid: string
  /** The id follows the label until the user edits the id manually. */
  autoId: boolean
  id: string
  label: string
  type: string
  required: boolean
  minLength: string
  maxLength: string
  minimum: string
  maximum: string
  /** One option per line. */
  options: string
  /** Unknown JSON keys, written back unchanged. */
  extra: Record<string, unknown>
}

export type FieldErrorKey = 'id' | 'label' | 'type' | 'minLength' | 'maxLength' | 'minimum' | 'maximum' | 'options'
export type FieldErrors = Partial<Record<FieldErrorKey, string>>

export interface DocumentationEntry {
  /** Index of the original documentation element whose attributes should be kept. */
  source: number
  text: string
}

function splitDocumentation(text: string): { rest: string; json: string } | null {
  const markerIndex = text.indexOf(FORM_MARKER)
  if (markerIndex < 0) return null
  const before = text.slice(0, markerIndex).trimEnd()
  const tail = text.slice(markerIndex + FORM_MARKER.length).trim()
  let end = tail.length
  if (tail.startsWith('[')) {
    let depth = 0
    let quoted = false
    for (let index = 0; index < tail.length; index += 1) {
      const char = tail[index]
      if (quoted) {
        if (char === '\\') index += 1
        else if (char === '"') quoted = false
      } else if (char === '"') quoted = true
      else if (char === '[' || char === '{') depth += 1
      else if (char === ']' || char === '}') {
        depth -= 1
        if (depth === 0) {
          end = index + 1
          break
        }
      }
    }
  }
  const after = tail.slice(end).trim()
  return { rest: [before, after].filter(Boolean).join('\n'), json: tail.slice(0, end) }
}

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value)

/** A translation key: the error outlives a language switch, so it is rendered with t(). */
const BROKEN_FORM_ERROR = 'Описание формы в схеме повреждено: ожидается JSON-массив полей с id, label и type.'

/** Reads the form from the texts of all documentation elements of one BPMN element. */
export function readFields(texts: string[]): { fields: StoredField[]; error?: string } {
  const split = texts.map(splitDocumentation).findLast((item) => item !== null)
  if (!split) return { fields: [] }
  const broken = { fields: [], error: BROKEN_FORM_ERROR }
  try {
    const parsed: unknown = JSON.parse(split.json)
    if (!Array.isArray(parsed)) return broken
    const valid = parsed.every((field) => isObject(field)
      && typeof field.id === 'string' && typeof field.label === 'string' && typeof field.type === 'string')
    return valid ? { fields: parsed as StoredField[] } : broken
  } catch {
    return broken
  }
}

/**
 * Returns the new documentation elements. Other text is preserved; the form always ends up in the last element,
 * and the JSON is the last thing in it. An empty field list removes the form.
 */
export function writeFields(texts: string[], fields: StoredField[]): DocumentationEntry[] {
  const entries: DocumentationEntry[] = []
  let target = -1
  texts.forEach((text, source) => {
    const split = splitDocumentation(text)
    if (split) target = source
    const nextText = split ? split.rest : text
    entries.push({ source, text: nextText })
  })
  if (target < 0) target = texts.length - 1

  const others = entries.filter((entry) => entry.source !== target && entry.text.trim())
  const rest = entries[target]?.text ?? ''
  const form = fields.length ? `${FORM_MARKER}${JSON.stringify(fields)}` : ''
  const text = [rest, form].filter((part) => part.trim()).join('\n')
  return text ? [...others, { source: target, text }] : others
}

let uidCounter = 0
const nextUid = () => `field-${++uidCounter}`

const numberText = (value: unknown) => (typeof value === 'number' ? String(value) : '')

export function toDraft(field: StoredField): DraftField {
  const { id, label, type, required, minLength, maxLength, minimum, maximum, enum: options, ...extra } = field
  return {
    uid: nextUid(),
    autoId: false,
    id,
    label,
    type,
    required: required === true || String(required) === 'true',
    minLength: numberText(minLength),
    maxLength: numberText(maxLength),
    minimum: numberText(minimum),
    maximum: numberText(maximum),
    options: Array.isArray(options) ? options.map(String).join('\n') : '',
    extra,
  }
}

const TRANSLITERATION: Record<string, string> = {
  а: 'a', б: 'b', в: 'v', г: 'g', д: 'd', е: 'e', ё: 'e', ж: 'zh', з: 'z', и: 'i', й: 'y', к: 'k', л: 'l',
  м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'h', ц: 'ts', ч: 'ch', ш: 'sh',
  щ: 'sch', ъ: '', ы: 'y', ь: '', э: 'e', ю: 'yu', я: 'ya',
  ә: 'a', ғ: 'g', қ: 'q', ң: 'ng', ө: 'o', ұ: 'u', ү: 'u', һ: 'h', і: 'i',
}

/** Names that would break gateway conditions or overwrite the process starter variable. */
const RESERVED_IDS = new Set([
  'initiator', 'and', 'or', 'not', 'eq', 'ne', 'lt', 'gt', 'le', 'ge', 'true', 'false', 'null', 'empty', 'div',
  'mod', 'instanceof',
])

export function makeFieldId(label: string, taken: string[]): string {
  const latin = Array.from(label.toLowerCase(), (char) => TRANSLITERATION[char] ?? char).join('')
  const words = latin.split(/[^a-z0-9]+/).filter(Boolean)
  let base = words.map((word, index) => (index ? word[0].toUpperCase() + word.slice(1) : word)).join('')
  if (!/^[a-z]/.test(base)) base = `field${base}`
  base = base.slice(0, 60)
  let id = base
  for (let suffix = 2; taken.includes(id) || RESERVED_IDS.has(id); suffix += 1) id = `${base}${suffix}`
  return id
}

export function createDraft(existing: DraftField[]): DraftField {
  let number = existing.length + 1
  const defaultLabel = () => t('Поле {number}', { number })
  while (existing.some((field) => field.label === defaultLabel())) number += 1
  const label = defaultLabel()
  return {
    uid: nextUid(),
    autoId: true,
    id: makeFieldId(label, existing.map((field) => field.id)),
    label,
    type: 'string',
    required: false,
    minLength: '',
    maxLength: '',
    minimum: '',
    maximum: '',
    options: '',
    extra: {},
  }
}

export const optionLines = (value: string) => value.split('\n').map((line) => line.trim()).filter(Boolean)

const parseDecimal = (text: string) => {
  const normalized = text.trim().replace(',', '.')
  return /^[+-]?(\d+(\.\d*)?|\.\d+)([eE][+-]?\d+)?$/.test(normalized) ? Number(normalized) : Number.NaN
}

function isRealDate(text: string) {
  const date = new Date(`${text}T00:00:00Z`)
  return /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(date.getTime()) && date.toISOString().startsWith(text)
}

/** `fields` is null while at least one field is invalid: such a form must not be written to the diagram. */
export function validateDrafts(drafts: DraftField[]): { fields: StoredField[] | null; errors: Map<string, FieldErrors> } {
  const errors = new Map<string, FieldErrors>()
  const fields = drafts.map((draft) => {
    const issues: FieldErrors = {}
    const field: StoredField = {
      ...draft.extra,
      id: draft.id,
      label: draft.label.trim(),
      type: draft.type as StoredField['type'],
      required: draft.required,
    }

    if (!field.label) issues.label = t('Введите подпись поля.')
    else if (field.label.length > MAX_LABEL_LENGTH) issues.label = t('Подпись не длиннее {max} символов.', { max: MAX_LABEL_LENGTH })

    if (!draft.id) issues.id = t('Введите идентификатор.')
    else if (!/^[A-Za-z][A-Za-z0-9_-]{0,63}$/.test(draft.id)) {
      issues.id = t('Латинская буква в начале; далее латиница, цифры, «_» или «-», не более 64 символов.')
    } else if (RESERVED_IDS.has(draft.id)) issues.id = t('Имя «{id}» зарезервировано, выберите другое.', { id: draft.id })
    else if (drafts.some((other) => other !== draft && other.id === draft.id)) {
      issues.id = t('Идентификатор уже используется в этой форме.')
    }

    if (!(EDITABLE_TYPES as readonly string[]).includes(draft.type)) {
      issues.type = t('Тип «{type}» не поддерживается при выполнении, выберите другой.', { type: draft.type })
    }

    const numeric = draft.type === 'number' || draft.type === 'integer'
    if (draft.type === 'string') {
      for (const [key, min] of [['minLength', 0], ['maxLength', 1]] as const) {
        const text = draft[key].trim()
        if (!text) continue
        const value = Number(text)
        if (!/^\d+$/.test(text) || value < min || value > MAX_INT) issues[key] = t('Нужно целое число не меньше {min}.', { min })
        else field[key] = value
      }
      if (field.minLength !== undefined && field.maxLength !== undefined && field.minLength > field.maxLength) {
        issues.maxLength = t('Максимальная длина меньше минимальной.')
      }
    }
    if (numeric) {
      for (const key of ['minimum', 'maximum'] as const) {
        if (!draft[key].trim()) continue
        const value = parseDecimal(draft[key])
        if (!Number.isFinite(value)) issues[key] = t('Нужно число.')
        else if (draft.type === 'integer' && !Number.isSafeInteger(value)) issues[key] = t('Нужно целое число.')
        else field[key] = value
      }
      if (field.minimum !== undefined && field.maximum !== undefined && field.minimum > field.maximum) {
        issues.maximum = t('Максимум меньше минимума.')
      }
    }

    const lines = optionLines(draft.options)
    if (lines.length) {
      const values: FieldOption[] = []
      for (const line of lines) {
        let value: FieldOption = line
        let problem = ''
        if (draft.type === 'boolean') problem = t('Для типа «Да / нет» варианты не применяются, очистите список.')
        else if (numeric) {
          value = parseDecimal(line)
          if (!Number.isFinite(value)) problem = t('Вариант «{line}» не является числом.', { line })
          else if (draft.type === 'integer' && !Number.isSafeInteger(value)) problem = t('Вариант «{line}» не является целым числом.', { line })
          else if ((field.minimum !== undefined && value < field.minimum) || (field.maximum !== undefined && value > field.maximum)) {
            problem = t('Вариант «{line}» выходит за заданные границы.', { line })
          }
        } else if (draft.type === 'date' && !isRealDate(line)) {
          problem = t('Вариант «{line}» не является датой в формате ГГГГ-ММ-ДД.', { line })
        } else if (draft.type === 'string'
          && ((field.minLength !== undefined && line.length < field.minLength)
            || (field.maxLength !== undefined && line.length > field.maxLength))) {
          problem = t('Длина варианта «{line}» не соответствует ограничениям.', { line })
        }
        if (!problem && values.includes(value)) problem = t('Вариант «{line}» повторяется.', { line })
        if (problem) {
          issues.options = problem
          break
        }
        values.push(value)
      }
      field.enum = values
    }

    if (Object.keys(issues).length) errors.set(draft.uid, issues)
    return field
  })
  return { fields: errors.size || drafts.length > MAX_FIELDS ? null : fields, errors }
}

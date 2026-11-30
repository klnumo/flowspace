import { api, type ProcessTask } from './api'
import { t } from './i18n'

export type VariableType = 'string' | 'number' | 'boolean'

export interface VariableRow {
  key: number
  name: string
  type: VariableType
  /** For boolean rows: 'true' | 'false' | '' (not chosen yet). */
  value: string
  /** The row was inferred from a gateway condition: the process needs this variable. */
  required: boolean
}

export interface SuggestedVariable {
  name: string
  type: VariableType
}

const NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_]*$/
const RESERVED = new Set([
  'true', 'false', 'null', 'empty', 'and', 'or', 'not', 'eq', 'ne', 'gt', 'lt', 'ge', 'le', 'div', 'mod', 'instanceof',
])
const MAX_VARIABLES = 100

let nextKey = 1

export function newRow(partial: Partial<VariableRow> = {}): VariableRow {
  return { key: nextKey++, name: '', type: 'string', value: '', required: false, ...partial }
}

export function rowFromSuggestion(suggestion: SuggestedVariable): VariableRow {
  return newRow({ name: suggestion.name, type: suggestion.type, required: true })
}

/** Converts the editor rows to the `variables` object of the API; throws a user-readable Error. */
export function collectRowVariables(rows: VariableRow[]): Record<string, unknown> {
  const variables: Record<string, unknown> = {}
  for (const row of rows) {
    const name = row.name.trim()
    if (!name) {
      if (row.value.trim() === '' || row.type === 'boolean') continue
      throw new Error(t('Укажите имя переменной.'))
    }
    if (!NAME_PATTERN.test(name)) {
      throw new Error(t('Имя переменной «{name}» должно состоять из латинских букв, цифр и «_» и не начинаться с цифры.', { name }))
    }
    if (name in variables) throw new Error(t('Переменная «{name}» указана дважды.', { name }))
    if (row.type === 'boolean') {
      if (row.value === '') throw new Error(t('Выберите значение переменной «{name}».', { name }))
      variables[name] = row.value === 'true'
    } else if (row.type === 'number') {
      const parsed = Number(row.value)
      if (row.value.trim() === '' || !Number.isFinite(parsed)) {
        throw new Error(t('Переменная «{name}» должна быть числом.', { name }))
      }
      variables[name] = parsed
    } else {
      if (row.value === '' && row.required) throw new Error(t('Укажите значение переменной «{name}».', { name }))
      variables[name] = row.value
    }
  }
  if (Object.keys(variables).length > MAX_VARIABLES) throw new Error(t('Можно передать не более 100 переменных.'))
  return variables
}

function children(parent: Element, localName: string): Element[] {
  return Array.from(parent.children).filter((element) => element.localName === localName)
}

/** Variables used by one gateway condition such as ${approved}, ${!approved} or ${amount > 1000}. */
function expressionVariables(expression: string): SuggestedVariable[] {
  const found = new Map<string, VariableType>()
  for (const block of expression.matchAll(/[$#]\{([^}]*)\}/g)) {
    const body = block[1]
    for (const match of body.matchAll(/(?<![\w.'"])([A-Za-z_]\w*)(?!\w)(?!\s*\()/g)) {
      const name = match[1]
      if (RESERVED.has(name)) continue
      const rest = body.slice((match.index ?? 0) + name.length)
      const before = body.slice(0, match.index ?? 0)
      if (/^\s*\./.test(rest)) continue // object property access: not a plain process variable
      const compared = /^\s*(==|!=|<=|>=|<|>|eq\b|ne\b|lt\b|gt\b|le\b|ge\b)\s*(-?\d)/.test(rest)
        || /(-?\d[\d.]*)\s*(==|!=|<=|>=|<|>)\s*$/.test(before)
      const quoted = /^\s*(==|!=|eq\b|ne\b)\s*['"]/.test(rest)
      const type: VariableType = quoted ? 'string' : compared ? 'number' : 'boolean'
      if (!found.has(name)) found.set(name, type)
    }
  }
  return Array.from(found, ([name, type]) => ({ name, type }))
}

/**
 * Finds the variables that the gateways right after the given user task need to decide the route.
 * Walks forward from the task through non-user nodes and reads the conditions of gateway outgoing flows.
 */
export function inferVariablesFromBpmn(bpmnXml: string, taskName: string): SuggestedVariable[] {
  const doc = new DOMParser().parseFromString(bpmnXml, 'application/xml')
  if (doc.getElementsByTagName('parsererror').length) return []
  const all = Array.from(doc.getElementsByTagName('*'))
  const flows = all.filter((element) => element.localName === 'sequenceFlow')
  const userTasks = all.filter((element) => element.localName === 'userTask')
  const task = userTasks.find((element) => element.getAttribute('name') === taskName)
  if (!task) return []
  const byId = new Map(all.filter((element) => element.getAttribute('id')).map((element) => [element.getAttribute('id') as string, element]))

  const result = new Map<string, SuggestedVariable>()
  const visited = new Set<string>()
  const queue: string[] = [task.getAttribute('id') as string]
  while (queue.length) {
    const current = queue.shift() as string
    if (visited.has(current)) continue
    visited.add(current)
    for (const flow of flows.filter((item) => item.getAttribute('sourceRef') === current)) {
      const targetId = flow.getAttribute('targetRef') ?? ''
      const target = byId.get(targetId)
      if (!target) continue
      if (target.localName === 'userTask' || target.localName === 'endEvent') continue
      if (target.localName.endsWith('Gateway')) {
        let hasCondition = false
        for (const outgoing of flows.filter((item) => item.getAttribute('sourceRef') === targetId)) {
          for (const condition of children(outgoing, 'conditionExpression')) {
            hasCondition = true
            for (const variable of expressionVariables(condition.textContent ?? '')) {
              if (!result.has(variable.name)) result.set(variable.name, variable)
            }
          }
        }
        // Parallel/join gateways decide nothing: keep walking. Conditional ones depend on later tasks: stop.
        if (!hasCondition) queue.push(targetId)
        continue
      }
      queue.push(targetId)
    }
  }
  return Array.from(result.values())
}

/** Loads the diagram of the task's process and infers the variables the task has to set. Never throws. */
export async function inferTaskVariables(token: string, task: ProcessTask): Promise<SuggestedVariable[]> {
  try {
    const instance = await api.getInstance(token, task.processInstanceId)
    const versions = await api.listVersions(token, instance.processDefinitionKey)
    const sorted = [...versions].sort((a, b) => b.version - a.version)
    // The instance's own version is not exposed by the API: try the newest version first, then older ones.
    for (const version of sorted) {
      const { bpmnXml } = await api.getVersionXml(token, instance.processDefinitionKey, version.version)
      const found = inferVariablesFromBpmn(bpmnXml, task.name)
      if (found.length) return found
    }
  } catch {
    // The editor still works without suggestions.
  }
  return []
}

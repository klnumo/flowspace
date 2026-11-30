import { Plus, Trash2 } from 'lucide-react'
import { t } from './i18n'
import { newRow, type VariableRow, type VariableType } from './variableRows'

interface Props {
  rows: VariableRow[]
  onChange: (rows: VariableRow[]) => void
  loading?: boolean
  /** Show «Одобрить / Отклонить» shortcuts for the yes/no variables. */
  decisionButtons?: boolean
}

/** Replaces hand-written JSON: a name / type / value table plus approve / reject shortcuts. */
export default function VariablesEditor({ rows, onChange, loading = false, decisionButtons = false }: Props) {
  const update = (key: number, patch: Partial<VariableRow>) =>
    onChange(rows.map((row) => (row.key === key ? { ...row, ...patch } : row)))
  const booleanRows = rows.filter((row) => row.type === 'boolean' && row.name.trim())
  const decide = (value: 'true' | 'false') =>
    onChange(rows.map((row) => (row.type === 'boolean' && row.name.trim() ? { ...row, value } : row)))

  return (
    <div className="variables-editor">
      <div className="variables-title">{t('Результат задачи')}</div>
      {loading && <div className="form-note">{t('Определяем нужные переменные по схеме процесса…')}</div>}
      {decisionButtons && booleanRows.length > 0 && (
        <div className="decision-buttons">
          <button type="button" className="button button-primary button-small" onClick={() => decide('true')}>{t('Одобрить')}</button>
          <button type="button" className="button button-secondary button-small" onClick={() => decide('false')}>{t('Отклонить')}</button>
        </div>
      )}
      {rows.length === 0 && !loading && <div className="form-note">{t('Переменные не нужны: просто подтвердите выполнение или добавьте свои.')}</div>}
      {rows.map((row) => (
        <div className="variable-row" key={row.key}>
          <input
            aria-label={t('Имя переменной')}
            placeholder={t('Имя')}
            value={row.name}
            readOnly={row.required}
            onChange={(event) => update(row.key, { name: event.target.value })}
          />
          <select
            aria-label={t('Тип')}
            value={row.type}
            disabled={row.required}
            onChange={(event) => update(row.key, { type: event.target.value as VariableType, value: '' })}
          >
            <option value="string">{t('Строка')}</option>
            <option value="number">{t('Число')}</option>
            <option value="boolean">{t('Да/нет')}</option>
          </select>
          {row.type === 'boolean' ? (
            <select aria-label={t('Значение')} value={row.value} onChange={(event) => update(row.key, { value: event.target.value })}>
              <option value="">{t('Выберите значение')}</option>
              <option value="true">{t('Да')}</option>
              <option value="false">{t('Нет')}</option>
            </select>
          ) : (
            <input
              aria-label={t('Значение')}
              placeholder={t('Значение')}
              type={row.type === 'number' ? 'number' : 'text'}
              step={row.type === 'number' ? 'any' : undefined}
              value={row.value}
              onChange={(event) => update(row.key, { value: event.target.value })}
            />
          )}
          <button
            type="button"
            className="icon-button"
            aria-label={t('Удалить переменную')}
            disabled={row.required}
            onClick={() => onChange(rows.filter((item) => item.key !== row.key))}
          ><Trash2 size={15} /></button>
        </div>
      ))}
      <button type="button" className="button button-secondary button-small" onClick={() => onChange([...rows, newRow()])}><Plus size={14} />{t('Добавить переменную')}</button>
    </div>
  )
}

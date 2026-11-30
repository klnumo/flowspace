import { Zap } from 'lucide-react'
import type { ServiceStep } from './flowableModdle'
import { t } from './i18n'

/** Settings of the selected service task: the platform's automatic steps. */
export default function AutoStepPanel({ step, onChange }: {
  step: ServiceStep | null
  onChange: (change: Partial<Omit<ServiceStep, 'id'>>) => void
}) {
  return (
    <div className="assignment-panel">
      <div className="form-section-title"><div><h3><Zap size={16} />{t('Автошаг')}</h3><p>{step ? t('Выбрана сервисная задача «{name}»', { name: step.name || step.id }) : t('Выберите сервисную задачу на схеме: проверка, уведомление или PDF-документ выполняются без участия человека.')}</p></div></div>
      {step && (
        <div className="form-grid assignment-grid">
          <label className="field"><span>{t('Действие')} <em>autoAction</em></span>
            <select value={step.action} onChange={(event) => onChange({ action: event.target.value })}>
              <option value="">{t('Выберите действие…')}</option>
              <option value="check">{t('Проверить, что поля заполнены')}</option>
              <option value="notify">{t('Отправить уведомление')}</option>
              <option value="document">{t('Сформировать PDF-документ')}</option>
            </select>
            {!step.action && <small className="field-error" role="alert">{t('Без действия процесс нельзя опубликовать.')}</small>}
          </label>
          {step.action === 'check' && <>
            <label className="field"><span>{t('Обязательные переменные')} <em>autoRequired</em></span><input value={step.required} onChange={(event) => onChange({ required: event.target.value })} placeholder="place,fullName" /><small>{t('Идентификаторы полей через запятую')}</small></label>
            <label className="field"><span>{t('Переменная результата')} <em>autoResultVariable</em></span><input value={step.resultVariable} onChange={(event) => onChange({ resultVariable: event.target.value })} placeholder="checkPassed" /><small>{t('true или false; используйте в условии шлюза')}</small></label>
          </>}
          {step.action === 'notify' && <>
            <label className="field"><span>{t('Получатель')} <em>autoRecipient</em></span><input value={step.recipient} onChange={(event) => onChange({ recipient: event.target.value })} placeholder="initiator / group:methodists" /><small>{t('initiator — кто запустил процесс; group:имя — группа')}</small></label>
            <label className="field"><span>{t('Заголовок')} <em>autoTitle</em></span><input value={step.title} maxLength={200} onChange={(event) => onChange({ title: event.target.value })} /></label>
            <label className="field"><span>{t('Текст')} <em>autoMessage</em></span><input value={step.message} maxLength={1000} onChange={(event) => onChange({ message: event.target.value })} placeholder={t('Можно вставлять переменные: {place}')} /></label>
          </>}
          {step.action === 'document' && (
            <label className="field"><span>{t('Шаблон документа')} <em>autoDocument</em></span>
              <select value={step.document || 'summary'} onChange={(event) => onChange({ document: event.target.value })}>
                <option value="summary">{t('Итог процесса (все переменные)')}</option>
                <option value="studyCertificate">{t('Справка об обучении')}</option>
              </select>
              <small>{t('PDF прикрепляется к экземпляру, инициатор получает уведомление.')}</small>
            </label>
          )}
        </div>
      )}
    </div>
  )
}

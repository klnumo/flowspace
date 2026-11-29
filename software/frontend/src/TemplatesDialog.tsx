import { FileCode2, X } from 'lucide-react'
import { t } from './i18n'
import { bpmnTemplates, type BpmnTemplate } from './templates'
import './templates.css'

interface TemplatesDialogProps {
  onClose: () => void
  onOpen: (template: BpmnTemplate) => void
}

export default function TemplatesDialog({ onClose, onOpen }: TemplatesDialogProps) {
  return (
    <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}>
      <section className="modal templates-modal" role="dialog" aria-modal="true" aria-labelledby="templates-title">
        <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={onClose}><X size={18} /></button>
        <div className="modal-icon"><FileCode2 size={21} /></div>
        <h2 id="templates-title">{t('Шаблоны процессов')}</h2>
        <p className="modal-description">{t('Откройте готовую схему в редакторе, затем проверьте роли и сроки и опубликуйте процесс.')}</p>
        <div className="template-list">
          {bpmnTemplates.map((template) => (
            <article className="template-card" key={template.key}>
              <div>
                <strong>{template.title}</strong>
                <p>{template.description}</p>
                <ul>{template.facts.map((fact) => <li key={fact}>{fact}</li>)}</ul>
              </div>
              <button className="button button-primary button-small" onClick={() => onOpen(template)}>{t('Открыть в редакторе')}</button>
            </article>
          ))}
        </div>
      </section>
    </div>
  )
}

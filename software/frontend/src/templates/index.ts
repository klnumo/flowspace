import vacationRequest from './vacationRequest.bpmn?raw'
import procurementRequest from './procurementRequest.bpmn?raw'
import documentApproval from './documentApproval.bpmn?raw'
import businessTrip from './businessTrip.bpmn?raw'
import studyCertificate from './studyCertificate.bpmn?raw'
import { t } from '../i18n'

export interface BpmnTemplate {
  key: string
  title: string
  description: string
  /** Short facts shown on the card: who does what and the deadlines. */
  facts: string[]
  xml: string
}

/**
 * Ready-to-open BPMN 2.0 templates. Roles are Keycloak groups (candidateGroups); deadlines are ISO durations.
 * The texts of the cards are getters, so they follow the interface language; the XML is never translated.
 */
export const bpmnTemplates: BpmnTemplate[] = [
  {
    key: 'vacationRequest',
    get title() { return t('Заявка на отпуск') },
    get description() { return t('Сотрудник оформляет заявку, руководитель согласует, кадры оформляют отпуск.') },
    get facts() {
      return [t('Группа managers согласует за 2 дня'), t('Группа reviewers оформляет за 3 дня'), t('Ветка «Нет» завершает процесс')]
    },
    xml: vacationRequest,
  },
  {
    key: 'procurementRequest',
    get title() { return t('Закупка') },
    get description() { return t('Заявка на закупку с согласованием руководителя, проверкой бюджета и заказом у поставщика.') },
    get facts() {
      return [t('Согласование руководителем за 2 дня'), t('Проверка бюджета за 3 дня'), t('Заказ у поставщика за 5 дней')]
    },
    xml: procurementRequest,
  },
  {
    key: 'documentApproval',
    get title() { return t('Согласование документа') },
    get description() { return t('Документ рассматривается, при замечаниях возвращается автору на доработку, после согласования утверждается.') },
    get facts() {
      return [t('Рассмотрение группой reviewers за 3 дня'), t('Ветка «Доработать» возвращает автору'), t('Утверждение группой managers за 2 дня')]
    },
    xml: documentApproval,
  },
  {
    key: 'businessTrip',
    get title() { return t('Командировка') },
    get description() { return t('Заявка на командировку, согласование, бронирование и авансовый отчёт после поездки.') },
    get facts() {
      return [t('Согласование руководителем за 2 дня'), t('Бронирование за 3 дня'), t('Авансовый отчёт в течение 7 дней')]
    },
    xml: businessTrip,
  },
  {
    key: 'studyCertificate',
    get title() { return t('Справка об обучении') },
    get description() { return t('Студент подаёт заявку, методист и декан утверждают её, справка в PDF формируется автоматически.') },
    get facts() {
      return [t('Группы methodists и deans утверждают по очереди, на каждый шаг 1 день'), t('Просроченная задача эскалируется через 4 часа'), t('Студент получает PDF-справку или уведомление об отказе')]
    },
    xml: studyCertificate,
  },
]

import type { NotificationType } from './platformApi'

// Russian translation keys, passed to t() during rendering.
export const notificationLabels: Record<NotificationType, string> = {
  TASK_ASSIGNED: 'Вам назначена задача',
  TASK_AVAILABLE: 'Новая задача для вашей группы',
  TASK_OVERDUE: 'Задача просрочена',
  TASK_ESCALATED: 'Эскалация просроченной задачи',
  TASK_DELEGATED: 'Вам делегировали задачу',
  TASK_RETURNED: 'Делегированную задачу вернули',
  COMMENT_ADDED: 'Новый комментарий',
  PROCESS_MESSAGE: 'Сообщение процесса',
  DOCUMENT_READY: 'Документ готов',
}

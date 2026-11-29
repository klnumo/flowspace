import { t } from './i18n'

/** bpmn-js source strings mapped to the translation keys of the app. */
const BPMN_LABELS: Record<string, string> = {
  // palette
  'Activate hand tool': 'Включить инструмент «Рука»',
  'Activate lasso tool': 'Включить инструмент «Лассо»',
  'Activate create/remove space tool': 'Включить инструмент добавления и удаления пространства',
  'Activate global connect tool': 'Включить инструмент соединения элементов',
  'Create start event': 'Создать начальное событие',
  'Create intermediate/boundary event': 'Создать промежуточное или граничное событие',
  'Create end event': 'Создать конечное событие',
  'Create gateway': 'Создать шлюз',
  'Create task': 'Создать задачу',
  'Create user task': 'Создать пользовательскую задачу',
  'Create service task': 'Создать сервисную задачу',
  'Create timer event': 'Создать событие-таймер',
  'Create data object reference': 'Создать ссылку на объект данных',
  'Create data store reference': 'Создать ссылку на хранилище данных',
  'Create expanded sub-process': 'Создать развёрнутый подпроцесс',
  'Create pool/participant': 'Создать пул или участника',
  'Create group': 'Создать группу',
  // context pad
  'Delete': 'Удалить',
  'Add lane above': 'Добавить дорожку сверху',
  'Add lane below': 'Добавить дорожку снизу',
  'Divide into two lanes': 'Разделить на две дорожки',
  'Divide into three lanes': 'Разделить на три дорожки',
  'Append end event': 'Добавить конечное событие',
  'Append gateway': 'Добавить шлюз',
  'Append task': 'Добавить задачу',
  'Append intermediate/boundary event': 'Добавить промежуточное или граничное событие',
  'Append receive task': 'Добавить задачу получения',
  'Append message intermediate catch event': 'Добавить промежуточное событие получения сообщения',
  'Append timer intermediate catch event': 'Добавить промежуточное событие-таймер',
  'Append conditional intermediate catch event': 'Добавить промежуточное событие по условию',
  'Append signal intermediate catch event': 'Добавить промежуточное событие получения сигнала',
  'Append compensation activity': 'Добавить действие компенсации',
  'Add text annotation': 'Добавить текстовую аннотацию',
  'Connect to other element': 'Соединить с другим элементом',
  'Connect using association': 'Соединить ассоциацией',
  'Connect using data input association': 'Соединить ассоциацией входных данных',
  'Change element': 'Изменить тип элемента',
  'Align elements': 'Выровнять элементы',
  'Align elements left': 'Выровнять элементы по левому краю',
  'Align elements center': 'Выровнять элементы по центру',
  'Align elements right': 'Выровнять элементы по правому краю',
  'Align elements top': 'Выровнять элементы по верхнему краю',
  'Align elements middle': 'Выровнять элементы по середине',
  'Align elements bottom': 'Выровнять элементы по нижнему краю',
  'Distribute elements horizontally': 'Распределить элементы по горизонтали',
  'Distribute elements vertically': 'Распределить элементы по вертикали',
  // markers, messages, search
  'Parallel multi-instance': 'Параллельное многоэкземплярное выполнение',
  'Sequential multi-instance': 'Последовательное многоэкземплярное выполнение',
  'Loop': 'Цикл',
  'Collection': 'Коллекция',
  'Participant multiplicity': 'Множественный участник',
  'Toggle non-interrupting': 'Переключить прерывающее / непрерывающее',
  'Search in diagram': 'Поиск по диаграмме',
  'Open {element}': 'Открыть: {element}',
  'flow elements must be children of pools/participants': 'Элементы потока должны находиться внутри пулов (участников)',
  'Data object must be placed within a pool/participant.': 'Объект данных должен находиться внутри пула (участника).',
  // replace menu: flows, activities, gateways, data, participants
  'Sequence flow': 'Поток управления',
  'Default flow': 'Поток по умолчанию',
  'Conditional flow': 'Условный поток',
  'Task': 'Задача',
  'User task': 'Пользовательская задача',
  'Service task': 'Сервисная задача',
  'Send task': 'Задача отправки',
  'Receive task': 'Задача получения',
  'Manual task': 'Ручная задача',
  'Business rule task': 'Задача бизнес-правила',
  'Script task': 'Задача-сценарий',
  'Call activity': 'Вызываемое действие',
  'Transaction': 'Транзакция',
  'Event sub-process': 'Событийный подпроцесс',
  'Sub-process': 'Подпроцесс',
  'Sub-process (collapsed)': 'Подпроцесс (свёрнутый)',
  'Sub-process (expanded)': 'Подпроцесс (развёрнутый)',
  'Ad-hoc sub-process': 'Произвольный (ad-hoc) подпроцесс',
  'Ad-hoc sub-process (collapsed)': 'Произвольный (ad-hoc) подпроцесс (свёрнутый)',
  'Ad-hoc sub-process (expanded)': 'Произвольный (ad-hoc) подпроцесс (развёрнутый)',
  'Exclusive gateway': 'Исключающий шлюз',
  'Parallel gateway': 'Параллельный шлюз',
  'Inclusive gateway': 'Включающий шлюз',
  'Complex gateway': 'Комплексный шлюз',
  'Event-based gateway': 'Событийный шлюз',
  'Event based instantiating Gateway': 'Событийный шлюз, запускающий процесс',
  'Parallel Event based instantiating Gateway': 'Параллельный событийный шлюз, запускающий процесс',
  'Data store reference': 'Ссылка на хранилище данных',
  'Data object reference': 'Ссылка на объект данных',
  'Expanded pool/participant': 'Развёрнутый пул (участник)',
  'Empty pool/participant': 'Пустой пул (участник)',
  'Empty pool/participant (removes content)': 'Пустой пул (участник), содержимое будет удалено',
  // replace menu: events
  'Start event': 'Начальное событие',
  'Intermediate throw event': 'Промежуточное генерирующее событие',
  'Boundary event': 'Граничное событие',
  'End event': 'Конечное событие',
  'Message start event': 'Начальное событие: сообщение',
  'Timer start event': 'Начальное событие: таймер',
  'Conditional start event': 'Начальное событие: условие',
  'Signal start event': 'Начальное событие: сигнал',
  'Error start event': 'Начальное событие: ошибка',
  'Escalation start event': 'Начальное событие: эскалация',
  'Compensation start event': 'Начальное событие: компенсация',
  'Message start event (non-interrupting)': 'Начальное событие: сообщение (непрерывающее)',
  'Timer start event (non-interrupting)': 'Начальное событие: таймер (непрерывающее)',
  'Conditional start event (non-interrupting)': 'Начальное событие: условие (непрерывающее)',
  'Signal start event (non-interrupting)': 'Начальное событие: сигнал (непрерывающее)',
  'Escalation start event (non-interrupting)': 'Начальное событие: эскалация (непрерывающее)',
  'Message intermediate catch event': 'Промежуточное событие: получение сообщения',
  'Message intermediate throw event': 'Промежуточное событие: отправка сообщения',
  'Timer intermediate catch event': 'Промежуточное событие: таймер',
  'Escalation intermediate throw event': 'Промежуточное событие: генерация эскалации',
  'Conditional intermediate catch event': 'Промежуточное событие: условие',
  'Link intermediate catch event': 'Промежуточное событие: приём ссылки',
  'Link intermediate throw event': 'Промежуточное событие: переход по ссылке',
  'Compensation intermediate throw event': 'Промежуточное событие: запуск компенсации',
  'Signal intermediate catch event': 'Промежуточное событие: получение сигнала',
  'Signal intermediate throw event': 'Промежуточное событие: отправка сигнала',
  'Message boundary event': 'Граничное событие: сообщение',
  'Timer boundary event': 'Граничное событие: таймер',
  'Escalation boundary event': 'Граничное событие: эскалация',
  'Conditional boundary event': 'Граничное событие: условие',
  'Error boundary event': 'Граничное событие: ошибка',
  'Cancel boundary event': 'Граничное событие: отмена',
  'Signal boundary event': 'Граничное событие: сигнал',
  'Compensation boundary event': 'Граничное событие: компенсация',
  'Message boundary event (non-interrupting)': 'Граничное событие: сообщение (непрерывающее)',
  'Timer boundary event (non-interrupting)': 'Граничное событие: таймер (непрерывающее)',
  'Escalation boundary event (non-interrupting)': 'Граничное событие: эскалация (непрерывающее)',
  'Conditional boundary event (non-interrupting)': 'Граничное событие: условие (непрерывающее)',
  'Signal boundary event (non-interrupting)': 'Граничное событие: сигнал (непрерывающее)',
  'Message end event': 'Конечное событие: сообщение',
  'Escalation end event': 'Конечное событие: эскалация',
  'Error end event': 'Конечное событие: ошибка',
  'Cancel end event': 'Конечное событие: отмена',
  'Compensation end event': 'Конечное событие: компенсация',
  'Signal end event': 'Конечное событие: сигнал',
  'Terminate end event': 'Конечное событие: прерывание процесса',
}

/** Replacement for the `translate` service of bpmn-js; unknown strings stay in English. */
function translate(template: string, replacements?: Record<string, string>): string {
  if (Object.hasOwn(BPMN_LABELS, template)) return t(BPMN_LABELS[template], replacements)
  return template.replace(/\{([^}]+)\}/g, (match, key: string) => replacements?.[key] ?? match)
}

export const translateModule = {
  translate: ['value', translate],
}

interface PaletteAction {
  click: (event: Event) => void
  dragstart: (event: Event) => void
}

interface PaletteEntry {
  group: string
  className: string
  title: string
  action: PaletteAction
}

interface PaletteEntries {
  [id: string]: PaletteEntry | { group: string; separator: true } | undefined
}

interface PaletteService {
  registerProvider(priority: number, provider: RestrictedPaletteProvider): void
}

interface CreateService {
  start(event: Event, shape: unknown): void
}

interface ElementFactory {
  createShape(attributes: { type: string; eventDefinitionType?: string }): unknown
}

type Translate = (text: string) => string

class RestrictedPaletteProvider {
  static $inject = ['palette', 'create', 'elementFactory', 'translate']

  private readonly create: CreateService
  private readonly elementFactory: ElementFactory
  private readonly translate: Translate

  constructor(
    palette: PaletteService,
    create: CreateService,
    elementFactory: ElementFactory,
    translate: Translate,
  ) {
    this.create = create
    this.elementFactory = elementFactory
    this.translate = translate
    palette.registerProvider(500, this)
  }

  getPaletteEntries() {
    return (entries: PaletteEntries) => {
      delete entries['create.intermediate-event']
      delete entries['create.data-object']
      delete entries['create.data-store']
      delete entries['create.subprocess-expanded']
      delete entries['create.participant-expanded']
      delete entries['create.group']
      entries['create.task'] = this.createEntry('bpmn:UserTask', 'Create user task', 'bpmn-icon-user-task')
      entries['create.service-task'] = this.createEntry(
        'bpmn:ServiceTask',
        'Create service task',
        'bpmn-icon-service',
      )
      entries['create.timer-event'] = this.createEntry(
        'bpmn:IntermediateCatchEvent',
        'Create timer event',
        'bpmn-icon-intermediate-event-catch-timer',
        'event',
        'bpmn:TimerEventDefinition',
      )
      return entries
    }
  }

  private createEntry(
    type: string,
    label: string,
    className: string,
    group = 'activity',
    eventDefinitionType?: string,
  ): PaletteEntry {
    const shape = this.elementFactory.createShape({ type, eventDefinitionType })
    const start = (event: Event) => this.create.start(event, shape)
    return {
      group,
      className,
      title: this.translate(label),
      action: { click: start, dragstart: start },
    }
  }
}

export const restrictedPaletteModule = {
  __init__: ['restrictedPaletteProvider'],
  restrictedPaletteProvider: ['type', RestrictedPaletteProvider],
}

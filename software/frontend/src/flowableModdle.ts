// Minimal Flowable extension so bpmn-js reads/writes flowable:* attributes of user tasks.
export const flowableModdle = {
  name: 'Flowable',
  uri: 'http://flowable.org/bpmn',
  prefix: 'flowable',
  xml: { tagAlias: 'lowerCase' },
  types: [
    {
      name: 'FlowableUserTask',
      extends: ['bpmn:UserTask'],
      properties: [
        { name: 'assignee', isAttr: true, type: 'String' },
        { name: 'candidateGroups', isAttr: true, type: 'String' },
        { name: 'candidateUsers', isAttr: true, type: 'String' },
        { name: 'dueDate', isAttr: true, type: 'String' },
        { name: 'escalateAfter', isAttr: true, type: 'String' },
        { name: 'escalationGroup', isAttr: true, type: 'String' },
        { name: 'escalationUser', isAttr: true, type: 'String' },
      ],
    },
    {
      // Automatic steps of the platform; see the backend's AutoStep.
      name: 'FlowableServiceTask',
      extends: ['bpmn:ServiceTask'],
      properties: [
        { name: 'delegateExpression', isAttr: true, type: 'String' },
        { name: 'autoAction', isAttr: true, type: 'String' },
        { name: 'autoRequired', isAttr: true, type: 'String' },
        { name: 'autoResultVariable', isAttr: true, type: 'String' },
        { name: 'autoRecipient', isAttr: true, type: 'String' },
        { name: 'autoTitle', isAttr: true, type: 'String' },
        { name: 'autoMessage', isAttr: true, type: 'String' },
        { name: 'autoDocument', isAttr: true, type: 'String' },
      ],
    },
    {
      name: 'FlowableStartEvent',
      extends: ['bpmn:StartEvent'],
      properties: [{ name: 'initiator', isAttr: true, type: 'String' }],
    },
  ],
}

const isoDuration = /^P(?=\d|T\d)(\d{1,4}D)?(T(?=\d)(\d{1,5}H)?(\d{1,5}M)?)?$/
const isoDate = /^(\d{4})-(\d{2})-(\d{2})(T([01]\d|2[0-3]):[0-5]\d(:[0-5]\d(\.\d{1,9})?)?(Z|[+-]\d{2}:\d{2})?)?$/

/** Empty or a non-negative ISO 8601 duration, as the escalation delay. */
export function isValidDelay(value: string): boolean {
  const text = value.trim()
  return !text || isoDuration.test(text)
}

/** Same rule as the backend: empty, an ISO 8601 duration, or a real ISO date / date-time. */
export function isValidDueDate(value: string): boolean {
  const text = value.trim()
  if (!text || isoDuration.test(text)) return true
  const match = isoDate.exec(text)
  if (!match) return false
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])]
  const date = new Date(Date.UTC(year, month - 1, day))
  return date.getUTCMonth() === month - 1 && date.getUTCDate() === day
}

export interface TaskAssignment {
  id: string
  name: string
  assignee: string
  candidateGroups: string
  candidateUsers: string
  dueDate: string
  escalateAfter: string
  escalationGroup: string
  escalationUser: string
}

/** The only service task implementation the backend accepts. */
export const AUTO_STEP_EXPRESSION = '${platformAutoStep}'

/** Attribute of the BPMN element for every editable field of an automatic step. */
export const SERVICE_STEP_ATTRIBUTES = {
  action: 'flowable:autoAction',
  required: 'flowable:autoRequired',
  resultVariable: 'flowable:autoResultVariable',
  recipient: 'flowable:autoRecipient',
  title: 'flowable:autoTitle',
  message: 'flowable:autoMessage',
  document: 'flowable:autoDocument',
} as const

export type ServiceStep = { id: string; name: string } & Record<keyof typeof SERVICE_STEP_ATTRIBUTES, string>

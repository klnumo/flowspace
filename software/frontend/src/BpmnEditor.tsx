import { forwardRef, useEffect, useImperativeHandle, useRef } from 'react'
import 'bpmn-js/dist/assets/diagram-js.css'
import 'bpmn-js/dist/assets/bpmn-js.css'
import 'bpmn-js/dist/assets/bpmn-font/css/bpmn.css'
import { restrictedPaletteModule, translateModule } from './RestrictedPaletteProvider'
import { AUTO_STEP_EXPRESSION, SERVICE_STEP_ATTRIBUTES, flowableModdle, type ServiceStep, type TaskAssignment } from './flowableModdle'
import { readFields, writeFields, type StoredField } from './formSchema'
import { t, useLang } from './i18n'

interface ModelerInstance {
  importXML(xml: string): Promise<{ warnings: Array<{ message?: string }> }>
  saveXML(options: { format: boolean }): Promise<{ xml?: string }>
  saveSVG(): Promise<{ svg: string }>
  destroy(): void
  on(event: string, callback: (event: any) => void): void
  get(service: string): any
  getDefinitions?(): any
}

export interface FormSnapshot {
  /** Opaque fingerprint of the element documentation, used to detect external changes. */
  documentation: string
  fields: StoredField[]
  error?: string
}

/** `import`: another diagram was loaded; `change`: an edit, undo or redo. */
export type DiagramChange = 'import' | 'change'

export interface BpmnEditorHandle {
  exportXml: () => Promise<string>
  exportSvg: () => Promise<string>
  importXml: (xml: string) => Promise<void>
  reset: () => Promise<void>
  updateSelectedTask: (props: Partial<Omit<TaskAssignment, 'id'>>) => void
  updateSelectedStep: (props: Partial<Omit<ServiceStep, 'id'>>) => void
  /** `taskId === null` means the start form of the process. Returns null if the element is not available. */
  readFormFields: (taskId: string | null) => FormSnapshot | null
  /** Writes through the command stack (undoable). Returns the new snapshot, or null if nothing could be written. */
  writeFormFields: (taskId: string | null, fields: StoredField[]) => FormSnapshot | null
  subscribeToChanges: (listener: (change: DiagramChange) => void) => () => void
}

interface BpmnEditorProps {
  onMessage: (message: string) => void
  onSelectTask?: (task: TaskAssignment | null) => void
  onSelectStep?: (step: ServiceStep | null) => void
}

function describeSelection(element: any): TaskAssignment | null {
  if (!element || element.type !== 'bpmn:UserTask') return null
  const bo = element.businessObject
  return {
    id: element.id,
    name: bo.name ?? '',
    assignee: bo.get('flowable:assignee') ?? '',
    candidateGroups: bo.get('flowable:candidateGroups') ?? '',
    candidateUsers: bo.get('flowable:candidateUsers') ?? '',
    dueDate: bo.get('flowable:dueDate') ?? '',
    escalateAfter: bo.get('flowable:escalateAfter') ?? '',
    escalationGroup: bo.get('flowable:escalationGroup') ?? '',
    escalationUser: bo.get('flowable:escalationUser') ?? '',
  }
}

function describeStep(element: any): ServiceStep | null {
  if (!element || element.type !== 'bpmn:ServiceTask') return null
  const bo = element.businessObject
  const values = Object.fromEntries(
    Object.entries(SERVICE_STEP_ATTRIBUTES).map(([field, attribute]) => [field, bo.get(attribute) ?? '']),
  ) as Record<keyof typeof SERVICE_STEP_ATTRIBUTES, string>
  return { id: element.id, name: bo.name ?? '', ...values }
}

// A user task, or the process the backend treats as main (the first participant's process in a collaboration).
function findFormOwner(modeler: ModelerInstance, taskId: string | null): { element: any; bo: any } | null {
  const registry = modeler.get('elementRegistry')
  if (taskId !== null) {
    const element = registry.get(taskId)
    return element?.type === 'bpmn:UserTask' ? { element, bo: element.businessObject } : null
  }
  const roots: any[] = modeler.getDefinitions?.()?.rootElements ?? []
  const collaboration = roots.find((root) => root.$type === 'bpmn:Collaboration')
  const bo = collaboration?.participants?.[0]?.processRef ?? roots.find((root) => root.$type === 'bpmn:Process')
  if (!bo) return null
  const element = registry.getAll().find(
    (item: any) => item.businessObject === bo || item.businessObject?.processRef === bo,
  )
  return element ? { element, bo } : null
}

function snapshotForm(bo: any): FormSnapshot {
  const texts: string[] = (bo.documentation ?? []).map((item: any) => item.text ?? '')
  return { documentation: JSON.stringify(texts), ...readFields(texts) }
}

const escapeAttribute = (value: string) =>
  value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;')

/** Element names use the interface language of the moment the diagram is created. */
const starterDiagram = () => `<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
  xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
  xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
  id="Definitions_Stage4" targetNamespace="http://bpmn.io/schema/bpmn">
  <bpmn:process id="approvalProcess" name="${escapeAttribute(t('Пример процесса согласования'))}" isExecutable="true">
    <bpmn:startEvent id="StartEvent_1" name="${escapeAttribute(t('Заявка создана'))}">
      <bpmn:outgoing>Flow_1</bpmn:outgoing>
    </bpmn:startEvent>
    <bpmn:userTask id="Task_Review" name="${escapeAttribute(t('Рассмотреть заявку'))}">
      <bpmn:incoming>Flow_1</bpmn:incoming>
      <bpmn:outgoing>Flow_2</bpmn:outgoing>
    </bpmn:userTask>
    <bpmn:endEvent id="EndEvent_1" name="${escapeAttribute(t('Завершено'))}">
      <bpmn:incoming>Flow_2</bpmn:incoming>
    </bpmn:endEvent>
    <bpmn:sequenceFlow id="Flow_1" sourceRef="StartEvent_1" targetRef="Task_Review" />
    <bpmn:sequenceFlow id="Flow_2" sourceRef="Task_Review" targetRef="EndEvent_1" />
  </bpmn:process>
  <bpmndi:BPMNDiagram id="BPMNDiagram_1">
    <bpmndi:BPMNPlane id="BPMNPlane_1" bpmnElement="approvalProcess">
      <bpmndi:BPMNShape id="StartEvent_1_di" bpmnElement="StartEvent_1">
        <dc:Bounds x="160" y="160" width="36" height="36" />
      </bpmndi:BPMNShape>
      <bpmndi:BPMNShape id="Task_Review_di" bpmnElement="Task_Review">
        <dc:Bounds x="280" y="138" width="120" height="80" />
      </bpmndi:BPMNShape>
      <bpmndi:BPMNShape id="EndEvent_1_di" bpmnElement="EndEvent_1">
        <dc:Bounds x="490" y="160" width="36" height="36" />
      </bpmndi:BPMNShape>
      <bpmndi:BPMNEdge id="Flow_1_di" bpmnElement="Flow_1">
        <di:waypoint x="196" y="178" />
        <di:waypoint x="280" y="178" />
      </bpmndi:BPMNEdge>
      <bpmndi:BPMNEdge id="Flow_2_di" bpmnElement="Flow_2">
        <di:waypoint x="400" y="178" />
        <di:waypoint x="490" y="178" />
      </bpmndi:BPMNEdge>
    </bpmndi:BPMNPlane>
  </bpmndi:BPMNDiagram>
</bpmn:definitions>`

/** Rebuilds the translated controls of an open editor; the diagram and the undo stack are not touched. */
function refreshTranslations(modeler: ModelerInstance) {
  // The palette caches its tool group for highlighting; the node is replaced by the rebuild.
  modeler.get('palette')._toolsContainer = undefined
  modeler.get('eventBus').fire('i18n.changed')
  modeler.get('popupMenu').close()
  const contextPad = modeler.get('contextPad')
  const selected: any[] = modeler.get('selection').get()
  if (selected.length && contextPad.isOpen()) contextPad.open(selected.length === 1 ? selected[0] : selected, true)
}

const BpmnEditor = forwardRef<BpmnEditorHandle, BpmnEditorProps>(function BpmnEditor(
  { onMessage, onSelectTask, onSelectStep },
  ref,
) {
  const hostRef = useRef<HTMLDivElement>(null)
  const modelerRef = useRef<ModelerInstance | null>(null)
  const onSelectTaskRef = useRef(onSelectTask)
  const onSelectStepRef = useRef(onSelectStep)
  const changeListenersRef = useRef(new Set<(change: DiagramChange) => void>())
  useEffect(() => {
    onSelectTaskRef.current = onSelectTask
    onSelectStepRef.current = onSelectStep
  }, [onSelectTask, onSelectStep])
  // A separate effect: the one creating the modeler must not depend on the language.
  const lang = useLang()
  useEffect(() => {
    if (modelerRef.current) refreshTranslations(modelerRef.current)
  }, [lang])

  useImperativeHandle(ref, () => ({
    async exportXml() {
      if (!modelerRef.current) throw new Error(t('Редактор BPMN ещё не готов.'))
      const { xml } = await modelerRef.current.saveXML({ format: true })
      if (!xml) throw new Error(t('Редактор не вернул BPMN XML.'))
      return xml
    },
    async exportSvg() {
      if (!modelerRef.current) throw new Error(t('Редактор BPMN ещё не готов.'))
      const { svg } = await modelerRef.current.saveSVG()
      return svg
    },
    updateSelectedTask(props) {
      const modeler = modelerRef.current
      if (!modeler) return
      const element = modeler.get('selection').get()[0]
      if (!element || element.type !== 'bpmn:UserTask') return
      const update: Record<string, string | undefined> = {}
      if (props.name !== undefined) update.name = props.name
      for (const key of ['assignee', 'candidateGroups', 'candidateUsers', 'dueDate', 'escalateAfter', 'escalationGroup', 'escalationUser'] as const) {
        const value = props[key]
        if (value !== undefined) update[`flowable:${key}`] = value.trim() || undefined
      }
      modeler.get('modeling').updateProperties(element, update)
      onSelectTaskRef.current?.(describeSelection(element))
    },
    updateSelectedStep(props) {
      const modeler = modelerRef.current
      if (!modeler) return
      const element = modeler.get('selection').get()[0]
      if (!element || element.type !== 'bpmn:ServiceTask') return
      const update: Record<string, string | undefined> = {}
      if (props.name !== undefined) update.name = props.name
      for (const [field, attribute] of Object.entries(SERVICE_STEP_ATTRIBUTES)) {
        const value = props[field as keyof typeof SERVICE_STEP_ATTRIBUTES]
        // Values are kept as typed (a title may end with a space while typing); an empty one is removed.
        if (value !== undefined) update[attribute] = value || undefined
      }
      if (props.action !== undefined) {
        update['flowable:delegateExpression'] = props.action ? AUTO_STEP_EXPRESSION : undefined
        // Settings of another action would only confuse a reader of the XML.
        for (const [field, attribute] of Object.entries(SERVICE_STEP_ATTRIBUTES)) {
          if (field !== 'action') update[attribute] = undefined
        }
      }
      modeler.get('modeling').updateProperties(element, update)
      onSelectStepRef.current?.(describeStep(element))
    },
    readFormFields(taskId) {
      const modeler = modelerRef.current
      const owner = modeler && findFormOwner(modeler, taskId)
      return owner ? snapshotForm(owner.bo) : null
    },
    writeFormFields(taskId, fields) {
      const modeler = modelerRef.current
      const owner = modeler && findFormOwner(modeler, taskId)
      if (!modeler || !owner) return null
      const { element, bo } = owner
      const current: any[] = bo.documentation ?? []
      const texts: string[] = current.map((item) => item.text ?? '')
      const entries = writeFields(texts, fields)
      if (JSON.stringify(entries.map((entry) => entry.text)) === JSON.stringify(texts)) return snapshotForm(bo)
      const documentation = entries.map(({ source, text }) => {
        const original = current[source]
        const attributes: Record<string, unknown> = { text }
        for (const key of ['id', 'textFormat']) {
          if (original && Object.hasOwn(original, key)) attributes[key] = original[key]
        }
        const item = modeler.get('moddle').create('bpmn:Documentation', attributes)
        item.$parent = bo
        return item
      })
      const modeling = modeler.get('modeling')
      if (element.businessObject === bo) modeling.updateProperties(element, { documentation })
      else modeling.updateModdleProperties(element, bo, { documentation })
      return snapshotForm(bo)
    },
    subscribeToChanges(listener) {
      const listeners = changeListenersRef.current
      listeners.add(listener)
      return () => {
        listeners.delete(listener)
      }
    },
    async importXml(xml) {
      if (!modelerRef.current) throw new Error(t('Редактор BPMN ещё не готов.'))
      const { warnings } = await modelerRef.current.importXML(xml)
      modelerRef.current.get('canvas').zoom('fit-viewport')
      onMessage(
        warnings.length
          ? t('Диаграмма загружена с предупреждениями: {count}. Проверьте её перед публикацией.', { count: warnings.length })
          : t('Диаграмма загружена.'),
      )
    },
    async reset() {
      if (!modelerRef.current) throw new Error(t('Редактор BPMN ещё не готов.'))
      await modelerRef.current.importXML(starterDiagram())
      modelerRef.current.get('canvas').zoom('fit-viewport')
    },
  }))

  useEffect(() => {
    let disposed = false
    let modeler: ModelerInstance | null = null
    void import('bpmn-js/lib/Modeler')
      .then(({ default: Modeler }) => {
        if (disposed || !hostRef.current) return
        const options = {
          container: hostRef.current,
          additionalModules: [translateModule, restrictedPaletteModule],
          moddleExtensions: { flowable: flowableModdle },
        }
        modeler = new Modeler(options)
        modelerRef.current = modeler
        modeler.on('selection.changed', ({ newSelection }: { newSelection: any[] }) => {
          const selected = newSelection.length === 1 ? newSelection[0] : null
          onSelectTaskRef.current?.(describeSelection(selected))
          onSelectStepRef.current?.(describeStep(selected))
        })
        const notifyChange = (change: DiagramChange) =>
          changeListenersRef.current.forEach((listener) => listener(change))
        modeler.on('import.done', () => {
          onSelectTaskRef.current?.(null)
          onSelectStepRef.current?.(null)
          notifyChange('import')
        })
        modeler.on('commandStack.changed', () => notifyChange('change'))
        return modeler.importXML(starterDiagram()).then(({ warnings }) => {
          if (disposed || !modeler) return
          modeler.get('canvas').zoom('fit-viewport')
          if (warnings.length) onMessage(t('В примере BPMN обнаружены предупреждения: {count}.', { count: warnings.length }))
        })
      })
      .catch(() => {
        if (!disposed) onMessage(t('Не удалось загрузить стартовую BPMN-диаграмму.'))
      })

    return () => {
      disposed = true
      modeler?.destroy()
      modelerRef.current = null
    }
  }, [onMessage])

  return <div className="bpmn-canvas" ref={hostRef} aria-label={t('Редактор BPMN')} />
})

export default BpmnEditor

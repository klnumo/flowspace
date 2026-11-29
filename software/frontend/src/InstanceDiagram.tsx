import { useEffect, useRef, useState } from 'react'
import { Maximize2, RefreshCw } from 'lucide-react'
import 'bpmn-js/dist/assets/diagram-js.css'
import 'bpmn-js/dist/assets/bpmn-js.css'
import './instance-diagram.css'
import { getInstanceDiagram, type InstanceDiagramData } from './instanceApi'
import { t } from './i18n'

interface ViewerInstance {
  importXML(xml: string): Promise<unknown>
  destroy(): void
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  get(service: string): any
}

interface LoadResult {
  key: string
  data?: InstanceDiagramData
  currentSteps?: string[]
  /** Russian source text or a server message; translated at render time. */
  error?: string
}

interface InstanceDiagramProps {
  token: string
  instanceId: string
}

function fitViewport(viewer: ViewerInstance) {
  viewer.get('canvas').zoom('fit-viewport', 'auto')
}

/** Adds highlight markers and returns the names of the steps the process is currently at. */
function highlight(viewer: ViewerInstance, data: InstanceDiagramData): string[] {
  const canvas = viewer.get('canvas')
  const registry = viewer.get('elementRegistry')
  const mark = (ids: string[], marker: string) => {
    for (const id of ids) {
      if (registry.get(id)) canvas.addMarker(id, marker)
    }
  }
  mark(data.completedActivityIds, 'instance-done')
  mark(data.completedFlowIds, 'instance-flow-done')
  mark(data.activeActivityIds, 'instance-active')
  return data.activeActivityIds.map((id) => registry.get(id)?.businessObject?.name || id)
}

export default function InstanceDiagram({ token, instanceId }: InstanceDiagramProps) {
  const hostRef = useRef<HTMLDivElement>(null)
  const viewerRef = useRef<ViewerInstance | null>(null)
  const [reload, setReload] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)
  const key = `${instanceId}:${reload}`
  // A result that belongs to a previous instance or refresh means we are still loading.
  const current = result?.key === key ? result : null

  useEffect(() => {
    const abort = new AbortController()
    const created: { viewer?: ViewerInstance } = {}
    const dispose = () => {
      created.viewer?.destroy()
      created.viewer = undefined
      viewerRef.current = null
    }

    const load = async () => {
      const [data, { default: NavigatedViewer }] = await Promise.all([
        getInstanceDiagram(token, instanceId, abort.signal),
        import('bpmn-js/lib/NavigatedViewer'),
      ])
      if (abort.signal.aborted || !hostRef.current) return
      const viewer = new NavigatedViewer({ container: hostRef.current }) as unknown as ViewerInstance
      created.viewer = viewer
      try {
        await viewer.importXML(data.bpmnXml)
      } catch {
        throw new Error('Не удалось отобразить схему: в BPMN нет графической разметки или XML повреждён.')
      }
      if (abort.signal.aborted) return
      viewerRef.current = viewer
      fitViewport(viewer)
      setResult({ key, data, currentSteps: highlight(viewer, data) })
    }

    load().catch((reason: unknown) => {
      if (abort.signal.aborted) return
      dispose()
      setResult({ key, error: reason instanceof Error ? reason.message : 'Не удалось загрузить схему процесса.' })
    })

    return () => {
      abort.abort()
      dispose()
    }
  }, [token, instanceId, key])

  const data = current?.data

  return (
    <section className="instance-diagram" aria-label={t('Схема экземпляра процесса')}>
      <header className="instance-diagram-header">
        <div>
          <h3>{t('Ход процесса')}</h3>
          <p aria-live="polite">
            {!current && t('Загружаем схему…')}
            {current?.error && t('Схема недоступна')}
            {data && (
              <>
                {t('Версия {version}', { version: data.version })}
                {' · '}
                {data.status === 'COMPLETED'
                  ? t('процесс завершён')
                  : current.currentSteps?.length
                    ? t('сейчас: {steps}', { steps: current.currentSteps.join(', ') })
                    : t('процесс выполняется')}
              </>
            )}
          </p>
        </div>
        <div className="instance-diagram-actions">
          <button type="button" className="button button-secondary button-small" disabled={!data} onClick={() => { if (viewerRef.current) fitViewport(viewerRef.current) }}>
            <Maximize2 size={14} />{t('По размеру')}
          </button>
          <button type="button" className="button button-secondary button-small" disabled={!current} onClick={() => setReload((value) => value + 1)}>
            <RefreshCw size={14} />{t('Обновить')}
          </button>
        </div>
      </header>
      <div className="instance-diagram-stage">
        <div className="instance-diagram-canvas" ref={hostRef} />
        {!current && <div className="instance-diagram-overlay" role="status"><span className="instance-diagram-spinner" />{t('Загружаем схему…')}</div>}
        {current?.error && <div className="instance-diagram-overlay instance-diagram-error" role="alert">{t(current.error)}</div>}
      </div>
      <ul className="instance-diagram-legend" aria-label={t('Обозначения')}>
        <li><i className="legend-active" />{t('Выполняется сейчас')}</li>
        <li><i className="legend-done" />{t('Пройденный шаг')}</li>
        <li><i className="legend-flow" />{t('Пройденный переход')}</li>
        <li><i className="legend-pending" />{t('Не пройдено')}</li>
      </ul>
    </section>
  )
}

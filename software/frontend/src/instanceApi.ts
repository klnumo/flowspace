import { request, type ProcessInstance } from './api'

export interface InstanceDiagramData {
  instanceId: string
  processDefinitionKey: string
  version: number
  status: ProcessInstance['status']
  bpmnXml: string
  activeActivityIds: string[]
  completedActivityIds: string[]
  completedFlowIds: string[]
}

export function getInstanceDiagram(token: string, instanceId: string, signal?: AbortSignal) {
  return request<InstanceDiagramData>(
    token,
    `/api/v1/process-instances/${encodeURIComponent(instanceId)}/diagram`,
    { signal },
  )
}

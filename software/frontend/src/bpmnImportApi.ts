import { request } from './api'

export interface BpmnImportResult {
  /** Normalized Flowable BPMN 2.0 XML, ready for the editor. */
  bpmnXml: string
  /** Human-readable notes about every change made during the import. */
  warnings: string[]
}

/** Sends a Camunda/Bizagi/Flowable BPMN file to the backend for normalization. Nothing is deployed. */
export function importBpmnXml(token: string, xml: string): Promise<BpmnImportResult> {
  return request<BpmnImportResult>(token, '/api/v1/bpmn-imports', {
    method: 'POST',
    body: xml,
    headers: { 'Content-Type': 'application/xml' },
  })
}

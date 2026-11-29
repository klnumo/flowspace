import { request, type ProcessDraft } from './api'

export interface RefineTurn {
  role: 'user' | 'assistant'
  content: string
}

export interface RefineRequest {
  bpmnXml: string
  instruction: string
  history?: RefineTurn[]
}

/** Limits mirror ProcessRefineRequest on the backend. */
export const MAX_INSTRUCTION_LENGTH = 4000
export const MAX_HISTORY_TURNS = 20

export const refineProcessDraft = (token: string, body: RefineRequest) =>
  request<ProcessDraft>(token, '/api/v1/ai/process-drafts/refine', {
    method: 'POST',
    body: JSON.stringify(body),
  })

declare module 'bpmn-js/lib/Modeler' {
  interface ImportResult {
    warnings: Array<{ message?: string }>
  }

  class Modeler {
    constructor(options: Record<string, unknown>)
    importXML(xml: string): Promise<ImportResult>
    saveXML(options: { format: boolean }): Promise<{ xml?: string }>
    saveSVG(): Promise<{ svg: string }>
    destroy(): void
    on(event: string, callback: (event: any) => void): void
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    get(service: string): any
  }

  export default Modeler
}

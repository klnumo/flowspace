// Client-side diagram export: SVG (from bpmn-js), PNG (canvas) and a one-page PDF (JPEG embedded in a minimal PDF).

import { t } from './i18n'

const MAX_SIDE = 16_000
const MAX_AREA = 100_000_000

function saveBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

function svgSize(svg: string): { width: number; height: number } {
  const doc = new DOMParser().parseFromString(svg, 'image/svg+xml')
  const root = doc.documentElement
  const width = parseFloat(root.getAttribute('width') ?? '')
  const height = parseFloat(root.getAttribute('height') ?? '')
  if (width > 0 && height > 0) return { width, height }
  const box = (root.getAttribute('viewBox') ?? '').split(/\s+/).map(Number)
  if (box.length === 4 && box[2] > 0 && box[3] > 0) return { width: box[2], height: box[3] }
  throw new Error(t('Не удалось определить размер диаграммы.'))
}

async function rasterize(svg: string, scale: number, mime: 'image/png' | 'image/jpeg'): Promise<{ blob: Blob; width: number; height: number }> {
  const { width, height } = svgSize(svg)
  const url = URL.createObjectURL(new Blob([svg], { type: 'image/svg+xml;charset=utf-8' }))
  try {
    const image = new Image()
    image.width = width
    image.height = height
    await new Promise<void>((resolve, reject) => {
      image.onload = () => resolve()
      image.onerror = () => reject(new Error(t('Не удалось отрисовать диаграмму.')))
      image.src = url
    })
    const canvas = document.createElement('canvas')
    // Browsers limit canvas size: shrink very large diagrams instead of failing.
    const safeScale = Math.min(scale, MAX_SIDE / width, MAX_SIDE / height, Math.sqrt(MAX_AREA / (width * height)))
    canvas.width = Math.ceil(width * safeScale)
    canvas.height = Math.ceil(height * safeScale)
    const context = canvas.getContext('2d')
    if (!context) throw new Error(t('Canvas недоступен.'))
    context.fillStyle = '#ffffff'
    context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(image, 0, 0, canvas.width, canvas.height)
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, mime, 0.92))
    if (!blob) throw new Error(t('Не удалось создать изображение. Для очень большой схемы используйте экспорт в SVG.'))
    return { blob, width: canvas.width, height: canvas.height }
  } finally {
    URL.revokeObjectURL(url)
  }
}

export function downloadSvg(svg: string, name: string) {
  saveBlob(new Blob([svg], { type: 'image/svg+xml' }), `${name}.svg`)
}

export async function downloadPng(svg: string, name: string) {
  saveBlob((await rasterize(svg, 2, 'image/png')).blob, `${name}.png`)
}

export async function buildPdf(svg: string): Promise<Blob> {
  const { blob, width, height } = await rasterize(svg, 2, 'image/jpeg')
  const jpeg = new Uint8Array(await blob.arrayBuffer())
  // Page in points: fit the image into A4 landscape/portrait, keeping aspect ratio.
  const landscape = width >= height
  const pageW = landscape ? 842 : 595
  const pageH = landscape ? 595 : 842
  const margin = 28
  const ratio = Math.min((pageW - 2 * margin) / width, (pageH - 2 * margin) / height)
  const drawW = width * ratio
  const drawH = height * ratio
  const x = (pageW - drawW) / 2
  const y = (pageH - drawH) / 2
  const encoder = new TextEncoder()
  const parts: Uint8Array[] = []
  const offsets: number[] = []
  let length = 0
  const push = (chunk: Uint8Array | string) => {
    const bytes = typeof chunk === 'string' ? encoder.encode(chunk) : chunk
    parts.push(bytes)
    length += bytes.length
  }
  const object = (id: number, body: string | Uint8Array[]) => {
    offsets[id] = length
    push(`${id} 0 obj\n`)
    if (typeof body === 'string') push(body)
    else body.forEach(push)
    push('\nendobj\n')
  }
  push('%PDF-1.4\n')
  object(1, '<< /Type /Catalog /Pages 2 0 R >>')
  object(2, '<< /Type /Pages /Kids [3 0 R] /Count 1 >>')
  object(3, `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pageW} ${pageH}] /Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>`)
  object(4, [
    encoder.encode(`<< /Type /XObject /Subtype /Image /Width ${width} /Height ${height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.length} >>\nstream\n`),
    jpeg,
    encoder.encode('\nendstream'),
  ])
  const content = `q ${drawW.toFixed(2)} 0 0 ${drawH.toFixed(2)} ${x.toFixed(2)} ${y.toFixed(2)} cm /Im0 Do Q`
  object(5, `<< /Length ${content.length} >>\nstream\n${content}\nendstream`)
  const xref = length
  push(`xref\n0 6\n0000000000 65535 f \n${[1, 2, 3, 4, 5].map((id) => `${String(offsets[id]).padStart(10, '0')} 00000 n \n`).join('')}`)
  push(`trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`)
  return new Blob(parts as BlobPart[], { type: 'application/pdf' })
}

export async function downloadPdf(svg: string, name: string) {
  saveBlob(await buildPdf(svg), `${name}.pdf`)
}

import { Download, FileText, Paperclip, Trash2 } from 'lucide-react'
import type { Attachment, TaskComment } from './platformApi'
import { locale, t } from './i18n'
import './collab.css'

function formatSize(bytes: number) {
  if (bytes < 1024) return t('{count} Б', { count: bytes })
  if (bytes < 1024 * 1024) return t('{count} КБ', { count: Math.round(bytes / 1024) })
  return t('{count} МБ', { count: (bytes / 1024 / 1024).toLocaleString(locale(), { maximumFractionDigits: 1 }) })
}

function formatTime(value?: string | null) {
  return value ? new Date(value).toLocaleString(locale(), { dateStyle: 'short', timeStyle: 'short' }) : ''
}

export function FileList({ files, busy, onDownload, onDelete }: {
  files: Attachment[]
  busy: boolean
  onDownload: (file: Attachment) => void
  onDelete?: (file: Attachment) => void
}) {
  if (!files.length) return <p className="collab-empty">{t('Файлов пока нет.')}</p>
  return (
    <ul className="collab-files">
      {files.map((file) => (
        <li key={file.id}>
          {file.generated ? <FileText size={16} /> : <Paperclip size={16} />}
          <span>
            <strong>{file.name}</strong>
            <small>{[formatSize(file.size), file.generated ? t('создан автоматически') : file.uploadedByName, file.taskName, formatTime(file.createdAt)].filter(Boolean).join(' · ')}</small>
          </span>
          <button type="button" className="icon-button" disabled={busy} aria-label={t('Скачать {name}', { name: file.name })} title={t('Скачать')} onClick={() => onDownload(file)}><Download size={15} /></button>
          {onDelete && file.deletable && <button type="button" className="icon-button" disabled={busy} aria-label={t('Удалить {name}', { name: file.name })} title={t('Удалить')} onClick={() => onDelete(file)}><Trash2 size={15} /></button>}
        </li>
      ))}
    </ul>
  )
}

export function CommentList({ comments }: { comments: TaskComment[] }) {
  if (!comments.length) return <p className="collab-empty">{t('Комментариев пока нет.')}</p>
  return (
    <ul className="collab-comments">
      {comments.map((comment) => (
        <li key={comment.id}>
          <header>
            <strong>{comment.authorName || t('Пользователь')}</strong>
            <small>{[comment.taskName, formatTime(comment.createdAt)].filter(Boolean).join(' · ')}</small>
          </header>
          <p>{comment.text}</p>
        </li>
      ))}
    </ul>
  )
}

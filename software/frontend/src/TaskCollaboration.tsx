import { useCallback, useEffect, useState, type ChangeEvent } from 'react'
import { MessageSquare, Paperclip, Send, Undo2, Upload, UserRoundCheck } from 'lucide-react'
import type { ProcessTask } from './api'
import { ATTACHMENT_ACCEPT, platformApi, type Attachment, type Colleague, type TaskComment } from './platformApi'
import { CommentList, FileList } from './FileList'
import { t } from './i18n'

/**
 * Discussion, files and delegation of the open task. Rendered next to (not inside) the completion form, so its
 * buttons never submit the task. Mount with key={task.id}.
 */
export default function TaskCollaboration({ token, task, onReassigned }: {
  token: string
  task: ProcessTask
  /** The task left the user: delegated or returned. */
  onReassigned: (message: string) => void
}) {
  const [comments, setComments] = useState<TaskComment[]>([])
  const [files, setFiles] = useState<Attachment[]>([])
  const [text, setText] = useState('')
  const [colleagues, setColleagues] = useState<Colleague[] | null>(null)
  const [colleague, setColleague] = useState('')
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const fail = (reason: unknown) => setError(reason instanceof Error ? reason.message : t('Не удалось выполнить действие.'))

  const load = useCallback(() => Promise.all([
    platformApi.taskComments(token, task.id),
    platformApi.taskAttachments(token, task.id),
  ]).then(([nextComments, nextFiles]) => {
    setComments(nextComments)
    setFiles(nextFiles)
  }), [token, task.id])

  useEffect(() => {
    load().catch((reason: unknown) => setError(reason instanceof Error ? reason.message : t('Не удалось выполнить действие.')))
  }, [load])

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (reason) {
      fail(reason)
    } finally {
      setBusy(false)
    }
  }

  const addComment = () => run(async () => {
    await platformApi.addComment(token, task.id, text.trim())
    setText('')
    await load()
  })

  const upload = (event: ChangeEvent<HTMLInputElement>) => {
    const input = event.target
    const file = input.files?.[0]
    if (!file) return
    void run(async () => {
      await platformApi.uploadAttachment(token, task.id, file)
      await load()
    }).finally(() => { input.value = '' })
  }

  const remove = (file: Attachment) => {
    if (!window.confirm(t('Удалить файл {name}?', { name: file.name }))) return
    void run(async () => {
      await platformApi.deleteAttachment(token, file.id)
      await load()
    })
  }

  const openDelegation = (open: boolean) => {
    if (!open || colleagues) return
    void platformApi.colleagues(token).then(setColleagues).catch(fail)
  }

  const delegatedToMe = Boolean(task.owner && task.owner !== task.assignee)

  return (
    <div className="collab">
      {error && <div className="connect-error" role="alert">{error}</div>}

      {delegatedToMe && (
        <div className="collab-delegated">
          <span><UserRoundCheck size={15} />{t('Вам делегировал: {name}', { name: task.ownerName || task.owner || '' })}</span>
          <button type="button" className="button button-secondary button-small" disabled={busy} onClick={() => void run(async () => {
            await platformApi.returnTask(token, task.id, note.trim())
            onReassigned(t('Задача возвращена владельцу.'))
          })}><Undo2 size={14} />{t('Вернуть')}</button>
        </div>
      )}

      <details className="collab-section" onToggle={(event) => openDelegation(event.currentTarget.open)}>
        <summary><UserRoundCheck size={15} />{t('Делегировать коллеге')}</summary>
        {colleagues === null ? <p className="collab-empty">{t('Загрузка…')}</p> : colleagues.length === 0 ? (
          <p className="collab-empty">{t('Коллег пока нет: они появятся в списке после первого входа в систему.')}</p>
        ) : (
          <div className="collab-delegate">
            <label className="field"><span>{t('Кому')}</span>
              <select value={colleague} onChange={(event) => setColleague(event.target.value)}>
                <option value="">{t('Выберите коллегу…')}</option>
                {colleagues.map((item) => <option key={item.userId} value={item.userId}>{item.displayName}{item.groups.length ? ` (${item.groups.join(', ')})` : ''}</option>)}
              </select>
            </label>
            <label className="field"><span>{t('Пояснение')} <em>{t('необязательно')}</em></span><input value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} /></label>
            <button type="button" className="button button-secondary button-small" disabled={busy || !colleague} onClick={() => void run(async () => {
              await platformApi.delegateTask(token, task.id, colleague, note.trim())
              onReassigned(t('Задача делегирована.'))
            })}><UserRoundCheck size={14} />{t('Делегировать')}</button>
          </div>
        )}
      </details>

      <details className="collab-section" open>
        <summary><MessageSquare size={15} />{t('Комментарии')} <em>{comments.length}</em></summary>
        <CommentList comments={comments} />
        <div className="collab-compose">
          <textarea rows={2} maxLength={2000} value={text} aria-label={t('Новый комментарий')} placeholder={t('Напишите комментарий…')} onChange={(event) => setText(event.target.value)} />
          <button type="button" className="button button-secondary button-small" disabled={busy || !text.trim()} onClick={() => void addComment()}><Send size={14} />{t('Отправить')}</button>
        </div>
      </details>

      <details className="collab-section" open>
        <summary><Paperclip size={15} />{t('Вложения')} <em>{files.length}</em></summary>
        <FileList files={files} busy={busy} onDownload={(file) => void run(() => platformApi.downloadAttachment(token, file))} onDelete={remove} />
        <label className={`button button-secondary button-small collab-upload ${busy ? 'collab-upload-busy' : ''}`}>
          <Upload size={14} />{t('Прикрепить файл')}
          <input type="file" accept={ATTACHMENT_ACCEPT} disabled={busy} onChange={upload} />
        </label>
        <small className="collab-hint">{t('PDF, изображения, TXT, CSV и офисные документы до 5 МБ.')}</small>
      </details>
    </div>
  )
}

import { useEffect, useState } from 'react'
import { MessageSquare, Paperclip } from 'lucide-react'
import { platformApi, type Attachment, type TaskComment } from './platformApi'
import { CommentList, FileList } from './FileList'
import { t } from './i18n'

/** Documents, files and discussion of a process instance. Mount with key={instanceId}. */
export default function InstanceFiles({ token, instanceId }: { token: string; instanceId: string }) {
  const [files, setFiles] = useState<Attachment[] | null>(null)
  const [comments, setComments] = useState<TaskComment[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    Promise.all([platformApi.instanceAttachments(token, instanceId), platformApi.instanceComments(token, instanceId)])
      .then(([nextFiles, nextComments]) => {
        if (!active) return
        setFiles(nextFiles)
        setComments(nextComments)
      })
      .catch((reason: unknown) => {
        if (active) setError(reason instanceof Error ? reason.message : t('Не удалось загрузить файлы процесса.'))
      })
    return () => { active = false }
  }, [token, instanceId])

  const download = async (file: Attachment) => {
    setBusy(true)
    setError('')
    try {
      await platformApi.downloadAttachment(token, file)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось скачать файл.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="instance-files">
      {error && <div className="connect-error" role="alert">{error}</div>}
      {files && (
        <>
          <section><h3><Paperclip size={16} />{t('Документы и вложения')}</h3><FileList files={files} busy={busy} onDownload={(file) => void download(file)} /></section>
          <section><h3><MessageSquare size={16} />{t('Комментарии')}</h3><CommentList comments={comments} /></section>
        </>
      )}
    </div>
  )
}

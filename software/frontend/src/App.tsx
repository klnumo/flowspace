import { useCallback, useEffect, useMemo, useRef, useState, type ChangeEvent, type FormEvent, type ReactNode } from 'react'
import {
  Activity,
  ArrowDownToLine,
  ArrowLeft,
  ArrowRight,
  
  Check,
  CheckCircle2,
  
  CircleHelp,
  AlarmClock,
  Clock3,
  CreditCard,
  TrendingUp,
  UserRoundCheck,
  UserRound,
  Download,
  History,
  Hand,
  Undo2,
  Users,
  FileCode2,
  GitBranch,
  LayoutDashboard,
  ListTodo,
  LockKeyhole,
  LogOut,
  Menu,
  MoreHorizontal,
  Play,
  Plus,
  RefreshCw,
  Search,
  Settings2,
  ShieldCheck,
  Workflow,
  X,
} from 'lucide-react'
import BpmnEditor, { type BpmnEditorHandle } from './BpmnEditor'
import Notifications from './Notifications'
import InstanceDiagram from './InstanceDiagram'
import AuditScreen from './AuditScreen'
import { HelpDialog, Onboarding } from './Onboarding'
import VariablesEditor from './VariablesEditor'
import { collectRowVariables, inferTaskVariables, rowFromSuggestion, type VariableRow } from './variableRows'
import AiRefinePanel from './AiRefinePanel'
import AnalyticsDashboard from './AnalyticsDashboard'
import FormBuilder from './FormBuilder'
import TemplatesDialog from './TemplatesDialog'
import { importBpmnXml } from './bpmnImportApi'
import type { BpmnTemplate } from './templates'
import { downloadPdf, downloadPng, downloadSvg } from './exportDiagram'
import { isValidDelay, isValidDueDate, type ServiceStep, type TaskAssignment } from './flowableModdle'
import AutoStepPanel from './AutoStepPanel'
import InstanceFiles from './InstanceFiles'
import PlansPage from './PlansPage'
import ProfilePage from './ProfilePage'
import TaskCollaboration from './TaskCollaboration'
import { platformApi } from './platformApi'
import { api, type ProcessDraft, type ProcessVersion, type FormField, type ProcessDefinition, type ProcessInstance, type ProcessTask, type TaskPage } from './api'
import { createOidcManager } from './oidc'
import { locale, t, useLang } from './i18n'
import LanguageSwitcher from './LanguageSwitcher'
import ProfileMenu from './ProfileMenu'
import { readUserProfile, type AuthSource } from './userProfile'
import './App.css'

type Screen = 'overview' | 'processes' | 'modeler' | 'tasks' | 'instances' | 'analytics' | 'audit' | 'profile' | 'plans'
type FormValue = string | number | boolean

// Labels and titles are Russian translation keys; they are passed to t() during rendering.
const navigation: Array<{ id: Screen; label: string; icon: typeof LayoutDashboard }> = [
  { id: 'overview', label: 'Обзор', icon: LayoutDashboard },
  { id: 'processes', label: 'Процессы', icon: GitBranch },
  { id: 'modeler', label: 'Моделирование', icon: Workflow },
  { id: 'tasks', label: 'Мои задачи', icon: ListTodo },
  { id: 'instances', label: 'Экземпляры', icon: Activity },
  { id: 'analytics', label: 'Аналитика', icon: Clock3 },
  { id: 'audit', label: 'Журнал действий', icon: History },
  { id: 'profile', label: 'Мой профиль', icon: UserRound },
  { id: 'plans', label: 'Тариф', icon: CreditCard },
]

const screenTitles: Record<Screen, { title: string; description: string }> = {
  overview: { title: 'Рабочее пространство', description: 'Обзор процессов и текущих задач' },
  processes: { title: 'Процессы', description: 'Опубликованные определения и запуск процесса' },
  modeler: { title: 'Моделирование', description: 'Создание и публикация BPMN 2.0 диаграмм' },
  tasks: { title: 'Мои задачи', description: 'Задачи, назначенные текущему пользователю' },
  instances: { title: 'Экземпляры', description: 'Проверка состояния процесса по идентификатору' },
  analytics: { title: 'Аналитика', description: 'Экземпляры, сроки и узкие места процессов' },
  audit: { title: 'Журнал действий', description: 'Кто публиковал, запускал и выполнял задачи' },
  profile: { title: 'Мой профиль', description: 'Мои данные, задачи, процессы и уведомления' },
  plans: { title: 'Тариф организации', description: 'Лимиты и использование вашей организации' },
}

function collectFormVariables(fields: FormField[], values: Record<string, FormValue>): Record<string, unknown> {
  const variables: Record<string, unknown> = {}
  for (const field of fields) {
    const value = values[field.id]
    if (field.type === 'boolean') {
      variables[field.id] = value === true
      continue
    }
    if (value === undefined || value === '') {
      if (field.required) throw new Error(t('Заполните обязательное поле «{label}».', { label: field.label }))
      continue
    }
    if (field.type === 'number' || field.type === 'integer') {
      const numberValue = Number(value)
      if (!Number.isFinite(numberValue) || (field.type === 'integer' && !Number.isInteger(numberValue))) {
        throw new Error(t(field.type === 'integer' ? 'Поле «{label}» должно содержать целое число.' : 'Поле «{label}» должно содержать число.', { label: field.label }))
      }
      if (typeof field.minimum === 'number' && numberValue < field.minimum) {
        throw new Error(t('Минимальное значение поля «{label}»: {value}.', { label: field.label, value: field.minimum }))
      }
      if (typeof field.maximum === 'number' && numberValue > field.maximum) {
        throw new Error(t('Максимальное значение поля «{label}»: {value}.', { label: field.label, value: field.maximum }))
      }
      variables[field.id] = numberValue
      continue
    }
    if (field.type === 'file') {
      throw new Error(t('Поле «{label}» требует файлового хранилища, которое не входит в эту версию.', { label: field.label }))
    }
    if (typeof value !== 'string') {
      throw new Error(t('Проверьте значение поля «{label}».', { label: field.label }))
    }
    if (typeof field.minLength === 'number' && value.length < field.minLength) {
      throw new Error(t('Минимальная длина поля «{label}»: {value}.', { label: field.label, value: field.minLength }))
    }
    if (typeof field.maxLength === 'number' && value.length > field.maxLength) {
      throw new Error(t('Максимальная длина поля «{label}»: {value}.', { label: field.label, value: field.maxLength }))
    }
    variables[field.id] = value
  }
  return variables
}

function formatDate(value?: string) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime())
    ? '—'
    : new Intl.DateTimeFormat(locale(), { dateStyle: 'medium', timeStyle: 'short' }).format(date)
}

function formatRelative(value?: string | null) {
  if (!value) return ''
  const diff = new Date(value).getTime() - Date.now()
  if (Number.isNaN(diff)) return ''
  const abs = Math.abs(diff)
  const hours = Math.floor(abs / 3_600_000)
  const time = hours >= 48
    ? t('{count} дн.', { count: Math.floor(hours / 24) })
    : hours >= 1 ? t('{count} ч', { count: hours }) : t('{count} мин', { count: Math.max(1, Math.floor(abs / 60_000)) })
  return diff < 0 ? t('просрочено на {time}', { time }) : t('осталось {time}', { time })
}

function App() {
  const [screen, setScreen] = useState<Screen>('overview')
  const [token, setToken] = useState('')
  const [tokenDraft, setTokenDraft] = useState('')
  const [manualToken, setManualToken] = useState(false)
  const [usernameDraft, setUsernameDraft] = useState('')
  const [passwordDraft, setPasswordDraft] = useState('')
  const [showConnect, setShowConnect] = useState(true)
  const [definitions, setDefinitions] = useState<ProcessDefinition[]>([])
  const [taskPage, setTaskPage] = useState<TaskPage | null>(null)
  const [taskPageIndex, setTaskPageIndex] = useState(0)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  useEffect(() => {
    if (!notice) return
    const timer = window.setTimeout(() => setNotice(''), 5000)
    return () => window.clearTimeout(timer)
  }, [notice])
  const [busy, setBusy] = useState(false)
  const [search, setSearch] = useState('')
  const [selectedDefinition, setSelectedDefinition] = useState<ProcessDefinition | null>(null)
  const [startBusinessKey, setStartBusinessKey] = useState('')
  const [startRows, setStartRows] = useState<VariableRow[]>([])
  const [startFormValues, setStartFormValues] = useState<Record<string, FormValue>>({})
  const [selectedTask, setSelectedTask] = useState<ProcessTask | null>(null)
  const [taskRows, setTaskRows] = useState<VariableRow[]>([])
  const [taskRowsLoading, setTaskRowsLoading] = useState(false)
  const taskRequestRef = useRef('')
  const [taskFormValues, setTaskFormValues] = useState<Record<string, FormValue>>({})
  const [instanceId, setInstanceId] = useState('')
  const [instance, setInstance] = useState<ProcessInstance | null>(null)
  const [deployKey, setDeployKey] = useState('')
  const [deployName, setDeployName] = useState('')
  const [aiDescription, setAiDescription] = useState('')
  const [aiBusy, setAiBusy] = useState(false)
  const [draftWarnings, setDraftWarnings] = useState<string[]>([])
  const [dslPreview, setDslPreview] = useState('')
  const [editorMessage, setEditorMessage] = useState('')
  const [selectedNode, setSelectedNode] = useState<TaskAssignment | null>(null)
  const [selectedStep, setSelectedStep] = useState<ServiceStep | null>(null)
  const [versionKey, setVersionKey] = useState('')
  const [versions, setVersions] = useState<ProcessVersion[]>([])
  const [versionsBusy, setVersionsBusy] = useState(false)
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [showHelp, setShowHelp] = useState(false)
  const [publishedInfo, setPublishedInfo] = useState('')
  const editorRef = useRef<BpmnEditorHandle>(null)
  const uploadRef = useRef<HTMLInputElement>(null)
  const oidcCallbackHandled = useRef(false)
  const oidcManager = useMemo(() => createOidcManager(), [])
  const authMode = import.meta.env.VITE_AUTH_MODE ?? 'oidc'
  const basicAuthEnabled = authMode === 'basic' || authMode === 'demo'
  // Resolved at build time: a build without demo mode contains no demo credentials at all.
  const demoToken = import.meta.env.VITE_AUTH_MODE === 'demo'
    ? `Basic ${btoa(`${import.meta.env.VITE_AUTH_USERNAME ?? 'student'}:${import.meta.env.VITE_AUTH_PASSWORD ?? ''}`)}`
    : ''

  const authSource: AuthSource = authMode === 'demo' ? 'demo' : basicAuthEnabled ? 'basic' : manualToken ? 'manual-token' : 'oidc'
  const profile = useMemo(() => token ? readUserProfile(token, authSource) : null, [token, authSource])

  // E-mails are written in the interface language last used by the person.
  const lang = useLang()
  useEffect(() => {
    if (token) void platformApi.savePreferences(token, { language: lang }).catch(() => undefined)
  }, [token, lang])

  const overdueCount = taskPage?.overdueTotal ?? 0
  const notifyEditor = useCallback((message: string) => setEditorMessage(message), [])

  const refreshData = useCallback(async (accessToken: string, page = taskPageIndex) => {
    const [nextDefinitions, nextTasks] = await Promise.all([
      api.listDefinitions(accessToken),
      api.listTasks(accessToken, page, 20),
    ])
    setDefinitions(nextDefinitions)
    setTaskPage(nextTasks)
    setTaskPageIndex(page)
    const late = nextTasks.overdueTotal
    if (late > 0) setNotice(t('Просрочено задач: {count}. Откройте «Мои задачи».', { count: late }))
  }, [taskPageIndex])
  const refreshDataRef = useRef(refreshData)
  useEffect(() => {
    refreshDataRef.current = refreshData
  }, [refreshData])

  useEffect(() => {
    if (authMode === 'demo') {
      void refreshDataRef.current(demoToken, 0)
        .then(() => {
          setToken(demoToken)
          setShowConnect(false)
          setNotice(t('Локальный демо-режим подключён.'))
        })
        .catch((reason: unknown) => {
          setError(reason instanceof Error ? reason.message : t('Не удалось подключить локальный режим.'))
        })
      return
    }
    if (!oidcManager) return
    const callback = window.location.pathname === '/auth/callback'

    if (callback) {
      if (oidcCallbackHandled.current) return
      oidcCallbackHandled.current = true
      void oidcManager.signinCallback()
        .then(async (user) => {
          window.history.replaceState({}, document.title, '/')
          if (!user?.access_token || user.expired) return
          await refreshDataRef.current(user.access_token, 0)
          setToken(user.access_token)
          setShowConnect(false)
          setNotice(t('Вход через OIDC выполнен.'))
        })
        .catch((reason: unknown) => {
          setError(reason instanceof Error ? reason.message : t('Не удалось завершить вход OIDC.'))
        })
    } else {
      void oidcManager.getUser()
        .then(async (user) => {
          if (!user || user.expired) return
          await refreshDataRef.current(user.access_token, 0)
          setToken(user.access_token)
          setShowConnect(false)
        })
        .catch((reason: unknown) => {
          setError(reason instanceof Error ? reason.message : t('Не удалось восстановить OIDC-сессию.'))
        })
    }
  }, [authMode, demoToken, oidcManager])

  const connect = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const candidate = authMode === 'demo'
      ? demoToken
      : basicAuthEnabled
      ? `Basic ${btoa(`${usernameDraft.trim()}:${passwordDraft}`)}`
      : tokenDraft.trim()
    if (!candidate) {
      setError(basicAuthEnabled ? t('Введите логин и пароль.') : t('Вставьте access token, выданный вашим Keycloak.'))
      return
    }
    setBusy(true)
    setError('')
    try {
      await refreshData(candidate, 0)
      setToken(candidate)
      setManualToken(!basicAuthEnabled)
      setShowConnect(false)
      setTokenDraft('')
      setPasswordDraft('')
      setNotice(t('Подключение к API выполнено.'))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось подключиться к API.'))
    } finally {
      setBusy(false)
    }
  }

  const disconnect = () => {
    if (token && !window.confirm(t('Отключиться от API? Несохранённая схема в редакторе останется, но придётся войти заново.'))) return
    if (oidcManager) {
      void oidcManager.getUser()
        .then((user) => user ? oidcManager.signoutRedirect() : oidcManager.removeUser())
        .catch((reason: unknown) => {
          setError(reason instanceof Error ? reason.message : t('Не удалось завершить OIDC-сессию.'))
        })
    }
    setToken('')
    setManualToken(false)
    setDefinitions([])
    setTaskPage(null)
    setInstance(null)
    setShowConnect(true)
    setNotice(t('Сессия завершена. Access token не сохранялся.'))
  }

  const openDefinition = (definition: ProcessDefinition) => {
    setStartFormValues({})
    setStartRows([])
    setSelectedDefinition(definition)
  }

  const openTask = (task: ProcessTask) => {
    if (task.claimable) {
      // An unclaimed group task cannot be completed: it has to be taken first on the tasks screen.
      setScreen('tasks')
      setNotice(t('Сначала возьмите задачу себе, затем откройте её.'))
      return
    }
    setTaskFormValues({})
    setTaskRows([])
    setSelectedTask(task)
    taskRequestRef.current = task.id
    if (!task.formFields.length && token) {
      // No form schema: infer the variables the next gateway needs instead of asking for JSON.
      setTaskRowsLoading(true)
      void inferTaskVariables(token, task).then((suggested) => {
        if (taskRequestRef.current !== task.id) return
        setTaskRows((current) => (current.length ? current : suggested.map(rowFromSuggestion)))
        setTaskRowsLoading(false)
      })
    }
  }

  const reload = async () => {
    if (!token) {
      setShowConnect(true)
      return
    }
    setBusy(true)
    setError('')
    try {
      await refreshData(token)
      setNotice(t('Данные обновлены.'))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось обновить данные.'))
    } finally {
      setBusy(false)
    }
  }

  const deploy = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!token || !editorRef.current) return
    setBusy(true)
    setError('')
    try {
      const bpmnXml = await editorRef.current.exportXml()
      const badDueDate = Array.from(bpmnXml.matchAll(/\bflowable:dueDate="([^"]*)"/g), (match) => match[1])
        .find((value) => !isValidDueDate(value))
      if (badDueDate !== undefined) {
        throw new Error(t('Неверный срок (SLA) «{value}». Используйте PT8H, P2D или дату 2026-12-31T18:00:00.', { value: badDueDate }))
      }
      const badDelay = Array.from(bpmnXml.matchAll(/\bflowable:escalateAfter="([^"]*)"/g), (match) => match[1])
        .find((value) => !isValidDelay(value))
      if (badDelay !== undefined) {
        throw new Error(t('Неверный формат. Примеры: PT1H, P1D'))
      }
      const xmlProcessId = /<(?:\w+:)?process\s[^>]*\bid="([^"]+)"/.exec(bpmnXml)?.[1]
      const processKey = xmlProcessId ?? deployKey.trim()
      if (xmlProcessId && xmlProcessId !== deployKey.trim()) setDeployKey(xmlProcessId)
      if (definitions.some((item) => item.key === processKey) && !window.confirm(t('Процесс «{key}» уже опубликован. Будет создана новая версия; запущенные ранее процессы продолжат работу по старой. Продолжить?', { key: processKey }))) return
      const definition = await api.deployDefinition(token, {
        processKey,
        name: deployName.trim(),
        bpmnXml,
      })
      await refreshData(token)
      setPublishedInfo(t('Опубликовано: «{name}», версия {version}', { name: definition.name, version: definition.version }))
      setNotice(t('Процесс «{name}» опубликован, версия {version}. Теперь его можно запустить в разделе «Процессы».', { name: definition.name, version: definition.version }))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось опубликовать диаграмму.'))
    } finally {
      setBusy(false)
    }
  }

  const generateDraft = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!token) {
      setShowConnect(true)
      return
    }
    if (!editorRef.current) {
      setError(t('Сначала откройте редактор BPMN.'))
      return
    }
    setAiBusy(true)
    setError('')
    setNotice('')
    setDraftWarnings([])
    try {
      const draft = await api.generateProcessDraft(token, aiDescription.trim())
      await editorRef.current.importXml(draft.bpmnXml)
      setDeployKey(draft.dsl.process.key)
      setDeployName(draft.dsl.process.name)
      setDraftWarnings(draft.warnings)
      setDslPreview(JSON.stringify(draft.dsl, null, 2))
      setNotice(t('AI создал проверенный черновик. Проверьте BPMN-схему и предупреждения перед публикацией.'))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось сгенерировать черновик.'))
    } finally {
      setAiBusy(false)
    }
  }

  const requireEditor = () => {
    if (!editorRef.current) throw new Error(t('Редактор BPMN ещё не готов.'))
    return editorRef.current
  }

  const applyRefinedDraft = async (draft: ProcessDraft) => {
    await requireEditor().importXml(draft.bpmnXml)
    setDeployKey(draft.dsl.process.key)
    setDeployName(draft.dsl.process.name)
    setDslPreview(JSON.stringify(draft.dsl, null, 2))
    setDraftWarnings([]) // refinement warnings are shown by the panel itself
  }

  const startProcess = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!token || !selectedDefinition) return
    setBusy(true)
    setError('')
    try {
      const started = await api.startInstance(token, selectedDefinition.key, {
        businessKey: startBusinessKey.trim() || undefined,
        variables: selectedDefinition.startFormFields.length
          ? collectFormVariables(selectedDefinition.startFormFields, startFormValues)
          : collectRowVariables(startRows),
      })
      setSelectedDefinition(null)
      setStartBusinessKey('')
      setStartRows([])
      setStartFormValues({})
      setInstance(started)
      setInstanceId(started.id)
      setScreen('instances')
      await refreshData(token)
      setNotice(t('Процесс запущен. Идентификатор: {id}', { id: started.id }))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось запустить процесс.'))
    } finally {
      setBusy(false)
    }
  }

  const completeTask = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!token || !selectedTask) return
    setBusy(true)
    setError('')
    try {
      await api.completeTask(token, selectedTask.id, selectedTask.formFields.length
        ? collectFormVariables(selectedTask.formFields, taskFormValues)
        : collectRowVariables(taskRows))
      setSelectedTask(null)
      taskRequestRef.current = ''
      setTaskRowsLoading(false)
      await refreshData(token)
      setNotice(t('Задача выполнена.'))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось выполнить задачу.'))
    } finally {
      setBusy(false)
    }
  }

  const claimTask = async (task: ProcessTask, release: boolean) => {
    if (!token) return
    setBusy(true)
    setError('')
    try {
      await (release ? api.unclaimTask(token, task.id) : api.claimTask(token, task.id))
      await refreshData(token)
      setNotice(release ? t('Задача возвращена в общий список.') : t('Задача назначена на вас.'))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось изменить назначение задачи.'))
    } finally {
      setBusy(false)
    }
  }

  const loadVersions = async (key: string) => {
    if (!token || !key) return
    setVersionsBusy(true)
    setError('')
    try {
      setVersions(await api.listVersions(token, key))
      setVersionKey(key)
    } catch (reason) {
      setVersions([])
      setError(reason instanceof Error ? reason.message : t('Не удалось загрузить историю версий.'))
    } finally {
      setVersionsBusy(false)
    }
  }

  const openVersion = async (version: ProcessVersion) => {
    if (!token || !editorRef.current) return
    setVersionsBusy(true)
    setError('')
    try {
      const result = await api.getVersionXml(token, version.key, version.version)
      await editorRef.current.importXml(result.bpmnXml)
      setDeployKey(version.key)
      setDeployName(version.name)
      setNotice(t('Версия {version} загружена в редактор. При публикации будет создана новая версия.', { version: version.version }))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось загрузить версию.'))
    } finally {
      setVersionsBusy(false)
    }
  }

  const exportImage = async (format: 'svg' | 'png' | 'pdf') => {
    if (!editorRef.current) return
    setError('')
    try {
      const svg = await editorRef.current.exportSvg()
      const name = deployKey || 'process'
      if (format === 'svg') downloadSvg(svg, name)
      else if (format === 'png') await downloadPng(svg, name)
      else await downloadPdf(svg, name)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось экспортировать диаграмму.'))
    }
  }

  const findInstance = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!token || !instanceId.trim()) return
    setBusy(true)
    setError('')
    setInstance(null)
    try {
      setInstance(await api.getInstance(token, instanceId.trim()))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось найти экземпляр.'))
    } finally {
      setBusy(false)
    }
  }

  /** Shows an instance on its screen, for example from a notification or the profile. */
  const openInstance = async (id: string) => {
    if (!token) return
    goTo('instances')
    setInstanceId(id)
    setInstance(null)
    try {
      setInstance(await api.getInstance(token, id))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось найти экземпляр.'))
    }
  }

  const reassigned = async (message: string) => {
    setSelectedTask(null)
    taskRequestRef.current = ''
    setTaskRowsLoading(false)
    if (!token) return
    try {
      await refreshData(token)
      setNotice(message)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось обновить данные.'))
    }
  }

  const [showTemplates, setShowTemplates] = useState(false)
  const [importWarnings, setImportWarnings] = useState<string[]>([])

  const importFile = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0]
    if (!file || !editorRef.current) return
    setError('')
    setImportWarnings([])
    try {
      const xml = await file.text()
      if (token) {
        // Camunda/Bizagi files are normalized by the backend first; nothing is deployed here.
        const result = await importBpmnXml(token, xml)
        await editorRef.current.importXml(result.bpmnXml)
        setImportWarnings(result.warnings)
        setNotice(t('Файл {name} импортирован и открыт в редакторе. Проверьте предупреждения и диаграмму перед публикацией.', { name: file.name }))
      } else {
        await editorRef.current.importXml(xml)
        setNotice(t('Файл {name} открыт в редакторе. Подключите API, чтобы нормализовать файлы Camunda и Bizagi.', { name: file.name }))
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось прочитать BPMN XML.'))
    } finally {
      event.target.value = ''
    }
  }

  const openTemplate = async (template: BpmnTemplate) => {
    if (!editorRef.current) return
    if (!window.confirm(t('Заменить текущую диаграмму шаблоном «{title}»?', { title: t(template.title) }))) return
    setError('')
    setImportWarnings([])
    try {
      await editorRef.current.importXml(template.xml)
      setShowTemplates(false)
      setNotice(t('Шаблон «{title}» открыт в редакторе. Проверьте роли и сроки, затем опубликуйте процесс.', { title: t(template.title) }))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('Не удалось открыть шаблон.'))
    }
  }

  const visibleDefinitions = useMemo(() => {
    const query = search.trim().toLocaleLowerCase()
    if (!query) return definitions
    return definitions.filter((item) =>
      `${item.name} ${item.key}`.toLocaleLowerCase().includes(query),
    )
  }, [definitions, search])

  const pageInfo = screenTitles[screen]

  const goTo = (nextScreen: Screen) => {
    setScreen(nextScreen)
    setMobileMenuOpen(false)
    setError('')
  }

  return (
    <div className="app-shell">
      <aside className={`sidebar ${mobileMenuOpen ? 'sidebar-open' : ''}`}>
        <div className="brand">
          <div className="brand-mark"><Workflow size={21} strokeWidth={2.2} /></div>
          <div className="brand-copy"><span>Flowspace</span><small>PROCESS PLATFORM</small></div>
          <button className="icon-button mobile-close" onClick={() => setMobileMenuOpen(false)} aria-label={t('Закрыть меню')}><X size={18} /></button>
        </div>

        <div className="nav-label">{t('Разделы')}</div>
        <nav className="main-nav" aria-label={t('Основная навигация')}>
          {navigation.map(({ id, label, icon: Icon }) => (
            <button key={id} className={`nav-item ${screen === id ? 'nav-item-active' : ''}`} onClick={() => goTo(id)}>
              <Icon size={18} strokeWidth={1.8} /><span>{t(label)}</span>
              {id === 'tasks' && (taskPage?.items.length ?? 0) > 0 && <span className={`nav-count ${overdueCount > 0 ? 'nav-count-alert' : ''}`} title={overdueCount > 0 ? t('Просрочено: {count}', { count: overdueCount }) : undefined}>{taskPage?.items.length}</span>}
            </button>
          ))}
        </nav>

        <div className="sidebar-bottom">
          <div className="connection-card">
            <span className={`connection-dot ${token ? 'connection-dot-online' : ''}`} />
            <div><strong>{token ? t('API подключён') : t('Нет подключения')}</strong><span>{token ? t('Данные доступны') : t('Нужен access token')}</span></div>
            <button className="icon-button" title={t('Настройки подключения')} onClick={() => setShowConnect(true)}><Settings2 size={16} /></button>
          </div>
          <button className="nav-item support-item" onClick={() => setShowHelp(true)}><CircleHelp size={18} /><span>{t('Помощь')}</span></button>
          {token && <button className="nav-item logout-item" onClick={disconnect}><LogOut size={18} /><span>{t('Отключиться')}</span></button>}
        </div>
      </aside>

      {mobileMenuOpen && <button className="mobile-backdrop" aria-label={t('Закрыть меню')} onClick={() => setMobileMenuOpen(false)} />}

      <main className="main-area">
        <header className="topbar">
          <div className="topbar-left">
            <button className="icon-button mobile-menu" onClick={() => setMobileMenuOpen(true)} aria-label={t('Открыть меню')}><Menu size={20} /></button>
            <div className="breadcrumbs"><span>{t('Платформа')}</span><span className="breadcrumb-separator">/</span><strong>{t(pageInfo.title)}</strong></div>
          </div>
          <div className="topbar-actions">
            <div className={`api-status ${token ? 'api-status-connected' : ''}`}><span />{token ? t('Подключено') : t('Ожидание API')}</div>
            <LanguageSwitcher />
            <Notifications key={token} token={token} onOpenTasks={() => { goTo('tasks'); if (token) void refreshData(token, 0).catch(() => undefined) }} onOpenInstance={(id) => void openInstance(id)} onOpenSettings={() => goTo('profile')} />
            <ProfileMenu profile={profile} onOpenProfile={() => goTo('profile')} onSignIn={() => setShowConnect(true)} onSignOut={disconnect} />
          </div>
        </header>

        <div className="page-content">
          <div className="page-heading">
            <div><h1>{t(pageInfo.title)}</h1><p>{t(pageInfo.description)}</p></div>
            <div className="heading-actions">
              <button className="button button-secondary" onClick={reload} disabled={busy}><RefreshCw size={16} className={busy ? 'spin' : ''} />{t('Обновить')}</button>
              <button className="button button-primary" onClick={() => goTo('modeler')}><Plus size={17} />{t('Новый процесс')}</button>
            </div>
          </div>

          {(error || notice) && (
            <div className={`alert ${error ? 'alert-error' : 'alert-success'}`} role={error ? 'alert' : 'status'}>
              {error ? <CircleHelp size={18} /> : <CheckCircle2 size={18} />}
              <span>{error || notice}</span>
              <button className="icon-button" aria-label={t('Закрыть сообщение')} onClick={() => { setError(''); setNotice('') }}><X size={16} /></button>
            </div>
          )}

          {screen === 'overview' && (
            <Overview
              connected={Boolean(token)}
              definitions={definitions}
              tasks={taskPage?.items ?? []}
              overdueTotal={taskPage?.overdueTotal ?? 0}
              onConnect={() => setShowConnect(true)}
              onNavigate={goTo}
              onStart={openDefinition}
              onComplete={openTask}
            />
          )}
          {screen === 'processes' && (
            <Processes
              connected={Boolean(token)}
              definitions={visibleDefinitions}
              query={search}
              onQueryChange={setSearch}
              onStart={openDefinition}
              onModel={() => goTo('modeler')}
              onConnect={() => setShowConnect(true)}
            />
          )}
          {screen === 'modeler' && (
            <section className="panel modeler-panel">
              <form className="ai-draft-panel" onSubmit={generateDraft}>
                <div className="ai-draft-heading">
                  <div className="ai-badge">AI</div>
                  <div><h2>{t('Создать черновик по описанию')}</h2><p>{t('Модель вернёт DSL и BPMN. Ничего не публикуется без вашей проверки.')}</p></div>
                </div>
                <label className="field ai-description-field">
                  <span>{t('Описание процесса')} <em>{t('до 8 000 символов')}</em></span>
                  <textarea maxLength={8000} rows={3} value={aiDescription} onChange={(event) => setAiDescription(event.target.value)} placeholder={t('Опишите начало процесса, участников, шаги, условия принятия решения и результат…')} required />
                  <small>{t('Используйте тестовое/обезличенное описание. Текст будет отправлен AI-провайдеру, настроенному на backend.')}</small>
                </label>
                <div className="ai-draft-actions">
                  {!token && <span><LockKeyhole size={14} />{t('Для AI-генерации нужен access token и право process:write.')}</span>}
                  <button className="button button-primary" type="submit" disabled={aiBusy || busy || !aiDescription.trim()}>
                    {aiBusy ? <RefreshCw size={15} className="spin" /> : <Workflow size={16} />}
                    {aiBusy ? t('Проверка и генерация…') : t('Сгенерировать черновик')}
                  </button>
                </div>
                {draftWarnings.length > 0 && <div className="draft-review"><div><ShieldCheck size={16} /><strong>{t('Перед публикацией проверьте')}</strong></div><ul>{draftWarnings.map((warning) => <li key={warning}>{warning}</li>)}</ul></div>}
                {dslPreview && <details className="dsl-preview"><summary><FileCode2 size={14} />{t('Показать сгенерированный JSON DSL')}</summary><pre>{dslPreview}</pre></details>}
              </form>
              <div className="panel-heading modeler-heading">
                <div><h2>{t('Редактор BPMN')}</h2><p>{t('Создайте схему или импортируйте BPMN 2.0 XML')}</p></div>
                <div className="modeler-toolbar">
                  <input ref={uploadRef} type="file" accept=".bpmn,.xml,application/xml,text/xml" hidden onChange={importFile} />
                  <button className="button button-secondary button-small" onClick={() => setShowTemplates(true)}><Workflow size={15} />{t('Из шаблона')}</button>
                  <button className="button button-secondary button-small" title={t('Импорт BPMN из Camunda, Bizagi или Flowable')} onClick={() => uploadRef.current?.click()}><ArrowDownToLine size={15} />{t('Импорт')}</button>
                  <button className="button button-secondary button-small" onClick={async () => {
                    try {
                      const xml = await editorRef.current?.exportXml()
                      if (!xml) return
                      const url = URL.createObjectURL(new Blob([xml], { type: 'application/xml' }))
                      const link = document.createElement('a')
                      link.href = url
                      link.download = `${deployKey || 'process'}.bpmn`
                      link.click()
                      URL.revokeObjectURL(url)
                    } catch (reason) {
                      setError(reason instanceof Error ? reason.message : t('Не удалось сохранить BPMN.'))
                    }
                  }}><ArrowDownToLine size={15} />{t('Экспорт')}</button>
                  <div className="export-group" role="group" aria-label={t('Экспорт изображения')}>
                    <span><Download size={14} />{t('Схема')}</span>
                    <button className="button button-secondary button-small" onClick={() => void exportImage('svg')}>SVG</button>
                    <button className="button button-secondary button-small" onClick={() => void exportImage('png')}>PNG</button>
                    <button className="button button-secondary button-small" onClick={() => void exportImage('pdf')}>PDF</button>
                  </div>
                  <button className="button button-secondary button-small" onClick={() => { if (!window.confirm(t('Сбросить диаграмму? Текущая схема в редакторе будет потеряна.'))) return; setPublishedInfo(''); void editorRef.current?.reset().catch((reason: unknown) => setError(reason instanceof Error ? reason.message : t('Не удалось сбросить диаграмму.'))) }}><RefreshCw size={14} />{t('Сбросить')}</button>
                </div>
              </div>
              <div className="editor-surface"><BpmnEditor ref={editorRef} onMessage={notifyEditor} onSelectTask={setSelectedNode} onSelectStep={setSelectedStep} /></div>
              <div className="editor-footer">
                <span><span className="live-dot" />{publishedInfo ? `${publishedInfo} · ${t('правки после этого не опубликованы')}` : t('Черновик · не опубликован')}</span>
                <span>{t('Диаграмма BPMN 2.0')}</span>
              </div>
              {editorMessage && <div className="inline-hint"><CircleHelp size={15} />{editorMessage}</div>}
              {importWarnings.length > 0 && <div className="draft-review"><div><ShieldCheck size={16} /><strong>{t('Что изменено при импорте')}</strong><button className="text-button" onClick={() => setImportWarnings([])}>{t('Скрыть')}</button></div><ul>{importWarnings.map((warning) => <li key={warning}>{warning}</li>)}</ul></div>}
              <AiRefinePanel
                token={token}
                getXml={async () => requireEditor().exportXml()}
                applyDraft={applyRefinedDraft}
                applyXml={async (xml) => requireEditor().importXml(xml)}
              />
              <div className="assignment-panel">
                <div className="form-section-title"><div><h3><Users size={16} />{t('Назначение и срок задачи')}</h3><p>{selectedNode ? t('Выбрана задача «{name}»', { name: selectedNode.name || selectedNode.id }) : t('Выберите пользовательскую задачу на схеме.')}</p></div></div>
                {selectedNode && (
                  <div className="form-grid assignment-grid">
                    <label className="field"><span>{t('Группа-кандидат')} <em>candidateGroups</em></span><input value={selectedNode.candidateGroups} onChange={(event) => editorRef.current?.updateSelectedTask({ candidateGroups: event.target.value })} placeholder="reviewers" /><small>{t('Любой член группы (роль Keycloak) сможет взять задачу')}</small></label>
                    <label className="field"><span>{t('Кандидаты-пользователи')} <em>candidateUsers</em></span><input value={selectedNode.candidateUsers} onChange={(event) => editorRef.current?.updateSelectedTask({ candidateUsers: event.target.value })} placeholder="user-id1,user-id2" /></label>
                    <label className="field"><span>{t('Исполнитель')} <em>assignee</em></span><input value={selectedNode.assignee} onChange={(event) => editorRef.current?.updateSelectedTask({ assignee: event.target.value })} placeholder="${initiator}" /><small>{t('Жёсткое назначение; для группы оставьте пустым')}</small></label>
                    <label className="field"><span>{t('Срок (SLA)')} <em>dueDate</em></span><input value={selectedNode.dueDate} onChange={(event) => editorRef.current?.updateSelectedTask({ dueDate: event.target.value })} placeholder={t('PT8H, P2D или дата 2026-12-31T18:00:00')} aria-invalid={!isValidDueDate(selectedNode.dueDate)} />{isValidDueDate(selectedNode.dueDate) ? <small>{t('ISO 8601: PT8H — 8 часов, P2D — 2 дня с создания задачи')}</small> : <small className="field-error" role="alert">{t('Неверный формат. Примеры: PT8H, P2D, 2026-12-31T18:00:00')}</small>}</label>
                  </div>
                )}
                {selectedNode && (
                  <div className="form-grid assignment-grid">
                    <label className="field"><span>{t('Эскалация через')} <em>escalateAfter</em></span><input value={selectedNode.escalateAfter} onChange={(event) => editorRef.current?.updateSelectedTask({ escalateAfter: event.target.value })} placeholder="PT1H" aria-invalid={!isValidDelay(selectedNode.escalateAfter)} />{isValidDelay(selectedNode.escalateAfter) ? <small>{t('ISO 8601 после срока: PT1H, P1D. Пусто — сразу.')}</small> : <small className="field-error" role="alert">{t('Неверный формат. Примеры: PT1H, P1D')}</small>}</label>
                    <label className="field"><span>{t('Передать группе')} <em>escalationGroup</em></span><input value={selectedNode.escalationGroup} onChange={(event) => editorRef.current?.updateSelectedTask({ escalationGroup: event.target.value })} placeholder="deans" /><small>{t('Просроченная задача освобождается и открывается этой группе')}</small></label>
                    <label className="field"><span>{t('Или пользователю')} <em>escalationUser</em></span><input value={selectedNode.escalationUser} onChange={(event) => editorRef.current?.updateSelectedTask({ escalationUser: event.target.value })} /><small>{t('ID пользователя; задача назначается на него')}</small></label>
                  </div>
                )}
                {selectedNode && (selectedNode.escalationGroup || selectedNode.escalationUser || selectedNode.escalateAfter) && !selectedNode.dueDate.trim() && <p className="assignment-warning" role="alert">{t('Для эскалации задайте срок (SLA) задачи.')}</p>}
                {selectedNode && selectedNode.assignee.trim() && (selectedNode.candidateGroups.trim() || selectedNode.candidateUsers.trim()) && <p className="assignment-warning" role="alert">{t('Исполнитель задан вместе с кандидатами: задача сразу достанется исполнителю, и взять её из группы будет нельзя. Очистите поле «Исполнитель».')}</p>}
              </div>
              <AutoStepPanel step={selectedStep} onChange={(change) => editorRef.current?.updateSelectedStep(change)} />
              <FormBuilder editorRef={editorRef} selectedTask={selectedNode} />
              <div className="version-panel">
                <div className="form-section-title"><div><h3><History size={16} />{t('История версий')}</h3><p>{t('Каждая публикация создаёт новую версию. Любую можно открыть в редакторе.')}</p></div></div>
                <div className="version-controls">
                  <select aria-label={t('Процесс')} value={versionKey} onChange={(event) => { setVersionKey(event.target.value); setVersions([]) }}>
                    <option value="">{t('Выберите процесс…')}</option>
                    {definitions.map((definition) => <option key={definition.key} value={definition.key}>{definition.name} ({definition.key})</option>)}
                  </select>
                  <button className="button button-secondary button-small" type="button" disabled={!token || !versionKey || versionsBusy} onClick={() => void loadVersions(versionKey)}>{versionsBusy ? <RefreshCw size={14} className="spin" /> : <History size={14} />}{t('Показать версии')}</button>
                </div>
                {!token && <p className="form-note">{t('Подключите API, чтобы увидеть историю версий.')}</p>}
                {versions.length > 0 && <ul className="version-list">{versions.map((version) => <li key={version.id}><span className="version-pill">v{version.version}</span><span>{version.name}</span><span className="version-date">{formatDate(version.deployedAt ?? undefined)}</span><button className="button button-secondary button-small" type="button" disabled={versionsBusy} onClick={() => void openVersion(version)}>{t('Открыть в редакторе')}</button></li>)}</ul>}
              </div>
              <form className="deploy-form" onSubmit={deploy}>
                <div className="form-section-title"><div><h3>{t('Публикация процесса')}</h3><p>{t('После публикации диаграмма станет доступна для запуска в текущем tenant.')}</p></div><LockKeyhole size={18} /></div>
                <div className="form-grid">
                  <label className="field"><span>{t('Ключ процесса')}</span><input value={deployKey} onChange={(event) => setDeployKey(event.target.value)} placeholder={t('Например, approvalRequest')} pattern="[A-Za-z][A-Za-z0-9._\-]{1,99}" required title={t('Латинская буква в начале; далее буквы, цифры, точка, дефис или подчёркивание')} /><small>{t('Латинская буква в начале, от 2 до 100 символов')}</small></label>
                  <label className="field"><span>{t('Название процесса')}</span><input value={deployName} onChange={(event) => setDeployName(event.target.value)} placeholder={t('Согласование заявки')} maxLength={200} required /><small>{t('Понятное имя, которое увидят пользователи в каталоге')}</small></label>
                </div>
                <div className="deploy-actions">
                  <span><ShieldCheck size={16} />{t('Для публикации нужен scope process:write')}</span>
                  <button className="button button-primary" type="submit" disabled={!token || busy} title={!token ? t('Сначала подключитесь к API') : undefined}><Check size={16} />{t('Опубликовать')}</button>
                </div>
                {!token && <p className="form-note">{t('Подключите API, чтобы опубликовать процесс. Редактор доступен локально.')}</p>}
              </form>
            </section>
          )}
          {screen === 'tasks' && (
            <Tasks
              token={token}
              connected={Boolean(token)}
              page={taskPage}
              pageIndex={taskPageIndex}
              busy={busy}
              onComplete={openTask}
              onClaim={claimTask}
              onPageChange={async (page) => {
                if (!token) return setShowConnect(true)
                setBusy(true)
                setError('')
                try { await refreshData(token, page) } catch (reason) { setError(reason instanceof Error ? reason.message : t('Не удалось загрузить страницу.')) } finally { setBusy(false) }
              }}
              onConnect={() => setShowConnect(true)}
              onGoProcesses={() => goTo('processes')}
            />
          )}
          {screen === 'instances' && (
            <section className="panel instance-panel">
              <div className="panel-heading"><div><h2>{t('Поиск экземпляра')}</h2><p>{t('Доступ предоставляется инициатору или участнику задачи в своём tenant.')}</p></div><div className="panel-heading-icon"><Activity size={19} /></div></div>
              <form className="instance-search" onSubmit={findInstance}>
                <label className="field"><span>{t('Идентификатор экземпляра')}</span><div className="search-field"><Search size={17} /><input value={instanceId} onChange={(event) => setInstanceId(event.target.value)} placeholder={t('Вставьте ID процесса')} required /></div><small>{t('ID показывается после запуска процесса и в списке «Мои задачи» (строка «Экземпляр»).')}</small></label>
                <button className="button button-primary" type="submit" disabled={!token || busy}><Search size={16} />{t('Найти')}</button>
              </form>
              {!token && <ConnectHint onClick={() => setShowConnect(true)} />}
              {instance && <InstanceCard instance={instance} />}
              {token && instance && <InstanceDiagram key={instance.id} token={token} instanceId={instance.id} />}
              {token && instance && <InstanceFiles key={`files-${instance.id}`} token={token} instanceId={instance.id} />}
              {token && !instance && <div className="empty-state"><div className="empty-icon"><Activity size={22} /></div><h3>{t('Введите ID экземпляра')}</h3><p>{t('Если у вас есть доступ к этому процессу, здесь отобразится его текущее состояние.')}</p><button className="button button-secondary" onClick={() => goTo('tasks')}>{t('Взять ID из моих задач')}</button></div>}
            </section>
          )}
          {screen === 'audit' && <AuditScreen token={token} onConnect={() => setShowConnect(true)} />}
          {screen === 'profile' && <ProfilePage key={token} token={token} session={profile} onConnect={() => setShowConnect(true)} onOpenTasks={() => goTo('tasks')} onOpenInstance={(id) => void openInstance(id)} onOpenPlans={() => goTo('plans')} />}
          {screen === 'plans' && <PlansPage key={token} token={token} onConnect={() => setShowConnect(true)} />}
          {screen === 'analytics' && <AnalyticsDashboard token={token} onConnect={() => setShowConnect(true)} />}
        </div>
        <footer className="app-footer"><span>Flowspace · BPMN Process Platform</span><span>{t('Учебный прототип')}</span></footer>
      </main>

      {showHelp && <HelpDialog connected={Boolean(token)} hasDefinitions={definitions.length > 0} onClose={() => setShowHelp(false)} onConnect={() => setShowConnect(true)} onNavigate={goTo} />}
      {showTemplates && <TemplatesDialog onClose={() => setShowTemplates(false)} onOpen={(template) => void openTemplate(template)} />}
      {showConnect && (
        <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setShowConnect(false) }}>
          <section className="modal connect-modal" role="dialog" aria-modal="true" aria-labelledby="connect-title">
            <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={() => setShowConnect(false)}><X size={18} /></button>
            <div className="modal-icon"><LockKeyhole size={21} /></div>
            <h2 id="connect-title">{t('Подключение к API')}</h2>
            <p className="modal-description">{basicAuthEnabled ? t('Войдите локальной учетной записью backend.') : <>{t('Введите access token, выданный настроенным Keycloak. Для этого backend требуются claims')} <code>sub</code> {t('и')} <code>tenant_id</code>.</>}</p>
            {error && <div className="connect-error" role="alert">{error}</div>}
            <form onSubmit={connect}>
              {oidcManager && !basicAuthEnabled && <button className="button button-primary button-full" type="button" onClick={() => {
                void oidcManager.signinRedirect().catch((reason: unknown) => {
                  setError(reason instanceof Error ? reason.message : t('Не удалось начать вход OIDC.'))
                })
              }}><LockKeyhole size={16} />{t('Войти через Keycloak')}</button>}
              {basicAuthEnabled ? <>
                <label className="field"><span>{t('Логин')}</span><input autoComplete="username" value={usernameDraft} onChange={(event) => { setUsernameDraft(event.target.value); setError('') }} /></label>
                <label className="field"><span>{t('Пароль')}</span><input type="password" autoComplete="current-password" value={passwordDraft} onChange={(event) => { setPasswordDraft(event.target.value); setError('') }} /></label>
                <div className="security-note"><ShieldCheck size={16} /><span>{t('Локальные учетные данные используются только в памяти вкладки.')}</span></div>
              </> : <>
                <label className="field"><span>Access token</span><input type="password" autoComplete="off" value={tokenDraft} onChange={(event) => { setTokenDraft(event.target.value); setError('') }} placeholder="eyJ…" /></label>
                <div className="security-note"><ShieldCheck size={16} /><span>{t('OIDC-токен хранится в памяти вкладки; состояние PKCE — в sessionStorage. Вставленный вручную токен не сохраняется.')}</span></div>
              </>}
              <button className="button button-primary button-full" type="submit" disabled={busy}>{busy ? <RefreshCw size={16} className="spin" /> : <ArrowRight size={16} />}{busy ? t('Проверка…') : t('Подключиться')}</button>
              <button className="text-button button-full" type="button" onClick={() => { setShowConnect(false); setNotice(t('Редактор доступен без API; для чтения и публикации процессов нужен действующий access token.')) }}>{t('Продолжить в автономном режиме')}</button>
            </form>
            <div className="modal-footnote">{oidcManager ? t('Вход выполняется через Authorization Code + PKCE. Ручной ввод токена оставлен для локальной отладки.') : t('Настройте VITE_OIDC_AUTHORITY и VITE_OIDC_CLIENT_ID для входа через Keycloak; ручной ввод токена доступен для локальной отладки.')}</div>
          </section>
        </div>
      )}

      {selectedDefinition && (
        <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setSelectedDefinition(null) }}>
          <section className="modal action-modal" role="dialog" aria-modal="true" aria-labelledby="start-title">
            <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={() => setSelectedDefinition(null)}><X size={18} /></button>
            <div className="modal-icon modal-icon-green"><Play size={19} /></div>
            <h2 id="start-title">{t('Запустить процесс')}</h2>
            <p className="modal-description"><strong>{selectedDefinition.name}</strong><br /><span className="mono-text">{selectedDefinition.key}</span> · {t('версия {version}', { version: selectedDefinition.version })}</p>
            <form onSubmit={startProcess}>
              <label className="field"><span>{t('Бизнес-ключ')} <em>{t('необязательно')}</em></span><input value={startBusinessKey} onChange={(event) => setStartBusinessKey(event.target.value)} maxLength={255} placeholder={t('Например, REQ-2026-001')} /><small>{t('Ваша метка запуска, например номер заявки. Помогает найти запуск позже. Можно оставить пустым.')}</small></label>
              {selectedDefinition.startFormFields.length
                ? <DynamicForm fields={selectedDefinition.startFormFields} values={startFormValues} onChange={setStartFormValues} />
                : <><VariablesEditor rows={startRows} onChange={setStartRows} /><div className="form-note">{t('Для этой BPMN-диаграммы поля не заданы; при необходимости добавьте переменные вручную.')}</div></>}
              <div className="modal-actions"><button className="button button-secondary" type="button" onClick={() => setSelectedDefinition(null)}>{t('Отмена')}</button><button className="button button-primary" type="submit" disabled={busy}>{busy ? t('Запуск…') : t('Запустить процесс')}</button></div>
            </form>
          </section>
        </div>
      )}

      {selectedTask && (
        <div className="modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setSelectedTask(null) }}>
          <section className="modal action-modal" role="dialog" aria-modal="true" aria-labelledby="complete-title">
            <button className="icon-button modal-close" aria-label={t('Закрыть')} onClick={() => setSelectedTask(null)}><X size={18} /></button>
            <div className="modal-icon modal-icon-green"><Check size={20} /></div>
            <h2 id="complete-title">{t('Выполнить задачу')}</h2>
            <p className="modal-description"><strong>{selectedTask.name}</strong><br />{t('Экземпляр')} <span className="mono-text">{selectedTask.processInstanceId}</span></p>
            <form onSubmit={completeTask}>
              {selectedTask.formFields.length
                ? <DynamicForm fields={selectedTask.formFields} values={taskFormValues} onChange={setTaskFormValues} />
                : <VariablesEditor rows={taskRows} onChange={setTaskRows} loading={taskRowsLoading} decisionButtons />}
              <div className="form-note">{t('Заполните поля и нажмите «Подтвердить выполнение». Если пишет, что задача не ваша, вернитесь в «Мои задачи» и нажмите «Взять себе».')}</div>
              <div className="modal-actions"><button className="button button-secondary" type="button" onClick={() => setSelectedTask(null)}>{t('Отмена')}</button><button className="button button-primary" type="submit" disabled={busy}>{busy ? t('Сохранение…') : t('Подтвердить выполнение')}</button></div>
            </form>
            {token && <TaskCollaboration key={selectedTask.id} token={token} task={selectedTask} onReassigned={(message) => void reassigned(message)} />}
          </section>
        </div>
      )}
    </div>
  )
}

function DynamicForm({
  fields,
  values,
  onChange,
}: {
  fields: FormField[]
  values: Record<string, FormValue>
  onChange: (values: Record<string, FormValue>) => void
}) {
  const update = (id: string, value: FormValue) => onChange({ ...values, [id]: value })
  return <div className="dynamic-form">{fields.map((field) => {
    const value = values[field.id]
    const label = <span>{field.label}{field.required && <em>{t('обязательно')}</em>}</span>
    if (field.type === 'file') {
      return <div className="form-note" key={field.id}>{t('{label}: файловая загрузка не настроена.', { label: field.label })}</div>
    }
    if (field.options.length) {
      const selected = field.options.find((option) => Object.is(option, value))
      return <label className="field" key={field.id}>{label}<select
        value={selected === undefined ? '' : JSON.stringify(selected)}
        required={field.required}
        onChange={(event) => {
          const option = field.options.find((item) => JSON.stringify(item) === event.target.value)
          if (option !== undefined) update(field.id, option)
          else onChange({ ...values, [field.id]: '' })
        }}
      ><option value="">{t('Выберите значение')}</option>{field.options.map((option) => <option key={JSON.stringify(option)} value={JSON.stringify(option)}>{String(option)}</option>)}</select></label>
    }
    if (field.type === 'boolean') {
      return <label className="field dynamic-checkbox" key={field.id}><input
        type="checkbox"
        checked={value === true}
        onChange={(event) => update(field.id, event.target.checked)}
      />{label}</label>
    }
    const inputType = field.type === 'date' ? 'date' : field.type === 'number' || field.type === 'integer' ? 'number' : 'text'
    return <label className="field" key={field.id}>{label}<input
      type={inputType}
      required={field.required}
      minLength={field.type === 'string' ? field.minLength : undefined}
      maxLength={field.type === 'string' ? field.maxLength : undefined}
      min={field.type === 'number' || field.type === 'integer' ? field.minimum : undefined}
      max={field.type === 'number' || field.type === 'integer' ? field.maximum : undefined}
      step={field.type === 'integer' ? 1 : field.type === 'number' ? 'any' : undefined}
      value={value === undefined || typeof value === 'boolean' ? '' : String(value)}
      onChange={(event) => update(field.id, event.target.value)}
    /></label>
  })}</div>
}

function ConnectHint({ onClick }: { onClick: () => void }) {
  return <div className="connect-hint"><LockKeyhole size={18} /><div><strong>{t('Подключите backend API')}</strong><span>{t('Нужен действующий access token, выданный Keycloak.')}</span></div><button className="button button-secondary button-small" onClick={onClick}>{t('Подключить')}</button></div>
}

function Overview({
  connected,
  definitions,
  tasks,
  overdueTotal,
  onConnect,
  onNavigate,
  onStart,
  onComplete,
}: {
  connected: boolean
  definitions: ProcessDefinition[]
  tasks: ProcessTask[]
  overdueTotal: number
  onConnect: () => void
  onNavigate: (screen: Screen) => void
  onStart: (definition: ProcessDefinition) => void
  onComplete: (task: ProcessTask) => void
}) {
  return (
    <>
      <div className="quick-actions">
        <button className="quick-action" onClick={() => onNavigate('modeler')}><span className="quick-icon"><Workflow size={18} /></span><span><strong>{t('Создать процесс')}</strong><small>{t('Опишите словами или нарисуйте схему BPMN')}</small></span><ArrowRight size={16} /></button>
        <button className="quick-action" onClick={() => onNavigate('processes')}><span className="quick-icon"><Play size={18} /></span><span><strong>{t('Запустить процесс')}</strong><small>{t('Выберите опубликованный процесс в каталоге')}</small></span><ArrowRight size={16} /></button>
        <button className="quick-action" onClick={() => onNavigate('tasks')}><span className="quick-icon"><ListTodo size={18} /></span><span><strong>{t('Мои задачи')}</strong><small>{t('Задачи, назначенные вам')}</small></span><ArrowRight size={16} /></button>
      </div>

      {!connected && <ConnectHint onClick={onConnect} />}

      <Onboarding connected={connected} hasDefinitions={definitions.length > 0} onConnect={onConnect} onNavigate={onNavigate} />

      <div className="section-heading"><div><h2>{t('Рабочая сводка')}</h2><p>{t('Данные вашего рабочего пространства')}</p></div><button className="link-button" onClick={() => onNavigate('processes')}>{t('Все процессы')} <ArrowRight size={15} /></button></div>
      <div className="stats-grid">
        <StatCard label={t('Опубликованные процессы')} value={connected ? String(definitions.length) : '—'} icon={<GitBranch size={19} />} tone="blue" trend={t('В вашем tenant')} />
        <StatCard label={t('Мои задачи')} value={connected ? String(tasks.length) : '—'} icon={<ListTodo size={19} />} tone="amber" trend={t('Текущая страница')} />
        <StatCard label={t('Просрочено (SLA)')} value={connected ? String(overdueTotal) : '—'} icon={<AlarmClock size={19} />} tone={overdueTotal > 0 ? 'red' : 'blue'} trend={t('Срок задачи истёк')} />
      </div>

      <div className="dashboard-grid">
        <section className="panel dashboard-panel">
          <div className="panel-heading"><div><h2>{t('Недавние процессы')}</h2><p>{t('Доступные определения в вашем tenant')}</p></div><button className="icon-button" aria-label={t('Открыть список процессов')} onClick={() => onNavigate('processes')}><MoreHorizontal size={19} /></button></div>
          {connected && definitions.length > 0 ? <div className="recent-list">{definitions.slice(0, 4).map((definition) => <div className="recent-item" key={definition.id}><div className="process-icon"><Workflow size={17} /></div><div className="recent-copy"><strong>{definition.name}</strong><span>{definition.key} · {t('версия {version}', { version: definition.version })}</span></div><button className="icon-button recent-play" aria-label={t('Запустить {name}', { name: definition.name })} onClick={() => onStart(definition)}><Play size={15} /></button></div>)}</div> : <EmptyInline connected={connected} text={t('Опубликованные процессы появятся здесь.')} />}
          <button className="panel-footer-link" onClick={() => onNavigate('processes')}>{t('Открыть каталог')} <ArrowRight size={15} /></button>
        </section>
        <section className="panel dashboard-panel">
          <div className="panel-heading"><div><h2>{t('Мои задачи')}</h2><p>{t('Назначенные вам задачи Flowable')}</p></div><span className="soft-count">{connected ? tasks.length : '—'}</span></div>
          {connected && tasks.length > 0 ? <div className="recent-list">{tasks.slice(0, 4).map((task) => <div className="recent-item task-recent" key={task.id}><div className={`task-priority-dot ${task.overdue ? 'task-dot-overdue' : ''}`} /><div className="recent-copy"><strong>{task.name}</strong><span>{task.overdue ? `${t('Просрочена')} · ` : task.claimable ? `${t('Не взята')} · ` : ''}{t('Экземпляр {id}', { id: `${task.processInstanceId.slice(0, 12)}…` })}</span></div><button className="text-button task-open" onClick={() => onComplete(task)}>{t('Открыть')}</button></div>)}</div> : <EmptyInline connected={connected} text={t('Назначенные вам задачи появятся здесь.')} />}
          <button className="panel-footer-link" onClick={() => onNavigate('tasks')}>{t('Перейти во входящие')} <ArrowRight size={15} /></button>
        </section>
      </div>

      <div className="stage-note"><div className="stage-note-icon"><FileCode2 size={18} /></div><div><strong>{t('Работа с процессами')}</strong><span>{t('Поля форм приходят из BPMN metadata. Фактические длительности доступны в разделе аналитики, а сроки задач (SLA) задаются в редакторе или описании процесса.')}</span></div><button className="text-button" onClick={() => onNavigate('analytics')}>{t('Открыть аналитику')} <ArrowRight size={15} /></button></div>
    </>
  )
}

function StatCard({ label, value, icon, tone, trend }: { label: string; value: string; icon: ReactNode; tone: string; trend: string }) {
  return <div className="stat-card"><div className="stat-top"><span>{label}</span><div className={`stat-icon stat-${tone}`}>{icon}</div></div><div className="stat-value">{value}</div><div className="stat-trend">{trend}</div></div>
}

function EmptyInline({ connected, text }: { connected: boolean; text: string }) {
  return <div className="empty-inline"><div className="empty-inline-icon">{connected ? <Workflow size={19} /> : <LockKeyhole size={18} />}</div><span>{connected ? text : t('Подключите API, чтобы загрузить данные.')}</span></div>
}

function Processes({
  connected,
  definitions,
  query,
  onQueryChange,
  onStart,
  onModel,
  onConnect,
}: {
  connected: boolean
  definitions: ProcessDefinition[]
  query: string
  onQueryChange: (value: string) => void
  onStart: (definition: ProcessDefinition) => void
  onModel: () => void
  onConnect: () => void
}) {
  return (
    <section className="panel table-panel">
      <div className="panel-heading list-heading"><div><h2>{t('Каталог процессов')}</h2><p>{connected ? t('{count} определений в текущем tenant', { count: definitions.length }) : t('Подключите API, чтобы получить список')}</p></div><button className="button button-secondary button-small" onClick={onModel}><Plus size={15} />{t('Моделировать')}</button></div>
      <div className="table-toolbar"><label className="search-field"><Search size={16} /><input value={query} onChange={(event) => onQueryChange(event.target.value)} placeholder={t('Поиск по названию или ключу')} /></label></div>
      {!connected ? <ConnectHint onClick={onConnect} /> : definitions.length === 0 ? <div className="empty-state"><div className="empty-icon"><GitBranch size={22} /></div><h3>{query ? t('Ничего не найдено') : t('Пока нет опубликованных процессов')}</h3><p>{query ? t('Измените поисковый запрос.') : t('Создайте BPMN-схему и опубликуйте её в текущем tenant.')}</p><button className="button button-primary" onClick={onModel}><Plus size={16} />{t('Создать процесс')}</button></div> : (
        <div className="table-scroll"><table className="catalog-table"><thead><tr><th>{t('Название')}</th><th>{t('Ключ')}</th><th>{t('Версия')}</th><th>Tenant</th><th /></tr></thead><tbody>
          {definitions.map((definition) => <tr key={definition.id}><td><div className="table-process"><div className="process-icon"><Workflow size={16} /></div><strong>{definition.name}</strong></div></td><td><span className="mono-badge">{definition.key}</span></td><td><span className="version-pill">v{definition.version}</span></td><td><span className="tenant-value">{definition.tenantId}</span></td><td><button className="button button-tonal button-small" onClick={() => onStart(definition)}><Play size={14} />{t('Запустить')}</button></td></tr>)}
        </tbody></table></div>
      )}
      <div className="table-foot"><span>{t('Публикация новой версии выполняется из редактора BPMN.')}</span><button className="text-button" onClick={onModel}>{t('Открыть редактор')} <ArrowRight size={14} /></button></div>
    </section>
  )
}

function Tasks({
  token,
  connected,
  page: inboxPage,
  pageIndex: inboxPageIndex,
  busy,
  onComplete,
  onClaim,
  onPageChange,
  onConnect,
  onGoProcesses,
}: {
  token: string
  connected: boolean
  page: TaskPage | null
  pageIndex: number
  busy: boolean
  onComplete: (task: ProcessTask) => void
  onClaim: (task: ProcessTask, release: boolean) => void
  onPageChange: (page: number) => void
  onConnect: () => void
  onGoProcesses: () => void
}) {
  const [query, setQuery] = useState('')
  const [searchIndex, setSearchIndex] = useState(0)
  const [found, setFound] = useState<{ key: string; page: TaskPage | null; error: string } | null>(null)
  const searchText = query.trim()
  const searchKey = `${searchIndex}:${searchText}`

  // The search runs on the server over all pages. A refreshed inbox (claim, completion) repeats it.
  useEffect(() => {
    if (!token || !searchText) return
    const request = { active: true }
    const timer = window.setTimeout(() => {
      api.listTasks(token, searchIndex, 20, searchText)
        .then((result) => { if (request.active) setFound({ key: searchKey, page: result, error: '' }) })
        .catch((reason: unknown) => {
          const error = reason instanceof Error ? reason.message : t('Не удалось загрузить страницу.')
          if (request.active) setFound({ key: searchKey, page: null, error })
        })
    }, 300)
    return () => {
      request.active = false
      window.clearTimeout(timer)
    }
  }, [token, searchText, searchIndex, searchKey, inboxPage])

  const searching = Boolean(searchText)
  const current = searching && found?.key === searchKey ? found : null
  const page = searching ? current?.page ?? null : inboxPage
  const pageIndex = searching ? searchIndex : inboxPageIndex
  const changePage = searching ? setSearchIndex : onPageChange
  const tasks = page?.items ?? []

  return (
    <section className="panel table-panel">
      <div className="panel-heading list-heading"><div><h2>{t('Входящие задачи')}</h2><p>{connected ? t('Назначенные вам и доступные вашим группам задачи') : t('Список задач доступен после подключения API')}</p></div><span className="soft-count">{connected ? tasks.length : '—'}</span></div>
      {connected && (inboxPage?.overdueTotal ?? 0) > 0 && <div className="overdue-banner" role="status"><AlarmClock size={16} />{t('Просрочено задач: {count}. Срок (SLA) истёк — выполните их в первую очередь.', { count: inboxPage?.overdueTotal ?? 0 })}</div>}
      <div className="task-toolbar"><label className="search-field task-search"><Search size={15} /><input aria-label={t('Поиск задач')} value={query} onChange={(event) => { setQuery(event.target.value); setSearchIndex(0) }} maxLength={200} placeholder={t('Поиск по названию или ID')} /></label><span className="toolbar-note"><ShieldCheck size={15} />{t('Название задачи или полный ID')}</span></div>
      {!connected ? <ConnectHint onClick={onConnect} /> : searching && !current ? <div className="empty-inline" role="status"><span>{t('Ищем задачи…')}</span></div> : current?.error ? <div className="empty-inline" role="alert"><span>{current.error}</span></div> : searching && !tasks.length ? <div className="empty-inline"><span>{t('Задач по этому запросу не найдено.')}</span></div> : !tasks.length ? <div className="empty-state"><div className="empty-icon empty-icon-green"><CheckCircle2 size={23} /></div><h3>{t('Нет открытых задач')}</h3><p>{t('Задачи появятся здесь после запуска процессов — назначенные вам или доступные вашей группе.')}</p><button className="button button-primary" onClick={onGoProcesses}><Play size={16} />{t('Запустить процесс')}</button></div> : (
        <div className="task-list">{tasks.map((task) => <div className={`task-row ${task.overdue ? 'task-row-overdue' : ''}`} key={task.id}><div className="task-avatar">{task.name.slice(0, 1).toLocaleUpperCase()}</div><div className="task-main"><strong>{task.name}</strong><span>{t('Экземпляр')} <code>{task.processInstanceId}</code></span>{task.candidateGroups.length > 0 && <span className="task-groups"><Users size={12} />{t('Группа: {groups}', { groups: task.candidateGroups.join(', ') })}</span>}{task.owner && task.owner !== task.assignee && <span className="task-groups"><UserRoundCheck size={12} />{t('Делегировал: {name}', { name: task.ownerName || task.owner })}</span>}{task.escalated && <span className="task-groups task-escalated"><TrendingUp size={12} />{t('Эскалирована')}</span>}</div><div className="task-date"><span>{t('Создана')}</span><strong>{formatDate(task.createdAt)}</strong></div>{task.dueDate ? <div className={`task-date task-due ${task.overdue ? 'task-due-overdue' : ''}`}><span>{t('Срок')}</span><strong>{formatDate(task.dueDate)}</strong><small>{formatRelative(task.dueDate)}</small></div> : <div className="task-date task-due"><span>{t('Срок')}</span><strong>—</strong></div>}{task.overdue ? <span className="status-pill status-overdue"><i />{t('Просрочена')}</span> : task.claimable ? <span className="status-pill status-pending"><i />{t('Не взята')}</span> : <span className="status-pill status-active"><i />{t('В работе')}</span>}{task.claimable ? <button className="button button-primary button-small" disabled={busy} onClick={() => onClaim(task, false)}><Hand size={14} />{t('Взять себе')}</button> : <div className="task-actions"><button className="button button-secondary button-small" onClick={() => onComplete(task)}>{t('Открыть задачу')} <ArrowRight size={14} /></button>{(task.candidateGroups.length > 0 || task.candidateUsers.length > 0) && <button className="icon-button" title={t('Вернуть в общий список')} aria-label={t('Вернуть в общий список')} disabled={busy} onClick={() => onClaim(task, true)}><Undo2 size={15} /></button>}</div>}</div>)}</div>
      )}
      {connected && page && <div className="pagination"><span>{t('Страница {page}', { page: pageIndex + 1 })}</span><div><button className="button button-secondary button-small" disabled={pageIndex === 0 || busy} onClick={() => changePage(pageIndex - 1)}><ArrowLeft size={14} />{t('Назад')}</button><button className="button button-secondary button-small" disabled={!page.hasNext || busy} onClick={() => changePage(pageIndex + 1)}>{t('Далее')}<ArrowRight size={14} /></button></div></div>}
    </section>
  )
}

function InstanceCard({ instance }: { instance: ProcessInstance }) {
  return <div className="instance-result"><div className="instance-result-heading"><div className="instance-result-icon"><Activity size={18} /></div><div><span>{t('Экземпляр процесса')}</span><h3>{instance.processDefinitionKey}</h3></div><span className={`status-pill ${instance.status === 'RUNNING' ? 'status-active' : 'status-complete'}`}><i />{instance.status === 'RUNNING' ? t('В работе') : t('Завершён')}</span></div><div className="instance-details"><div><span>{t('Идентификатор')}</span><code>{instance.id}</code></div><div><span>{t('Бизнес-ключ')}</span><strong>{instance.businessKey || t('Не задан')}</strong></div><div><span>Tenant</span><strong>{instance.tenantId}</strong></div></div></div>
}

export default App

import { useEffect, useRef, useState } from 'react'
import { ChevronDown, LockKeyhole, LogOut, UserRound } from 'lucide-react'
import { t } from './i18n'
import type { AuthSource, UserProfile, UserRole } from './userProfile'
import './profile.css'

// Russian translation keys, passed to t() during rendering.
const roleLabels: Record<UserRole, string> = {
  editor: 'Редактор процессов',
  viewer: 'Наблюдатель',
  unknown: 'Роль не определена',
}

const sourceLabels: Record<AuthSource, { short: string; full: string }> = {
  oidc: { short: 'Keycloak', full: 'Вход через Keycloak' },
  'manual-token': { short: 'Токен вручную', full: 'Access token введён вручную' },
  demo: { short: 'Демо', full: 'Демо-режим без Keycloak (Basic Auth)' },
  basic: { short: 'Локальный вход', full: 'Локальная учётная запись (Basic Auth)' },
}

export default function ProfileMenu({ profile, onOpenProfile, onSignIn, onSignOut }: {
  /** null while nobody is signed in. */
  profile: UserProfile | null
  onOpenProfile: () => void
  onSignIn: () => void
  onSignOut: () => void
}) {
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    const outside = (event: Event) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false)
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      setOpen(false)
      triggerRef.current?.focus()
    }
    document.addEventListener('mousedown', outside)
    document.addEventListener('focusin', outside)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('mousedown', outside)
      document.removeEventListener('focusin', outside)
      document.removeEventListener('keydown', escape)
    }
  }, [open])

  const name = profile ? profile.name || t('Пользователь') : t('Гость')
  const subtitle = profile
    ? `${t(roleLabels[profile.role])} · ${t(sourceLabels[profile.source].short)}`
    : t('Вход не выполнен')
  const avatar = profile?.initials || <UserRound size={16} />

  const details: Array<{ label: string; value: string }> = profile ? [
    { label: t('Логин'), value: profile.username },
    { label: t('Эл. почта'), value: profile.email },
    { label: t('Роль'), value: t(roleLabels[profile.role]) },
    { label: t('Режим входа'), value: t(sourceLabels[profile.source].full) },
    { label: t('Роли в токене'), value: profile.roles.join(', ') },
    { label: 'Tenant', value: profile.tenantId },
  ].filter((item) => item.value) : []

  const run = (action: () => void) => {
    setOpen(false)
    action()
  }

  return (
    <div className="profile" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className="profile-trigger"
        aria-label={t('Профиль: {name}, {details}', { name, details: subtitle })}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <span className={`profile-avatar ${profile ? '' : 'profile-avatar-guest'}`} aria-hidden="true">{avatar}</span>
        <span className="profile-summary"><strong>{name}</strong><small>{subtitle}</small></span>
        <ChevronDown size={14} className="profile-chevron" aria-hidden="true" />
      </button>
      {open && (
        <div className="profile-panel" role="dialog" aria-label={t('Профиль')}>
          <header>
            <span className={`profile-avatar profile-avatar-large ${profile ? '' : 'profile-avatar-guest'}`} aria-hidden="true">{avatar}</span>
            <div><strong>{name}</strong><span>{subtitle}</span></div>
          </header>
          {details.length > 0 && (
            <dl>
              {details.map((item) => <div key={item.label}><dt>{item.label}</dt><dd>{item.value}</dd></div>)}
            </dl>
          )}
          {profile?.role === 'viewer' && <p className="profile-note">{t('Только просмотр: публиковать и запускать процессы, выполнять задачи и использовать AI-генерацию нельзя.')}</p>}
          {!profile && <p className="profile-note">{t('Войдите, чтобы увидеть свои данные и задачи.')}</p>}
          <footer>
            {profile && <button type="button" className="button button-primary button-full" onClick={() => run(onOpenProfile)}><UserRound size={15} />{t('Профиль и настройки')}</button>}
            {profile
              ? <button type="button" className="button button-secondary button-full" onClick={() => run(onSignOut)}><LogOut size={15} />{t('Выйти')}</button>
              : <button type="button" className="button button-primary button-full" onClick={() => run(onSignIn)}><LockKeyhole size={15} />{t('Войти')}</button>}
          </footer>
        </div>
      )}
    </div>
  )
}

import { useSyncExternalStore } from 'react'

/**
 * Minimal localisation without dependencies. The Russian text is the key: t('Мои задачи').
 * Kazakh and English translations live in ./locales/*.ts; a missing entry falls back to Russian.
 */
export type Lang = 'ru' | 'kk' | 'en'
export type Dictionary = Record<string, { kk: string; en: string }>

export const languages: Array<{ id: Lang; label: string; name: string }> = [
  { id: 'ru', label: 'RU', name: 'Русский' },
  { id: 'kk', label: 'ҚАЗ', name: 'Қазақша' },
  { id: 'en', label: 'EN', name: 'English' },
]

const STORAGE_KEY = 'flowspace.lang'

const modules = import.meta.glob<{ default: Dictionary }>('./locales/*.ts', { eager: true })
const dictionary: Dictionary = Object.assign({}, ...Object.values(modules).map((module) => module.default))

function isLang(value: unknown): value is Lang {
  return value === 'ru' || value === 'kk' || value === 'en'
}

function readStored(): Lang {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY)
    return isLang(stored) ? stored : 'ru'
  } catch {
    return 'ru' // storage may be unavailable (privacy mode)
  }
}

let current: Lang = readStored()
document.documentElement.lang = current
const listeners = new Set<() => void>()

export function getLang(): Lang {
  return current
}

export function setLang(lang: Lang) {
  if (lang === current) return
  current = lang
  document.documentElement.lang = lang
  try {
    window.localStorage.setItem(STORAGE_KEY, lang)
  } catch {
    // The choice then lasts until the page is reloaded.
  }
  listeners.forEach((listener) => listener())
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

export function useLang(): Lang {
  return useSyncExternalStore(subscribe, getLang)
}

/** BCP 47 tag for Intl date and number formatting. */
export function locale(): string {
  return current === 'kk' ? 'kk-KZ' : current === 'en' ? 'en-GB' : 'ru-RU'
}

/** Translates a Russian source string; {name} placeholders are replaced from params. */
export function t(source: string, params?: Record<string, string | number>): string {
  const text = current === 'ru' ? source : dictionary[source]?.[current] ?? source
  if (!params) return text
  return text.replace(/\{(\w+)\}/g, (match, name: string) => (name in params ? String(params[name]) : match))
}

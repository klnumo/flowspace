import { languages, setLang, t, useLang } from './i18n'

export default function LanguageSwitcher() {
  const lang = useLang()
  return (
    <div className="language-switcher" role="group" aria-label={t('Язык интерфейса')}>
      {languages.map((item) => (
        <button key={item.id} type="button" lang={item.id} title={item.name} aria-pressed={lang === item.id} onClick={() => setLang(item.id)}>
          {item.label}
        </button>
      ))}
    </div>
  )
}

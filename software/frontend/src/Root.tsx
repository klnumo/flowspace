import App from './App'
import { useLang } from './i18n'

/** Re-renders the whole interface when the language changes, keeping the session and screen state. */
export default function Root() {
  useLang()
  return <App />
}

import { UserManager, WebStorageStateStore, type StateStore } from 'oidc-client-ts'

class MemoryStateStore implements StateStore {
  private readonly values = new Map<string, string>()

  async set(key: string, value: string) {
    this.values.set(key, value)
  }

  async get(key: string) {
    return this.values.get(key) ?? null
  }

  async remove(key: string) {
    const value = this.values.get(key) ?? null
    this.values.delete(key)
    return value
  }

  async getAllKeys() {
    return [...this.values.keys()]
  }
}

export function createOidcManager() {
  const authority = import.meta.env.VITE_OIDC_AUTHORITY
  const clientId = import.meta.env.VITE_OIDC_CLIENT_ID
  if (!authority || !clientId) return null

  const callbackUri = import.meta.env.VITE_OIDC_REDIRECT_URI || `${window.location.origin}/auth/callback`

  return new UserManager({
    authority,
    client_id: clientId,
    redirect_uri: callbackUri,
    post_logout_redirect_uri:
      import.meta.env.VITE_OIDC_POST_LOGOUT_REDIRECT_URI || window.location.origin,
    response_type: 'code',
    scope: 'openid profile',
    automaticSilentRenew: false,
    stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
    userStore: new MemoryStateStore(),
  })
}

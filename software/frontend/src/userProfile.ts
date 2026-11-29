/**
 * Who is signed in, derived from the credential the app already holds. Used for display only:
 * the token signature is not checked here, access rights are enforced by the backend.
 */
export type AuthSource = 'oidc' | 'manual-token' | 'demo' | 'basic'
export type UserRole = 'editor' | 'viewer' | 'unknown'

export interface UserProfile {
  source: AuthSource
  /** Display name; empty when the token carries no readable name. */
  name: string
  username: string
  email: string
  tenantId: string
  role: UserRole
  /** Realm roles from the token without Keycloak's technical ones. */
  roles: string[]
  initials: string
}

const WRITE_ROLE = 'process:write'
const TECHNICAL_ROLES = new Set(['offline_access', 'uma_authorization'])

function text(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function strings(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : []
}

function decodeBase64(value: string): string {
  const bytes = Uint8Array.from(atob(value), (char) => char.charCodeAt(0))
  return new TextDecoder().decode(bytes)
}

function decodeJwtClaims(token: string): Record<string, unknown> | null {
  const payload = token.split('.')[1]
  if (!payload) return null
  try {
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/')
    const claims: unknown = JSON.parse(decodeBase64(base64.padEnd(Math.ceil(base64.length / 4) * 4, '=')))
    return claims && typeof claims === 'object' && !Array.isArray(claims) ? claims as Record<string, unknown> : null
  } catch {
    return null
  }
}

/** Two letters: first and last name when there are two words, otherwise the first two characters. */
export function initialsOf(...candidates: string[]): string {
  const value = candidates.find((candidate) => candidate.trim()) ?? ''
  const words = value.split('@')[0].split(/[\s._-]+/).filter(Boolean)
  const letters = words.length > 1
    ? [Array.from(words[0])[0], Array.from(words[words.length - 1])[0]]
    : Array.from(words[0] ?? '').slice(0, 2)
  return letters.join('').toLocaleUpperCase()
}

/** The local Basic Auth account of the backend always has process:write (see SecurityConfiguration). */
function basicProfile(credential: string, source: AuthSource): UserProfile {
  let username = ''
  try {
    username = atob(credential.slice('Basic '.length)).split(':')[0]
  } catch {
    // A malformed header is shown as an unnamed user.
  }
  return {
    source, name: username, username, email: '', tenantId: '', role: 'editor', roles: [],
    initials: initialsOf(username),
  }
}

export function readUserProfile(credential: string, source: AuthSource): UserProfile {
  if (credential.startsWith('Basic ')) return basicProfile(credential, source)

  const claims = decodeJwtClaims(credential)
  if (!claims) {
    return { source, name: '', username: '', email: '', tenantId: '', role: 'unknown', roles: [], initials: '' }
  }
  const realmAccess = claims.realm_access as { roles?: unknown } | null | undefined
  const realmRoles = strings(realmAccess?.roles)
  // The backend grants write access for either the realm role or the OAuth scope.
  const scopes = [...text(claims.scope).split(' '), ...strings(claims.scp)]
  const username = text(claims.preferred_username)
  const fullName = [text(claims.given_name), text(claims.family_name)].filter(Boolean).join(' ')
  const name = text(claims.name) || fullName || username
  return {
    source,
    name,
    username,
    email: text(claims.email),
    tenantId: text(claims.tenant_id),
    role: realmRoles.includes(WRITE_ROLE) || scopes.includes(WRITE_ROLE) ? 'editor' : 'viewer',
    roles: realmRoles.filter((role) => !TECHNICAL_ROLES.has(role) && !role.startsWith('default-roles-')).sort(),
    initials: initialsOf(name, text(claims.email)),
  }
}

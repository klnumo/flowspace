const CACHE_NAME = 'flowspace-shell-v2'
const SHELL_URLS = ['/', '/manifest.webmanifest', '/pwa-icon.svg']
// Served by other applications on the same domain (API, Keycloak, actuator): never cached or replaced by the shell.
const BYPASS_PREFIXES = ['/api/', '/realms/', '/resources/', '/actuator/']

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    // "reload" skips the HTTP cache: the shell must list the assets of the current release.
    const response = await fetch('/', { cache: 'reload' })
    if (!response.ok) throw new Error(`Could not load the app shell (${response.status}).`)
    const html = await response.text()
    const assets = [...html.matchAll(/(?:src|href)="([^"]*\/assets\/[^"]+)"/g)]
      .map((match) => new URL(match[1], self.location.origin).pathname)
    const cache = await caches.open(CACHE_NAME)
    await cache.addAll([...SHELL_URLS, ...assets])
    await self.skipWaiting()
  })())
})

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((key) => key.startsWith('flowspace-') && key !== CACHE_NAME)
        .map((key) => caches.delete(key))))
      .then(() => self.clients.claim()),
  )
})

self.addEventListener('fetch', (event) => {
  const request = event.request
  const url = new URL(request.url)
  if (request.method !== 'GET' || url.origin !== self.location.origin
    || BYPASS_PREFIXES.some((prefix) => url.pathname.startsWith(prefix))) return

  if (request.mode === 'navigate') {
    // Network first. Only a successful HTML page replaces the stored shell, never an error page.
    event.respondWith(fetch(request).then((response) => {
      if (response.ok && response.headers.get('content-type')?.includes('text/html')) {
        const copy = response.clone()
        void caches.open(CACHE_NAME).then((cache) => cache.put('/', copy))
      }
      return response
    }).catch(async () => (await caches.match('/')) ?? Response.error()))
    return
  }

  if (url.pathname.startsWith('/assets/')) {
    event.respondWith(caches.match(request).then((cached) => cached ?? fetch(request).then((response) => {
      if (response.ok) {
        const copy = response.clone()
        void caches.open(CACHE_NAME).then((cache) => cache.put(request, copy))
      }
      return response
    })))
  }
})

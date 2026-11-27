// Minimal Service Worker for installability (PWA) and fast static icon caching.
const CACHE_NAME = 'sc-panel-v1';

self.addEventListener('install', (event) => {
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  // Never intercept API calls, SSE streams, video/Range requests or auth endpoints.
  if (
    url.origin !== self.location.origin ||
    url.pathname.startsWith('/api/') ||
    req.headers.has('range')
  ) {
    return;
  }
});

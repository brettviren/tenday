// Caches the app itself so it opens offline. Forecasts are kept by the page in localStorage.
const CACHE = 'tenday-3';
const SHELL = ['./', 'manifest.webmanifest', 'icon-180.png', 'icon-192.png', 'icon-512.png', 'icon-maskable.png'];
self.addEventListener('install', e => e.waitUntil(
  caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(
  caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('tenday-') && k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim())));
// Serve from cache, refresh the cache in the background: edits appear on the second open.
self.addEventListener('fetch', e => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== location.origin) return;
  const key = e.request.mode === 'navigate' ? './' : e.request;
  const fresh = caches.open(CACHE).then(c => fetch(e.request).then(r => {
    if (r.ok && !r.redirected) return c.put(key, r.clone()).then(() => r);
    return r;
  }));
  e.waitUntil(fresh.catch(() => {}));
  e.respondWith(caches.match(key).then(hit => hit || fresh));
});

/* KALENDAR MALAYSIA service worker
   Versi app: 1.2.1
   Naikkan VERSION setiap kali index.html dikemas kini. */

const VERSION = '1.2.1';
const CACHE_PREFIX = 'kalendar-malaysia-';
const CACHE_NAME = CACHE_PREFIX + 'v' + VERSION;

const CORE_FILES = [
  './index.html'
];

const OPTIONAL_FILES = [
  './',
  './manifest.json',
  './icon-192.png',
  './icon-512.png',
  './maskable-512.png',
  './apple-touch-icon.png',
  './favicon-32.png',
  './favicon-16.png'
];

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);

    // index.html wajib berjaya disimpan untuk mod luar talian.
    await cache.add(new Request('./index.html', { cache: 'reload' }));

    // Fail sokongan lain tidak menggagalkan pemasangan jika ada yang tiada.
    await Promise.allSettled(
      OPTIONAL_FILES.map(url => cache.add(new Request(url, { cache: 'reload' })))
    );

    await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    const names = await caches.keys();
    await Promise.all(
      names
        .filter(name => name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME)
        .map(name => caches.delete(name))
    );
    await self.clients.claim();
  })());
});

function bolehSimpan(response) {
  return response && response.ok && (response.type === 'basic' || response.type === 'default');
}

async function simpanDalamCache(request, response) {
  if (!bolehSimpan(response)) return;
  const cache = await caches.open(CACHE_NAME);
  await cache.put(request, response.clone());
}

async function navigationNetworkFirst(request) {
  const cache = await caches.open(CACHE_NAME);
  try {
    const response = await fetch(request);
    if (bolehSimpan(response)) {
      await cache.put('./index.html', response.clone());
    }
    return response;
  } catch (error) {
    const cached = await cache.match('./index.html', { ignoreSearch: true });
    if (cached) return cached;
    throw error;
  }
}

async function staleWhileRevalidate(request) {
  const cache = await caches.open(CACHE_NAME);
  const cached = await cache.match(request, { ignoreSearch: true });

  const network = fetch(request)
    .then(async response => {
      await simpanDalamCache(request, response);
      return response;
    })
    .catch(() => null);

  return cached || network.then(response => {
    if (response) return response;
    throw new Error('Tiada sambungan dan fail tiada dalam cache.');
  });
}

async function networkFirst(request) {
  const cache = await caches.open(CACHE_NAME);
  try {
    const response = await fetch(request);
    await simpanDalamCache(request, response);
    return response;
  } catch (error) {
    const cached = await cache.match(request, { ignoreSearch: true });
    if (cached) return cached;
    throw error;
  }
}

self.addEventListener('fetch', event => {
  const { request } = event;

  if (request.method !== 'GET') return;

  const url = new URL(request.url);

  // Data JAKIM dan permintaan luar lain dibiarkan terus ke rangkaian.
  // App sendiri menyimpan data waktu solat yang telah diambil.
  if (url.origin !== self.location.origin) return;

  // Jangan cache fail service worker itu sendiri.
  if (url.pathname.endsWith('/sw.js')) return;

  if (request.mode === 'navigate') {
    event.respondWith(navigationNetworkFirst(request));
    return;
  }

  const staticDestinations = ['style', 'script', 'image', 'font', 'manifest'];
  const staticExtension = /\.(?:css|js|json|png|jpe?g|webp|svg|ico|woff2?)$/i.test(url.pathname);

  if (staticDestinations.includes(request.destination) || staticExtension) {
    event.respondWith(staleWhileRevalidate(request));
    return;
  }

  event.respondWith(networkFirst(request));
});

self.addEventListener('message', event => {
  if (event.data && event.data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  }
});

// Tekan notifikasi peringatan solat akan fokus atau buka semula app.
self.addEventListener('notificationclick', event => {
  event.notification.close();
  const targetUrl = new URL('./index.html?view=prayer', self.registration.scope).href;

  event.waitUntil((async () => {
    const clients = await self.clients.matchAll({
      type: 'window',
      includeUncontrolled: true
    });

    for (const client of clients) {
      if (client.url.startsWith(self.registration.scope) && 'focus' in client) {
        if ('navigate' in client) {
          try { await client.navigate(targetUrl); } catch (error) {}
        }
        return client.focus();
      }
    }

    if (self.clients.openWindow) {
      return self.clients.openWindow(targetUrl);
    }
  })());
});

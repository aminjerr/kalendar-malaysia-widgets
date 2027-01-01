// Copy the existing PWA into www/ for Capacitor and inject the widget
// bridge. The source PWA folder (GitHub Pages) is never modified.
// Usage: node scripts/sync-pwa.mjs [path-to-pwa-folder]   (default: pwa-source)
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const src = process.argv[2] || 'pwa-source';
const www = 'www';
if (!existsSync(join(src, 'index.html'))) {
  console.error(`PWA not found at ${src}. Pass the folder containing index.html.`);
  process.exit(1);
}
rmSync(www, { recursive: true, force: true });
mkdirSync(www, { recursive: true });
cpSync(src, www, { recursive: true, filter: (p) => !p.endsWith('.zip') });

let html = readFileSync(join(www, 'index.html'), 'utf8');
const bridge = readFileSync('pwa/widget-bridge.js', 'utf8');

// Native copy only: do not register the service worker inside the WebView,
// otherwise an old shell can be served after an app update.
html = html.replace(
  "navigator.serviceWorker.register('sw.js')",
  "window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform() ? Promise.reject(new Error('native')) : navigator.serviceWorker.register('sw.js')"
);

// Native copy only: remove external Cloudflare Web Analytics beacon so the
// standalone offline APK makes zero unnecessary third-party requests.
html = html.replace(
  /<!-- Cloudflare Web Analytics -->[\s\S]*?<!-- End Cloudflare Web Analytics -->\s*/i,
  ''
);

if (!html.includes('id="km-widget-bridge"')) {
  html = html.replace('</body>', `<script id="km-widget-bridge">\n${bridge}\n</script>\n</body>`);
}
writeFileSync(join(www, 'index.html'), html);
console.log(`www/ ready from ${src} (bridge injected, SW disabled, external analytics stripped).`);

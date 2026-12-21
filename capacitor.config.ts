import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'my.kalendarmalaysia.app',
  appName: 'KALENDAR MALAYSIA',
  webDir: 'www',
  backgroundColor: '#0b2a6b',
  android: {
    // Widget deep links use the kalendar:// scheme; the WebView itself
    // stays on the bundled www copy so the app works fully offline.
    allowMixedContent: false,
  },
  ios: {
    contentInset: 'always',
    limitsNavigationsToAppBoundDomains: true,
  },
};

export default config;

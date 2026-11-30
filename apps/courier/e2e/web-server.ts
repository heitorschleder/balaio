/** The web build (npm run export:web), served for the e2e tests and the demo recording. */
export const WEB_URL = 'http://localhost:8424';

export const webServer = {
  command: 'npx serve --single --no-clipboard --listen 8424 dist',
  url: WEB_URL,
  reuseExistingServer: !process.env.CI,
};

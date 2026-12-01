// Renders the app icon, the Android adaptive icon layers, the favicon and the splash image from the
// Balaio mark (src/ui/BalaioMark.tsx, same paths as the web app), with the Chromium Playwright installs
// for the e2e tests. Run from apps/courier: `node scripts/app-icons.mjs`. Same input, same files.
import { writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { chromium } from '@playwright/test';

const ASSETS = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../assets');

// Tokens from src/theme.ts (the splash background, colors.bg, is set in app.json).
const ACCENT = '#8a4a10';
const WHITE = '#ffffff';

const MARK_PATHS = [
  'M7 9.5a5 5 0 0 1 10 0',
  'M3 9.5h18l-2.2 10.2a1.6 1.6 0 0 1-1.6 1.3H6.8a1.6 1.6 0 0 1-1.6-1.3z',
  'M4.2 13.5h15.6M5 17.5h14',
  'M9 9.5l.8 11.5M15 9.5l-.8 11.5',
];

/**
 * One square image: an optional background and the mark centred at `markRatio` of the side.
 * The mark's box is 24 units with the drawing between y 4.5 and 21, so it is nudged up to sit optically centred.
 */
function svg({ size, background, color, markRatio, strokeWidth = 1.75 }) {
  const mark = size * markRatio;
  const offset = (size - mark) / 2;
  const nudge = -mark * (1.25 / 24);
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">
  ${background ? `<rect width="${size}" height="${size}" fill="${background}"/>` : ''}
  <g transform="translate(${offset} ${offset + nudge}) scale(${mark / 24})" fill="none" stroke="${color}"
     stroke-width="${strokeWidth}" stroke-linecap="round" stroke-linejoin="round">
    ${MARK_PATHS.map((d) => `<path d="${d}"/>`).join('\n    ')}
  </g>
</svg>`;
}

// Android adaptive icons show the inner 66% of the 108 dp layer; the mark stays inside that circle.
const IMAGES = {
  'icon.png': svg({ size: 1024, background: ACCENT, color: WHITE, markRatio: 0.6 }),
  'android-icon-background.png': `<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512"><rect width="512" height="512" fill="${ACCENT}"/></svg>`,
  'android-icon-foreground.png': svg({ size: 512, color: WHITE, markRatio: 0.42 }),
  'android-icon-monochrome.png': svg({ size: 432, color: '#000000', markRatio: 0.42 }),
  'splash-icon.png': svg({ size: 1024, color: ACCENT, markRatio: 0.8 }),
  // At 48 px the 1.75 stroke would be under 3 px; 2 keeps the weave readable in a browser tab.
  'favicon.png': svg({ size: 48, background: ACCENT, color: WHITE, markRatio: 0.72, strokeWidth: 2 }),
};

const browser = await chromium.launch();
try {
  const page = await browser.newPage({ deviceScaleFactor: 1 });
  for (const [name, image] of Object.entries(IMAGES)) {
    const size = Number(/width="(\d+)"/.exec(image)[1]);
    await page.setViewportSize({ width: size, height: size });
    await page.setContent(`<html><body style="margin:0;background:transparent">${image}</body></html>`);
    const png = await page.locator('svg').screenshot({ omitBackground: true });
    await writeFile(path.join(ASSETS, name), png);
    console.log(`assets/${name} ${size}×${size}`);
  }
} finally {
  await browser.close();
}

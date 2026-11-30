import { expect, test } from '@playwright/test';
import { statSync } from 'node:fs';

import { createCourier, tracking, waitForShipment } from '../e2e/seed';
import { deliverWaitingPackages, placePaidPixOrder, vintemIsUp, waitingPackages } from './order';
import { hold, saveGif } from './record';

const SELLER = 'Empório Vila Rica (sample)';

let key: string;
let trackingCode: string;

// Seeded before the page exists, so the recording does not open on a blank screen while it runs.
test.beforeAll(async () => {
  test.skip(!(await vintemIsUp()), 'the Vintém sandbox is not running (start it from the vintem repository)');

  // A new courier per run, so My deliveries starts empty; the package comes from a real paid order.
  key = await createCourier('Rita Moreira (sample)');
  const waiting = (await waitingPackages(key)).length;
  if (waiting > 0) {
    if (process.env.DEMO_CLEAR_AVAILABLE !== '1') {
      throw new Error(
        `${waiting} package(s) from earlier runs are waiting for a courier and would show in the recording. ` +
          'Run with DEMO_CLEAR_AVAILABLE=1 to have a dispatcher courier deliver them first (sandbox orders only), ' +
          'or record on a fresh stack.',
      );
    }
    await deliverWaitingPackages(await createCourier('Demo dispatcher (sample)'));
  }
  const orderId = await placePaidPixOrder(SELLER);
  ({ trackingCode } = await waitForShipment(orderId));
});

test('records a courier delivering a package', async ({ page }) => {
  await page.goto('/');
  await hold(page, 1000);
  await page.getByLabel('Courier key').pressSequentially(key, { delay: 15 });
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('No deliveries assigned to you. Claim a package in Available.')).toBeVisible();
  await hold(page);

  await page.getByRole('tab', { name: 'Available' }).click();
  // Available is oldest first; a package left by an earlier, failed run would come before this one.
  const claim = page.getByRole('button', { name: `Claim package from ${SELLER}` }).last();
  await expect(claim).toBeVisible();
  // The GIF is public: only this run's package on screen, no leftovers from earlier runs.
  await expect(page.getByRole('button', { name: /^Claim package from / })).toHaveCount(1);
  await hold(page);
  await claim.click();

  await expect(page.getByText(trackingCode)).toBeVisible();
  await expect(page.getByText('Rua Mateus Leme, 1450 – Casa 2')).toBeVisible();
  await hold(page, 2500);
  await page.getByRole('button', { name: 'Confirm pickup' }).click();

  await expect(page.getByText('Sandbox GPS · simulated route')).toBeVisible();
  await expect(page.getByText(/^Last point sent \d{2}:\d{2}:\d{2}$/)).toBeVisible({ timeout: 15_000 });
  const onTheWay = await tracking(trackingCode);
  expect(onTheWay.status).toBe('PICKED_UP');
  expect(onTheWay.currentPosition?.lat).toBeLessThan(-25);
  await hold(page, 6000);

  await page.getByRole('button', { name: 'Mark delivered' }).click();
  await expect(page.getByText(/^Delivered at \d{2}:\d{2}\.$/)).toBeVisible();
  expect((await tracking(trackingCode)).status).toBe('DELIVERED');
  await hold(page, 3000);

  const gif = await saveGif(page, 'demo-courier', 390);
  expect(statSync(gif).size).toBeLessThan(4 * 1024 * 1024);
});

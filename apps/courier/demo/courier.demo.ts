import { expect, test } from '@playwright/test';
import { statSync } from 'node:fs';

import { createCourier, tracking, waitForShipment } from '../e2e/seed';
import { placePaidPixOrder, vintemIsUp } from './order';
import { hold, saveGif } from './record';

const SELLER = 'Empório Vila Rica (sample)';

test('records a courier delivering a package', async ({ page }) => {
  test.skip(!(await vintemIsUp()), 'the Vintém sandbox is not running (start it from the vintem repository)');

  // A new courier per run, so My deliveries starts empty; the package comes from a real paid order.
  const key = await createCourier('Rita Moreira (sample)');
  const orderId = await placePaidPixOrder(SELLER);
  const { trackingCode } = await waitForShipment(orderId);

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

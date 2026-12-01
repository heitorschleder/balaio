import { test, type Page } from '@playwright/test';

import { createCourier, deliverWaiting, publishOrderConfirmed, waitForShipment } from './seed';

/** Every screen, for the design self-review (DESIGN-RULES §10); images land in e2e/screenshots/. */
test('screenshots of every screen', async ({ page }, info) => {
  test.skip(!process.env.SCREENSHOTS, 'set SCREENSHOTS=1 to capture');
  const shot = (name: string) =>
    page.screenshot({ path: `e2e/screenshots/${info.project.name}-${name}.png`, fullPage: true });
  const seller = `Casa Aroma ${Date.now() % 10000} (sample)`;
  const key = await createCourier('E2E Screens (sample)');

  await page.goto('/');
  await page.getByLabel('Courier key').waitFor();
  await shot('01-sign-in');
  await page.getByLabel('Courier key').fill('ck_test_short');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await shot('02-sign-in-error');

  await page.getByLabel('Courier key').fill(key);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByText('No deliveries assigned to you', { exact: true }).waitFor();
  await shot('03-deliveries-empty');

  await waitForShipment(publishOrderConfirmed(seller));
  const second = `Ateliê Fio ${Date.now() % 10000} (sample)`;
  await waitForShipment(publishOrderConfirmed(second));
  await page.getByRole('tab', { name: 'Available' }).click();
  await page.getByRole('button', { name: `Claim package from ${seller}` }).waitFor();
  await shot('04-available');

  await page.getByRole('button', { name: `Claim package from ${seller}` }).click();
  await visible(page, 'Confirm pickup');
  await shot('05-shipment-assigned');

  await page.getByRole('button', { name: 'Confirm pickup' }).click();
  await page.getByText(/^Last point sent/).waitFor({ timeout: 15_000 });
  await shot('06-shipment-on-the-way');

  await page.getByRole('button', { name: 'Report failed delivery' }).click();
  await shot('07-failure-reasons');
  await page.getByRole('button', { name: 'Cancel' }).click();

  await page.goBack(); // a reload would sign out: the web build keeps the key in memory only
  await page.getByRole('tab', { name: 'Deliveries' }).click();
  await page.getByText(seller).filter({ visible: true }).waitFor();
  await shot('08-deliveries');

  await page.getByRole('button', { name: new RegExp(seller.replace(/[()]/g, '\\$&')) }).filter({ visible: true }).click();
  await visible(page, 'Mark delivered');
  await page.getByRole('button', { name: 'Mark delivered' }).click();
  await page.getByText(/^Delivered at/).waitFor();
  await shot('09-delivered');

  await deliverWaiting(key, second); // the second row was only there for the list; leave nothing waiting
});

async function visible(page: Page, button: string) {
  await page.getByRole('button', { name: button }).filter({ visible: true }).waitFor();
}

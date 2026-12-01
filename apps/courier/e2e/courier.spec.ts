import { expect, test } from '@playwright/test';

import { createCourier, publishOrderConfirmed, tracking, waitForShipment } from './seed';

test.describe('courier app', () => {
  test.skip(({ viewport }) => viewport?.width !== 390, 'flow runs once, at phone width');

  test('a courier claims, picks up, sends GPS and delivers a package', async ({ page }) => {
    const seller = `E2E Seller ${Date.now()} (sample)`;
    const key = await createCourier('E2E Rider (sample)');
    const orderId = publishOrderConfirmed(seller);
    const { trackingCode } = await waitForShipment(orderId);

    await page.goto('/');
    await page.getByLabel('Courier key').fill(key);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByText('No deliveries assigned to you', { exact: true })).toBeVisible();

    await page.getByRole('tab', { name: 'Available' }).click();
    await page.getByRole('button', { name: `Claim package from ${seller}` }).click();

    await expect(page.getByText(trackingCode)).toBeVisible();
    await expect(page.getByText('Assigned to you').filter({ visible: true })).toBeVisible();
    await expect(page.getByText('Rua das Flores, 120 – Apto 31')).toBeVisible();
    await page.getByRole('button', { name: 'Confirm pickup' }).click();

    await expect(page.getByText('Sandbox GPS · simulated route')).toBeVisible();
    // Each step is a list item with its state in its name, so screen readers hear more than the dot's colour.
    await expect(page.getByRole('listitem', { name: 'Claimed, done' })).toBeVisible();
    await expect(page.getByRole('listitem', { name: /^Picked up, current step, \d{2}:\d{2}$/ })).toBeVisible();
    await expect(page.getByRole('listitem', { name: 'Delivered, next' })).toBeVisible();
    await expect(page.getByText(/^Last point sent \d{2}:\d{2}:\d{2}$/)).toBeVisible({ timeout: 15_000 });
    const onTheWay = await tracking(trackingCode);
    expect(onTheWay.status).toBe('PICKED_UP');
    expect(onTheWay.currentPosition?.lat).toBeLessThan(-25);

    await page.getByRole('button', { name: 'Mark delivered' }).click();
    await expect(page.getByText(/^Delivered at \d{2}:\d{2}\.$/)).toBeVisible();
    expect((await tracking(trackingCode)).status).toBe('DELIVERED');
  });

  test('a wrong key is refused', async ({ page }) => {
    await page.goto('/');
    await page.getByLabel('Courier key').fill('ck_test_' + 'Z'.repeat(32));
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page.getByText('This courier key was not recognised.')).toBeVisible();
  });

  test('a package another courier claimed first disappears from the list', async ({ page }) => {
    const seller = `E2E Race ${Date.now()} (sample)`;
    const mine = await createCourier('E2E Slow Rider (sample)');
    const rival = await createCourier('E2E Fast Rider (sample)');
    const orderId = publishOrderConfirmed(seller);
    await waitForShipment(orderId);

    await page.goto('/');
    await page.getByLabel('Courier key').fill(mine);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await page.getByRole('tab', { name: 'Available' }).click();
    await expect(page.getByRole('button', { name: `Claim package from ${seller}` })).toBeVisible();

    const available = await fetch(`${process.env.SHIPPING_URL ?? 'http://localhost:8422'}/courier/shipments/available?limit=100`, {
      headers: { Authorization: `Bearer ${rival}` },
    }).then((r) => r.json() as Promise<{ id: string; sellerName: string }[]>);
    const id = available.find((s) => s.sellerName === seller)!.id;
    await fetch(`${process.env.SHIPPING_URL ?? 'http://localhost:8422'}/courier/shipments/${id}/claim`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${rival}` },
    });

    await page.getByRole('button', { name: `Claim package from ${seller}` }).click();
    await expect(page.getByText('Another courier claimed this package.')).toBeVisible();
    await expect(page.getByText(seller)).toHaveCount(0);
  });
});

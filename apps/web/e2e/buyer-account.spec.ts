import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { createProduct, createSeller, fillAddress, SAMPLE_CPF } from "./sandbox";

const PASSWORD = "correct horse battery";

test("a buyer signs up, checks out with their details filled in, finds the order in My orders, signs out and back in", async ({
  page,
  request,
}) => {
  const seller = await createSeller(request);
  const title = `Moedor ${randomUUID().slice(0, 6)}`;
  const product = await createProduct(request, seller, { title, priceMinor: 8990 });
  const email = `buyer-${randomUUID().slice(0, 8)}@example.com`;

  await page.goto("/");
  await page.getByRole("link", { name: "Sign in" }).click();
  await page.getByRole("link", { name: "Create an account" }).click();
  await page.getByLabel("Full name").fill("Beatriz Ramos");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Create account" }).click();

  await expect(page).toHaveURL(/\/account\/orders$/);
  await expect(page.getByText("No orders yet")).toBeVisible();
  await expect(page.getByRole("link", { name: "My orders, signed in as Beatriz Ramos" })).toBeVisible();

  // First order: name and email come from the account; the email cannot be changed.
  await page.goto(`/products/${product}`);
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await page.goto("/cart");
  await expect(page.getByLabel("Full name")).toHaveValue("Beatriz Ramos");
  await expect(page.getByLabel("Email")).toHaveValue(email);
  await expect(page.getByLabel("Email")).toHaveAttribute("readonly", "");
  await page.getByLabel("CPF").fill(SAMPLE_CPF);
  await fillAddress(page);
  await page.getByRole("button", { name: "Place order" }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  const orderId = page.url().split("/").pop()!;

  await page.getByRole("link", { name: "My orders, signed in as Beatriz Ramos" }).click();
  const row = page.getByRole("row").filter({ hasText: title });
  await expect(row).toContainText("R$ 89,90");
  await expect(row).toContainText("Awaiting payment");
  await row.getByRole("link").first().click();
  await expect(page).toHaveURL(new RegExp(`/orders/${orderId}$`));

  await page.goto("/account/orders");
  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page).toHaveURL(/\/account\/sign-in\?reason=signed-out$/);
  await expect(page.getByText("You are signed out.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Sign in" })).toBeVisible();

  // A wrong password is refused without saying whether the email exists.
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill("not the password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("Email or password is wrong.")).toBeVisible();
  await expect(page.getByLabel("Email")).toHaveValue(email);

  // Signing in from the cart comes back to it, with the last order's CPF and address filled in.
  await page.goto(`/products/${product}`);
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await page.goto("/cart");
  await page.getByRole("main").getByRole("link", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/account\/sign-in\?next=(%2F|\/)cart$/);
  await page.getByLabel("Email").fill(email.toUpperCase());
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/:\d+\/cart$/);
  await expect(page.getByLabel("CPF")).toHaveValue(SAMPLE_CPF);
  await expect(page.getByLabel("CEP")).toHaveValue("80010-000");
  await expect(page.getByLabel("Street")).toHaveValue("Rua XV de Novembro");
  await expect(page.getByLabel("State")).toHaveValue("PR");
});

test("an email that already has an account is sent to sign in", async ({ page, request }) => {
  const email = `buyer-${randomUUID().slice(0, 8)}@example.com`;
  const response = await request.post(`${process.env.ORDERS_URL ?? "http://localhost:8421"}/buyers`, {
    data: { name: "Carla", email, password: PASSWORD },
  });
  expect(response.status()).toBe(201);

  await page.goto("/account/sign-up");
  await page.getByLabel("Full name").fill("Carla Dias");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page.getByText("An account with this email already exists.")).toBeVisible();
  await expect(page.getByRole("alert").getByRole("link", { name: "Sign in" })).toBeVisible();
});

test("My orders asks a guest to sign in", async ({ page }) => {
  await page.goto("/account/orders");
  await expect(page).toHaveURL(/\/account\/sign-in\?next=(%2F|\/)account(%2F|\/)orders$/);
});

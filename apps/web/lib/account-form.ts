/** Checks for the buyer sign-up and sign-in forms (ADR 0019); the orders service checks again. */

export type Parsed<T> = { ok: true; value: T } | { ok: false; error: string };

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
export const MIN_PASSWORD = 10;
/** BCrypt reads at most 72 bytes of a password (UTF-8); the orders service refuses longer ones. */
const MAX_PASSWORD_BYTES = 72;

/** Where a buyer lands after signing in or up when the page did not say. */
export const DEFAULT_NEXT = "/account/orders";

function normalizeEmail(value: string): string {
  return value.trim().toLowerCase();
}

export function parseSignUp(input: { name: string; email: string; password: string }): Parsed<{
  name: string;
  email: string;
  password: string;
}> {
  const name = input.name.trim();
  const email = normalizeEmail(input.email);
  if (!name || name.length > 120) return { ok: false, error: "Enter your name (up to 120 characters)." };
  if (!EMAIL.test(email) || email.length > 254) return { ok: false, error: "Enter a valid email address." };
  if (input.password.length < MIN_PASSWORD) {
    return { ok: false, error: `Use at least ${MIN_PASSWORD} characters for the password.` };
  }
  if (new TextEncoder().encode(input.password).length > MAX_PASSWORD_BYTES) {
    return {
      ok: false,
      error: `Use at most ${MAX_PASSWORD_BYTES} bytes for the password: 72 letters without accents, fewer with accents.`,
    };
  }
  return { ok: true, value: { name, email, password: input.password } };
}

export function parseSignIn(input: { email: string; password: string }): Parsed<{ email: string; password: string }> {
  const email = normalizeEmail(input.email);
  if (!email || !input.password) return { ok: false, error: "Enter your email and password." };
  return { ok: true, value: { email, password: input.password } };
}

/** A path on this site to go to after signing in; anything else (another origin, the sign-in pages) gives the default. */
export function safeNext(value: string | null | undefined): string {
  if (!value || !value.startsWith("/") || value.startsWith("//") || value.includes("\\")) return DEFAULT_NEXT;
  if (value.startsWith("/account/sign-")) return DEFAULT_NEXT;
  return value;
}

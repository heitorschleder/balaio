import { describe, expect, it } from "vitest";
import { DEFAULT_NEXT, parseSignIn, parseSignUp, safeNext } from "./account-form";

describe("parseSignUp", () => {
  it("accepts a name, an email and a 10-character password", () => {
    expect(parseSignUp({ name: " Ana Souza ", email: " Ana@Example.com ", password: "0123456789" })).toEqual({
      ok: true,
      value: { name: "Ana Souza", email: "ana@example.com", password: "0123456789" },
    });
  });

  it("asks for a name", () => {
    expect(parseSignUp({ name: " ", email: "a@b.co", password: "0123456789" })).toEqual({
      ok: false,
      error: "Enter your name (up to 120 characters).",
    });
  });

  it("refuses a malformed email", () => {
    expect(parseSignUp({ name: "Ana", email: "ana@", password: "0123456789" })).toEqual({
      ok: false,
      error: "Enter a valid email address.",
    });
  });

  it("refuses a short password", () => {
    expect(parseSignUp({ name: "Ana", email: "a@b.co", password: "123456789" })).toEqual({
      ok: false,
      error: "Use at least 10 characters for the password.",
    });
  });

  it("refuses a password over 72 bytes, the most BCrypt reads", () => {
    const error = "Use at most 72 bytes for the password: 72 letters without accents, fewer with accents.";
    expect(parseSignUp({ name: "Ana", email: "a@b.co", password: "x".repeat(73) })).toEqual({ ok: false, error });
    expect(parseSignUp({ name: "Ana", email: "a@b.co", password: "é".repeat(40) })).toEqual({ ok: false, error });
    expect(parseSignUp({ name: "Ana", email: "a@b.co", password: "x".repeat(72) }).ok).toBe(true);
  });
});

describe("parseSignIn", () => {
  it("keeps the password as typed", () => {
    expect(parseSignIn({ email: "A@b.co", password: " secret " })).toEqual({
      ok: true,
      value: { email: "a@b.co", password: " secret " },
    });
  });

  it("asks for both fields", () => {
    expect(parseSignIn({ email: "", password: "x" })).toEqual({ ok: false, error: "Enter your email and password." });
    expect(parseSignIn({ email: "a@b.co", password: "" })).toEqual({ ok: false, error: "Enter your email and password." });
  });
});

describe("safeNext", () => {
  it("keeps a path on this site", () => {
    expect(safeNext("/cart")).toBe("/cart");
    expect(safeNext("/orders/1?x=2")).toBe("/orders/1?x=2");
  });

  it("falls back for anything that could leave the site", () => {
    for (const value of ["//evil.example", "https://evil.example", "/\\evil.example", "cart", "", null, undefined]) {
      expect(safeNext(value)).toBe(DEFAULT_NEXT);
    }
  });

  it("never sends the buyer back into the sign-in pages", () => {
    expect(safeNext("/account/sign-in")).toBe(DEFAULT_NEXT);
  });
});

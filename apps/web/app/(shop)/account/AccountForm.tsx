"use client";

import Link from "next/link";
import { useActionState } from "react";
import { Notice, SubmitButton } from "@heitorschleder/trama";
import { MIN_PASSWORD } from "@/lib/account-form";
import { signIn, signUp, type AccountFormState } from "./actions";

const INITIAL: AccountFormState = { error: null, fields: {} };

/** The sign-up and sign-in forms; `next` is where the buyer goes afterwards. */
export function AccountForm({ mode, next }: { mode: "sign-in" | "sign-up"; next: string }) {
  const [state, action] = useActionState(mode === "sign-up" ? signUp : signIn, INITIAL);
  const signInHref = `/account/sign-in?next=${encodeURIComponent(next)}`;
  return (
    <form action={action} className="tr-stack" noValidate>
      <input type="hidden" name="next" value={next} />
      {mode === "sign-up" && (
        <div className="tr-field">
          <label htmlFor="name" className="tr-field__label">
            Full name
          </label>
          <input id="name" name="name" autoComplete="name" maxLength={120} required className="tr-input" defaultValue={state.fields.name} />
        </div>
      )}
      <div className="tr-field">
        <label htmlFor="email" className="tr-field__label">
          Email
        </label>
        <input
          id="email"
          name="email"
          type="email"
          autoComplete="email"
          maxLength={254}
          required
          className="tr-input"
          defaultValue={state.fields.email}
        />
      </div>
      <div className="tr-field">
        <label htmlFor="password" className="tr-field__label">
          Password
        </label>
        <input
          id="password"
          name="password"
          type="password"
          autoComplete={mode === "sign-up" ? "new-password" : "current-password"}
          minLength={mode === "sign-up" ? MIN_PASSWORD : undefined}
          maxLength={128}
          required
          className="tr-input"
          aria-describedby={mode === "sign-up" ? "password-hint" : undefined}
        />
        {mode === "sign-up" && (
          <span id="password-hint" className="tr-field__hint">
            At least {MIN_PASSWORD} characters.
          </span>
        )}
      </div>
      {state.error && (
        <Notice tone="error">
          {state.error} {state.emailTaken && <Link href={signInHref}>Sign in</Link>}
        </Notice>
      )}
      <SubmitButton pendingLabel={mode === "sign-up" ? "Creating account…" : "Signing in…"}>
        {mode === "sign-up" ? "Create account" : "Sign in"}
      </SubmitButton>
    </form>
  );
}

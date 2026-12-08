"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { parseSignIn, parseSignUp, safeNext } from "@/lib/account-form";
import { formText } from "@/lib/action-result";
import { endBuyerSession, readBuyerToken, startBuyerSession } from "@/lib/buyer-session";
import * as buyers from "@/lib/buyers";
import { ApiError } from "@/lib/http";
import { problemMessage } from "@/lib/problems";
import type { BuyerSession } from "@/lib/types";

export interface AccountFormState {
  error: string | null;
  /** True when the error is "email taken", so the form can link to sign-in. */
  emailTaken?: boolean;
  /** What the buyer typed (never the password), so a refusal does not empty the form. */
  fields: { name?: string; email?: string };
}

function password(form: FormData): string {
  const value = form.get("password");
  return typeof value === "string" ? value : "";
}

function lockedMessage(error: ApiError): string {
  const minutes = /in (\d+) minutes/.exec(error.detail)?.[1];
  return minutes
    ? `Too many failed sign-ins for this email. Try again in ${minutes} minutes.`
    : "Too many failed sign-ins for this email. Try again later.";
}

async function finish(session: BuyerSession, form: FormData): Promise<never> {
  await startBuyerSession(session);
  revalidatePath("/", "layout");
  redirect(safeNext(formText(form, "next")));
}

export async function signUp(_previous: AccountFormState, form: FormData): Promise<AccountFormState> {
  const fields = { name: formText(form, "name"), email: formText(form, "email") };
  const parsed = parseSignUp({ ...fields, password: password(form) });
  if (!parsed.ok) return { error: parsed.error, fields };
  let session: BuyerSession;
  try {
    session = await buyers.signUp(parsed.value);
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    return { error: problemMessage(error), emailTaken: error.type === "email-taken", fields };
  }
  return finish(session, form);
}

export async function signIn(_previous: AccountFormState, form: FormData): Promise<AccountFormState> {
  const fields = { email: formText(form, "email") };
  const parsed = parseSignIn({ ...fields, password: password(form) });
  if (!parsed.ok) return { error: parsed.error, fields };
  let session: BuyerSession;
  try {
    session = await buyers.signIn(parsed.value);
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    return { error: error.status === 429 ? lockedMessage(error) : problemMessage(error), fields };
  }
  return finish(session, form);
}

/** Ends the session in the orders service too, so its support pass stops working at once. */
export async function signOut(): Promise<void> {
  const token = await readBuyerToken();
  if (token) {
    try {
      await buyers.signOut(token);
    } catch (error) {
      // An ended session (401) or an unreachable service: the cookies still go, and the session expires on its own.
      if (!(error instanceof ApiError)) throw error;
    }
  }
  await endBuyerSession();
  revalidatePath("/", "layout");
  redirect("/account/sign-in?reason=signed-out");
}

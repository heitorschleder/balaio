"use server";

import { redirect } from "next/navigation";
import { ApiError, serviceFetch } from "@/lib/http";
import { problemMessage } from "@/lib/problems";
import { startSellerSession } from "@/lib/seller-session";
import type { SellerView } from "@/lib/types";

export interface SignInState {
  error: string | null;
}

const KEY_FORMAT = /^bk_test_[A-Za-z0-9]{32}$/;

/** Checks the key against the catalog before it becomes the session. */
export async function signIn(_previous: SignInState, form: FormData): Promise<SignInState> {
  const key = String(form.get("apiKey") ?? "").trim();
  if (!KEY_FORMAT.test(key)) {
    return { error: "Seller API keys start with bk_test_ followed by 32 letters and digits." };
  }
  try {
    await serviceFetch<SellerView>("catalog", "/seller/me", { bearer: key });
  } catch (error) {
    if (error instanceof ApiError) {
      return { error: error.status === 401 ? "This API key is not valid." : problemMessage(error) };
    }
    throw error;
  }
  await startSellerSession(key);
  redirect("/seller/products");
}

"use server";

import { revalidatePath } from "next/cache";
import { ApiError } from "@/lib/http";
import { idSegment } from "@/lib/ids";
import { problemMessage } from "@/lib/problems";
import { sellerApi } from "@/lib/seller-api";
import { newAdjustmentKey, parseAdjustment, units, type AdjustmentField } from "@/lib/stock";
import type { SellerStockDetail } from "@/lib/types";

export interface AdjustState {
  status: "idle" | "error" | "done";
  message: string;
  /** The Idempotency-Key the next submit sends. A new one only after an adjustment went through. */
  key: string;
  errors: Partial<Record<AdjustmentField, string>>;
  /** What the seller typed, refilled after an error because React resets the form. */
  values: Partial<Record<AdjustmentField, string>>;
  /** Counts answers; the form remounts on each. */
  revision?: number;
}

const FIELDS: AdjustmentField[] = ["direction", "quantity", "reason"];

function message(error: ApiError): string {
  if (error.type === "insufficient-stock") {
    const available = /only (\d+) units?/.exec(error.detail ?? "")?.[1];
    const prefix = available === undefined ? "Not that many units are available." : `Only ${units(Number(available))} ${available === "1" ? "is" : "are"} available.`;
    return `${prefix} Units held by unpaid orders cannot be written off.`;
  }
  return problemMessage(error);
}

/**
 * Receives or writes off units of one of the seller's products. A refused or unanswered request keeps its key,
 * so submitting again can never apply the change twice; the orders service drops keys it refused.
 */
export async function adjustStock(productId: string, previous: AdjustState, form: FormData): Promise<AdjustState> {
  return { ...(await adjust(productId, previous, form)), revision: (previous.revision ?? 0) + 1 };
}

async function adjust(productId: string, previous: AdjustState, form: FormData): Promise<AdjustState> {
  const values = Object.fromEntries(FIELDS.map((name) => [name, String(form.get(name) ?? "")]));
  const parsed = parseAdjustment(form);
  if (!parsed.ok) return { status: "error", message: "Check the highlighted fields.", key: previous.key, errors: parsed.errors, values };

  try {
    const { data } = await sellerApi<SellerStockDetail>(`/seller/stock/${idSegment(productId)}/adjustments`, {
      service: "orders",
      method: "POST",
      headers: { "Idempotency-Key": previous.key },
      body: parsed.body,
    });
    revalidatePath(`/seller/stock/${productId}`);
    revalidatePath("/seller/stock");
    const { delta } = parsed.body;
    const what = delta > 0 ? `Received ${units(delta)}.` : `Wrote off ${units(-delta)}.`;
    return { status: "done", message: `${what} ${data.available} available now.`, key: newAdjustmentKey(), errors: {}, values: {} };
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    if (error.type === "idempotency-conflict") {
      // This key already carried a different change: an earlier submit went through but its answer was lost.
      // Show the history as it is now and give the form a fresh key, or every later submit would fail the same way.
      revalidatePath(`/seller/stock/${productId}`);
      revalidatePath("/seller/stock");
      return {
        status: "error",
        message: "Your previous change may already be saved. Check the history before trying again.",
        key: newAdjustmentKey(),
        errors: {},
        values,
      };
    }
    return { status: "error", message: message(error), key: previous.key, errors: {}, values };
  }
}

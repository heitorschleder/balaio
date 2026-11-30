"use server";

import { redirect } from "next/navigation";
import { endSellerSession } from "@/lib/seller-session";

export async function signOut(): Promise<void> {
  await endSellerSession();
  redirect("/seller/login?reason=signed-out");
}

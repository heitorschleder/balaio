"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";

/** Re-reads the order every few seconds while its payment is pending; stops once it leaves the page. */
export function AutoRefresh({ seconds = 5 }: { seconds?: number }) {
  const router = useRouter();
  useEffect(() => {
    const timer = setInterval(() => router.refresh(), seconds * 1000);
    return () => clearInterval(timer);
  }, [router, seconds]);
  return null;
}

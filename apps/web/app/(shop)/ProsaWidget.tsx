import Script from "next/script";
import { connection } from "next/server";
import { widgetScriptUrl } from "@/lib/prosa-widget";

/**
 * Prosa's support chat for shoppers (ADR 0014). The loader draws its own launcher and frame; Next
 * loads the script once, after hydration, and keeps it across client navigation between shop pages.
 */
export async function ProsaWidget() {
  // Read on each request, not at build time: one image serves any setup.
  await connection();
  const src = widgetScriptUrl(process.env.PROSA_WIDGET_URL);
  return src ? <Script id="prosa-widget" src={src} strategy="afterInteractive" /> : null;
}

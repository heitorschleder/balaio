import Script from "next/script";

/**
 * Prosa's support chat for shoppers (ADR 0014). The loader draws its own launcher and frame; Next
 * loads the script once, after hydration, and keeps it across client navigation between shop pages.
 */
export function ProsaWidget({ src }: { src: string }) {
  return <Script id="prosa-widget" src={src} strategy="afterInteractive" />;
}

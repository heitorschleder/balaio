/**
 * The address of Prosa's chat widget script, from PROSA_WIDGET_URL (ADR 0014). Read on each request,
 * like SHIPPING_PUBLIC_URL, so one image serves any setup. Unset or blank: the storefront has no widget.
 */
export function widgetScriptUrl(
  value: string | undefined,
  warn: (message: string) => void = console.warn,
): string | null {
  const trimmed = value?.trim();
  if (!trimmed) return null;
  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    warn(`PROSA_WIDGET_URL is not an absolute URL (${JSON.stringify(trimmed)}); the storefront shows no support chat.`);
    return null;
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") {
    warn(`PROSA_WIDGET_URL must be an http or https URL, not ${url.protocol}; the storefront shows no support chat.`);
    return null;
  }
  return trimmed;
}

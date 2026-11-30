/**
 * Dates are shown in the marketplace's time zone, set with WEB_TIME_ZONE (default São Paulo). Client
 * components cannot read that variable, so the server passes `TIME_ZONE` down as a prop.
 */
export const TIME_ZONE = process.env.WEB_TIME_ZONE ?? "America/Sao_Paulo";

const OPTIONS: Intl.DateTimeFormatOptions = {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
};

const formatters = new Map<string, Intl.DateTimeFormat>();

function formatter(timeZone: string, seconds: boolean): Intl.DateTimeFormat {
  const key = `${timeZone}|${seconds}`;
  let format = formatters.get(key);
  if (!format) {
    format = new Intl.DateTimeFormat("en-GB", { ...OPTIONS, timeZone, ...(seconds ? { second: "2-digit" } : {}) });
    formatters.set(key, format);
  }
  return format;
}

export function formatDateTime(
  iso: string,
  { seconds = false, timeZone = TIME_ZONE }: { seconds?: boolean; timeZone?: string } = {},
): string {
  return formatter(timeZone, seconds).format(new Date(iso));
}

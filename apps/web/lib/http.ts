/**
 * HTTP client for Balaio's catalog, orders and shipping services. Only server code calls it: the browser
 * talks to this app, never to the services (ADR 0006); the one exception is the public tracking
 * socket (ADR 0011). Framework-free so it can be tested against a plain HTTP server.
 */

export type Service = "catalog" | "orders" | "shipping";

const BASE_URLS: Record<Service, string> = {
  catalog: process.env.CATALOG_URL ?? "http://localhost:8420",
  orders: process.env.ORDERS_URL ?? "http://localhost:8421",
  shipping: process.env.SHIPPING_URL ?? "http://localhost:8422",
};
/** Where a service is reached from this server, for the few callers that stream instead of parsing JSON. */
export function serviceUrl(service: Service, path: string): string {
  return BASE_URLS[service] + path;
}

const TIMEOUT_MS = 10_000;
const PROBLEM_TYPE_BASE = "https://balaio.dev/problems/";

/**
 * A failed call. `type` is the problem slug ("out-of-stock"), "unavailable" when the service could
 * not be reached (status 0), or "unknown" when the response was not a problem.
 */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly type: string,
    readonly detail: string,
  ) {
    super(`${status} ${type}${detail ? `: ${detail}` : ""}`);
    this.name = "ApiError";
  }
}

export interface FetchOptions {
  method?: "GET" | "POST" | "PUT" | "DELETE";
  body?: unknown;
  headers?: Record<string, string>;
  bearer?: string;
  baseUrl?: string;
}

export interface FetchResult<T> {
  data: T;
  etag: string | null;
}

export async function serviceFetch<T>(service: Service, path: string, options: FetchOptions = {}): Promise<FetchResult<T>> {
  const headers: Record<string, string> = { Accept: "application/json", ...options.headers };
  if (options.bearer) headers.Authorization = `Bearer ${options.bearer}`;
  if (options.body !== undefined) headers["Content-Type"] = "application/json";

  let response: Response;
  try {
    response = await fetch(`${options.baseUrl ?? BASE_URLS[service]}${path}`, {
      method: options.method ?? "GET",
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      cache: "no-store",
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (cause) {
    throw new ApiError(0, "unavailable", cause instanceof Error ? cause.message : String(cause));
  }

  if (!response.ok) throw await toApiError(response);
  const data = response.status === 204 ? (undefined as T) : ((await response.json()) as T);
  return { data, etag: response.headers.get("etag") };
}

async function toApiError(response: Response): Promise<ApiError> {
  const isProblem = response.headers.get("content-type")?.includes("application/problem+json") ?? false;
  if (!isProblem) return new ApiError(response.status, "unknown", "");
  const problem = (await response.json().catch(() => ({}))) as { type?: unknown; detail?: unknown };
  const type =
    typeof problem.type === "string" && problem.type.startsWith(PROBLEM_TYPE_BASE)
      ? problem.type.slice(PROBLEM_TYPE_BASE.length)
      : "unknown";
  return new ApiError(response.status, type, typeof problem.detail === "string" ? problem.detail : "");
}

export function isNotFound(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

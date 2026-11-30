import type {
  AvailableShipment,
  CourierShipment,
  FailureReason,
  PositionPoint,
  PositionsResult,
} from './types';

/** The service answered with an error status; `slug` is the problem type's last segment, when there is one. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly slug: string | null,
    message: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/** The request never got an answer: no connection, DNS failure, connection reset. */
export class NetworkError extends Error {
  constructor(cause: unknown) {
    super(cause instanceof Error ? cause.message : String(cause));
    this.name = 'NetworkError';
  }
}

export type ClientOptions = {
  baseUrl: string;
  key: string;
  fetch?: typeof globalThis.fetch;
};

export type Client = ReturnType<typeof createClient>;

export function createClient({ baseUrl, key, fetch = globalThis.fetch }: ClientOptions) {
  const root = baseUrl.replace(/\/+$/, '');

  async function request<T>(path: string, init: { method?: 'GET' | 'POST'; body?: unknown } = {}): Promise<T> {
    const headers: Record<string, string> = { Authorization: `Bearer ${key}`, Accept: 'application/json' };
    if (init.body !== undefined) {
      headers['Content-Type'] = 'application/json';
    }
    let response: Response;
    try {
      response = await fetch(`${root}${path}`, {
        method: init.method ?? 'GET',
        headers,
        body: init.body === undefined ? undefined : JSON.stringify(init.body),
      });
    } catch (e) {
      throw new NetworkError(e);
    }
    if (!response.ok) {
      throw await toApiError(response);
    }
    return (await response.json()) as T;
  }

  const shipment = (id: string, action?: string) =>
    `/courier/shipments/${encodeURIComponent(id)}${action ? `/${action}` : ''}`;
  const post = <T>(path: string, body?: unknown) => request<T>(path, { method: 'POST', body });

  return {
    mine: () => request<CourierShipment[]>('/courier/shipments'),
    available: (limit = 50) => request<AvailableShipment[]>(`/courier/shipments/available?limit=${limit}`),
    get: (id: string) => request<CourierShipment>(shipment(id)),
    claim: (id: string) => post<CourierShipment>(shipment(id, 'claim')),
    release: (id: string) => post<CourierShipment>(shipment(id, 'release')),
    pickUp: (id: string) => post<CourierShipment>(shipment(id, 'pickup')),
    deliver: (id: string) => post<CourierShipment>(shipment(id, 'deliver')),
    fail: (id: string, reason: FailureReason) => post<CourierShipment>(shipment(id, 'fail'), { reason }),
    sendPositions: (id: string, positions: PositionPoint[]) =>
      post<PositionsResult>(shipment(id, 'positions'), { positions }),
  };
}

async function toApiError(response: Response): Promise<ApiError> {
  const fallback = `The shipping service answered ${response.status}.`;
  try {
    const problem = (await response.json()) as { type?: unknown; detail?: unknown };
    const slug = typeof problem.type === 'string' ? (problem.type.split('/').pop() ?? null) : null;
    const detail = typeof problem.detail === 'string' && problem.detail ? problem.detail : fallback;
    return new ApiError(response.status, slug || null, detail);
  } catch {
    return new ApiError(response.status, null, fallback);
  }
}

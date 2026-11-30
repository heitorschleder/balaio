import { ApiError, NetworkError, createClient } from './client';

type Call = { url: string; init: RequestInit };

function fakeFetch(respond: (call: Call) => Response | Promise<Response>) {
  const calls: Call[] = [];
  const fetch = jest.fn(async (url: string, init: RequestInit) => {
    const call = { url, init };
    calls.push(call);
    return respond(call);
  });
  return { fetch: fetch as unknown as typeof globalThis.fetch, calls };
}

const json = (status: number, body: unknown, type = 'application/json') =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': type } });

describe('courier API client', () => {
  it('sends the key as a bearer token', async () => {
    const { fetch, calls } = fakeFetch(() => json(200, []));
    const client = createClient({ baseUrl: 'http://shipping.test/', key: 'ck_test_x', fetch });

    await expect(client.mine()).resolves.toEqual([]);

    expect(calls[0].url).toBe('http://shipping.test/courier/shipments');
    expect((calls[0].init.headers as Record<string, string>).Authorization).toBe('Bearer ck_test_x');
  });

  it('maps a problem response to ApiError', async () => {
    const { fetch } = fakeFetch(() =>
      json(409, { type: 'https://balaio.dev/problems/shipment-taken', status: 409, detail: 'x' }, 'application/problem+json'),
    );
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });

    const error = await client.claim('s1').catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, slug: 'shipment-taken', message: 'x' });
  });

  it('maps a response without a problem body to ApiError with no slug', async () => {
    const { fetch } = fakeFetch(() => new Response('bad gateway', { status: 502 }));
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });

    await expect(client.mine()).rejects.toMatchObject({ status: 502, slug: null });
  });

  it('maps a rejected fetch to NetworkError', async () => {
    const { fetch } = fakeFetch(() => Promise.reject(new TypeError('Network request failed')));
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });

    await expect(client.deliver('s1')).rejects.toBeInstanceOf(NetworkError);
  });

  it('fail posts the reason', async () => {
    const { fetch, calls } = fakeFetch(() => json(200, { id: 's1', status: 'DELIVERY_FAILED' }));
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });

    await client.fail('s1', 'REFUSED');

    expect(calls[0].url).toBe('http://shipping.test/courier/shipments/s1/fail');
    expect(calls[0].init.method).toBe('POST');
    expect(calls[0].init.body).toBe('{"reason":"REFUSED"}');
  });

  it('escapes ids in the path', async () => {
    const { fetch, calls } = fakeFetch(() => json(200, {}));
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });

    await client.get('../admin');

    expect(calls[0].url).toBe('http://shipping.test/courier/shipments/..%2Fadmin');
  });

  it('sends positions as a batch', async () => {
    const { fetch, calls } = fakeFetch(() => json(200, { accepted: 1, duplicates: 0 }));
    const client = createClient({ baseUrl: 'http://shipping.test', key: 'ck_test_x', fetch });
    const point = { lat: -25.4, lng: -49.2, recordedAt: '2026-11-29T22:00:00.000Z', accuracyM: 8 };

    await expect(client.sendPositions('s1', [point])).resolves.toEqual({ accepted: 1, duplicates: 0 });

    expect(calls[0].url).toBe('http://shipping.test/courier/shipments/s1/positions');
    expect(JSON.parse(calls[0].init.body as string)).toEqual({ positions: [point] });
  });
});

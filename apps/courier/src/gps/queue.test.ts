import { ApiError, NetworkError } from '../api/client';
import type { PositionPoint } from '../api/types';
import { createPositionQueue, type QueueStorage } from './queue';

const NOW = Date.parse('2026-11-29T22:00:00.000Z');

function memoryStorage(): QueueStorage & { data: Map<string, string> } {
  const data = new Map<string, string>();
  return {
    data,
    getItem: async (k) => data.get(k) ?? null,
    setItem: async (k, v) => {
      data.set(k, v);
    },
    removeItem: async (k) => {
      data.delete(k);
    },
  };
}

const point = (secondsAgo: number): PositionPoint => ({
  lat: -25.4,
  lng: -49.2,
  recordedAt: new Date(NOW - secondsAgo * 1000).toISOString(),
  accuracyM: 8,
});

describe('position queue', () => {
  it('sends queued points oldest first in batches of at most 100', async () => {
    const send = jest.fn(async (_id: string, points: PositionPoint[]) => ({ accepted: points.length, duplicates: 0 }));
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    for (let i = 0; i < 250; i++) {
      await queue.enqueue('s1', point(i)); // newest first, to prove the queue sorts
    }

    await expect(queue.flush('s1')).resolves.toBe('sent');

    expect(send.mock.calls.map(([, points]) => points.length)).toEqual([100, 100, 50]);
    const sent = send.mock.calls.flatMap(([, points]) => points.map((p) => p.recordedAt));
    expect(sent).toEqual([...sent].sort());
    expect(await queue.pending('s1')).toBe(0);
  });

  it('keeps points when offline and sends them after a restart', async () => {
    const storage = memoryStorage();
    const offline = createPositionQueue({
      storage,
      send: async () => {
        throw new NetworkError(new TypeError('Network request failed'));
      },
      now: () => NOW,
    });
    await offline.enqueue('s1', point(3));
    await offline.enqueue('s1', point(2));
    await offline.enqueue('s1', point(1));

    await expect(offline.flush('s1')).resolves.toBe('offline');
    expect(await offline.pending('s1')).toBe(3);

    const send = jest.fn(async () => ({ accepted: 3, duplicates: 0 }));
    const restarted = createPositionQueue({ storage, send, now: () => NOW });
    await expect(restarted.flush('s1')).resolves.toBe('sent');
    expect(send).toHaveBeenCalledTimes(1);
    expect(send.mock.calls[0]).toEqual(['s1', [point(3), point(2), point(1)]]);
  });

  it('treats a server error as offline and keeps the points', async () => {
    const queue = createPositionQueue({
      storage: memoryStorage(),
      send: async () => {
        throw new ApiError(503, null, 'unavailable');
      },
      now: () => NOW,
    });
    await queue.enqueue('s1', point(1));

    await expect(queue.flush('s1')).resolves.toBe('offline');
    expect(await queue.pending('s1')).toBe(1);
  });

  it('drops points older than 24 hours before sending', async () => {
    const send = jest.fn(async () => ({ accepted: 1, duplicates: 0 }));
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    await queue.enqueue('s1', point(25 * 3600));
    await queue.enqueue('s1', point(10));

    await queue.flush('s1');

    expect(send.mock.calls[0]).toEqual(['s1', [point(10)]]);
  });

  it.each([409, 404])('clears the queue when the shipment is closed (%i)', async (status) => {
    const queue = createPositionQueue({
      storage: memoryStorage(),
      send: async () => {
        throw new ApiError(status, status === 409 ? 'invalid-transition' : 'not-found', 'closed');
      },
      now: () => NOW,
    });
    await queue.enqueue('s1', point(1));

    await expect(queue.flush('s1')).resolves.toBe('closed');
    expect(await queue.pending('s1')).toBe(0);
  });

  it('drops a batch the server refuses as invalid, sends the rest and reports the refusal', async () => {
    const send = jest
      .fn()
      .mockRejectedValueOnce(new ApiError(422, 'validation', 'positions[0] is not valid'))
      .mockResolvedValue({ accepted: 1, duplicates: 0 });
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    for (let i = 0; i < 101; i++) {
      await queue.enqueue('s1', point(200 - i));
    }

    await expect(queue.flush('s1')).resolves.toBe('rejected');
    expect(send).toHaveBeenCalledTimes(2);
    expect(await queue.pending('s1')).toBe(0);
  });

  it('lets a 401 through to the session', async () => {
    const queue = createPositionQueue({
      storage: memoryStorage(),
      send: async () => {
        throw new ApiError(401, 'unauthenticated', 'key');
      },
      now: () => NOW,
    });
    await queue.enqueue('s1', point(1));

    await expect(queue.flush('s1')).rejects.toMatchObject({ status: 401 });
    expect(await queue.pending('s1')).toBe(1);
  });

  it('resends a batch whose response was lost, unchanged', async () => {
    const send = jest
      .fn()
      .mockRejectedValueOnce(new NetworkError(new TypeError('timeout')))
      .mockResolvedValue({ accepted: 0, duplicates: 2 });
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    await queue.enqueue('s1', point(2));
    await queue.enqueue('s1', point(1));

    await queue.flush('s1');
    await queue.flush('s1');

    expect(send.mock.calls[1]).toEqual(send.mock.calls[0]);
    expect(await queue.pending('s1')).toBe(0);
  });

  it('keeps a point enqueued while a batch is being sent, and sends it next', async () => {
    let release: () => void = () => {};
    const send = jest
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<{ accepted: number; duplicates: number }>((resolve) => {
            release = () => resolve({ accepted: 1, duplicates: 0 });
          }),
      )
      .mockResolvedValue({ accepted: 1, duplicates: 0 });
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    await queue.enqueue('s1', point(2));

    const flushing = queue.flush('s1');
    await new Promise((r) => setTimeout(r, 0));
    await queue.enqueue('s1', point(1)); // does not wait for the network
    release();
    await flushing;

    expect(send.mock.calls.map(([, points]) => points)).toEqual([[point(2)], [point(1)]]);
    expect(await queue.pending('s1')).toBe(0);
  });

  it('keeps shipments apart', async () => {
    const send = jest.fn(async () => ({ accepted: 1, duplicates: 0 }));
    const queue = createPositionQueue({ storage: memoryStorage(), send, now: () => NOW });
    await queue.enqueue('s1', point(1));
    await queue.enqueue('s2', point(1));

    await queue.flush('s1');

    expect(await queue.pending('s1')).toBe(0);
    expect(await queue.pending('s2')).toBe(1);
  });
});

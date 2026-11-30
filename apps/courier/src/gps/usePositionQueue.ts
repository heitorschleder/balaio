import AsyncStorage from '@react-native-async-storage/async-storage';

import type { Client } from '../api/client';
import { useClient } from '../session/SessionContext';
import { createPositionQueue, type PositionQueue } from './queue';

const queues = new WeakMap<Client, PositionQueue>();

/** One queue per signed-in client, so every screen shares its lock and in-flight flushes. */
export function usePositionQueue(): PositionQueue {
  const client = useClient();
  let queue = queues.get(client);
  if (!queue) {
    queue = createPositionQueue({ storage: AsyncStorage, send: client.sendPositions });
    queues.set(client, queue);
  }
  return queue;
}

import { openDB, type IDBPDatabase } from 'idb';
import type { DoorSnapshot, SyncItem } from '../portaria';

const DB_NAME = 'fasttique-portaria';
const DB_VERSION = 1;

interface SnapshotRecord {
  eventId: string;
  snapshot: DoorSnapshot;
  etag: string | null;
  savedAt: string;
}

interface QueueRecord {
  id: string;
  eventId: string;
  item: SyncItem;
  createdAt: string;
}

let dbPromise: Promise<IDBPDatabase> | null = null;

function db(): Promise<IDBPDatabase> {
  if (!dbPromise) {
    dbPromise = openDB(DB_NAME, DB_VERSION, {
      upgrade(database) {
        if (!database.objectStoreNames.contains('snapshots')) {
          database.createObjectStore('snapshots', { keyPath: 'eventId' });
        }
        if (!database.objectStoreNames.contains('consumed')) {
          const store = database.createObjectStore('consumed', { keyPath: ['eventId', 'ticketId'] });
          store.createIndex('byEvent', 'eventId');
        }
        if (!database.objectStoreNames.contains('queue')) {
          const store = database.createObjectStore('queue', { keyPath: 'id' });
          store.createIndex('byEvent', 'eventId');
        }
      },
    });
  }
  return dbPromise;
}

export async function saveSnapshot(eventId: string, snapshot: DoorSnapshot, etag: string | null): Promise<void> {
  const database = await db();
  await database.put('snapshots', { eventId, snapshot, etag, savedAt: new Date().toISOString() });
}

export async function loadSnapshot(eventId: string): Promise<{ snapshot: DoorSnapshot; etag: string | null } | null> {
  const database = await db();
  const record = (await database.get('snapshots', eventId)) as SnapshotRecord | undefined;
  if (!record) {
    return null;
  }
  return { snapshot: record.snapshot, etag: record.etag };
}

export async function markConsumed(eventId: string, ticketId: string): Promise<void> {
  const database = await db();
  await database.put('consumed', { eventId, ticketId, consumedAt: new Date().toISOString() });
}

export async function isConsumed(eventId: string, ticketId: string): Promise<boolean> {
  const database = await db();
  const record = await database.get('consumed', [eventId, ticketId]);
  return Boolean(record);
}

export async function enqueueAction(eventId: string, item: SyncItem): Promise<void> {
  const database = await db();
  const record: QueueRecord = {
    id: item.clientEventId,
    eventId,
    item,
    createdAt: new Date().toISOString(),
  };
  await database.put('queue', record);
}

/**
 * Atomically marks a ticket as consumed and enqueues its check-in in a single
 * IndexedDB transaction (P1.11). Returns false when the ticket was already
 * consumed, so two concurrent scans cannot enqueue duplicates.
 */
export async function consumeAndEnqueue(
  eventId: string,
  ticketId: string,
  item: SyncItem,
): Promise<boolean> {
  const database = await db();
  const tx = database.transaction(['consumed', 'queue'], 'readwrite');
  const consumedStore = tx.objectStore('consumed');
  const existing = await consumedStore.get([eventId, ticketId]);
  if (existing) {
    await tx.done;
    return false;
  }
  await consumedStore.put({ eventId, ticketId, consumedAt: new Date().toISOString() });
  const record: QueueRecord = {
    id: item.clientEventId,
    eventId,
    item,
    createdAt: new Date().toISOString(),
  };
  await tx.objectStore('queue').put(record);
  await tx.done;
  return true;
}

export async function listQueue(eventId: string): Promise<SyncItem[]> {
  const database = await db();
  const records = (await database.getAllFromIndex('queue', 'byEvent', eventId)) as QueueRecord[];
  return records
    .sort((a, b) => a.createdAt.localeCompare(b.createdAt))
    .map((record) => record.item);
}

export async function queueSize(eventId: string): Promise<number> {
  return (await listQueue(eventId)).length;
}

export async function clearQueue(_eventId: string, clientEventIds: string[]): Promise<void> {
  const database = await db();
  const tx = database.transaction('queue', 'readwrite');
  for (const id of clientEventIds) {
    await tx.store.delete(id);
  }
  await tx.done;
}

export async function clearAllQueue(eventId: string): Promise<void> {
  const items = await listQueue(eventId);
  await clearQueue(eventId, items.map((item) => item.clientEventId));
}

export async function wipeLocalData(): Promise<void> {
  const database = await db();
  const tx = database.transaction(['snapshots', 'consumed', 'queue'], 'readwrite');
  await Promise.all([
    tx.objectStore('snapshots').clear(),
    tx.objectStore('consumed').clear(),
    tx.objectStore('queue').clear(),
  ]);
  await tx.done;
}

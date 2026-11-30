import { listQueue, clearQueue } from './db';
import { fetchSnapshot, syncBatch, type SyncOutcome } from '../portaria';

export async function syncOfflineQueue(
  eventId: string,
  deviceId: string,
  snapshotVersion: string | null,
  onProgress?: (outcome: SyncOutcome) => void,
): Promise<SyncOutcome | null> {
  const items = await listQueue(eventId);
  if (items.length === 0) {
    return null;
  }

  const chunkSize = 200;
  let lastOutcome: SyncOutcome | null = null;
  for (let index = 0; index < items.length; index += chunkSize) {
    const chunk = items.slice(index, index + chunkSize);
    const outcome = await syncBatch(eventId, {
      deviceId,
      snapshotVersion,
      items: chunk,
    });
    lastOutcome = outcome;
    onProgress?.(outcome);
    const confirmedIds = (outcome.results ?? [])
      .filter((result) => result.outcome === 'APPLIED' || result.outcome === 'REPLAYED')
      .map((result) => result.clientEventId);
    if (confirmedIds.length > 0) {
      await clearQueue(eventId, confirmedIds);
    }
  }

  // Refresh snapshot after a successful sync when possible.
  try {
    const result = await fetchSnapshot(eventId, snapshotVersion);
    if (!result.notModified && result.snapshot) {
      await (await import('./db')).saveSnapshot(eventId, result.snapshot, result.etag);
    }
  } catch {
    // Network may have dropped again; queue is already cleared by idempotent ids.
  }

  return lastOutcome;
}

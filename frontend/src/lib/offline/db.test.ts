import 'fake-indexeddb/auto';
import { beforeEach, describe, expect, it } from 'vitest';
import { consumeAndEnqueue, isConsumed, queueSize, wipeLocalData } from './db';

const EVENT_ID = 'event-1';

function checkIn(clientEventId: string, ticketId: string) {
  return {
    type: 'CHECKIN' as const,
    clientEventId,
    qrToken: `token-${ticketId}`,
    scannedAt: new Date().toISOString(),
    locallyValidated: true,
  };
}

describe('consumeAndEnqueue', () => {
  beforeEach(async () => {
    await wipeLocalData();
  });

  it('marks the ticket as consumed and enqueues exactly once', async () => {
    const accepted = await consumeAndEnqueue(EVENT_ID, 'ticket-1', checkIn('client-1', 'ticket-1'));

    expect(accepted).toBe(true);
    expect(await isConsumed(EVENT_ID, 'ticket-1')).toBe(true);
    expect(await queueSize(EVENT_ID)).toBe(1);
  });

  it('rejects a second scan of the same ticket without adding to the queue', async () => {
    await consumeAndEnqueue(EVENT_ID, 'ticket-1', checkIn('client-1', 'ticket-1'));

    const accepted = await consumeAndEnqueue(EVENT_ID, 'ticket-1', checkIn('client-2', 'ticket-1'));

    expect(accepted).toBe(false);
    expect(await queueSize(EVENT_ID)).toBe(1);
  });

  it('accepts concurrent scans of the same ticket only once', async () => {
    const results = await Promise.all([
      consumeAndEnqueue(EVENT_ID, 'ticket-1', checkIn('client-1', 'ticket-1')),
      consumeAndEnqueue(EVENT_ID, 'ticket-1', checkIn('client-2', 'ticket-1')),
    ]);

    expect(results.filter(Boolean)).toHaveLength(1);
    expect(await queueSize(EVENT_ID)).toBe(1);
  });
});

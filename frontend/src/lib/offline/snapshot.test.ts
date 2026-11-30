import { describe, expect, it } from 'vitest';
import {
  findTicketByHash,
  markTicketCheckedIn,
  searchSnapshot,
  visibleCpfDigits,
} from './snapshot';

const snapshot = {
  eventId: 'event-1',
  version: 'W/"abc"',
  generatedAt: '2026-01-01T00:00:00Z',
  tickets: [
    {
      id: 'ticket-1',
      qrTokenHash: 'hash-1',
      status: 'VALID',
      category: 'PAID',
      holderName: 'Maria da Silva',
      cpfMasked: '***.456.789-**',
      checkedInAt: null,
      checkedInByName: null,
    },
    {
      id: 'ticket-2',
      qrTokenHash: 'hash-2',
      status: 'CHECKED_IN',
      category: 'ARTIST',
      holderName: 'João Baterista',
      cpfMasked: null,
      checkedInAt: '2026-01-01T00:00:00Z',
      checkedInByName: 'Maria',
    },
  ],
  totals: { checkedInTickets: 1, doorSales: 2, totalEntries: 3 },
};

describe('offline snapshot', () => {
  it('finds a ticket by hash', () => {
    expect(findTicketByHash(snapshot, 'HASH-1')?.id).toBe('ticket-1');
  });

  it('searches by name ignoring accents', () => {
    const result = searchSnapshot(snapshot, 'maria');
    expect(result).toHaveLength(1);
    expect(result[0].ticketId).toBe('ticket-1');
  });

  it('searches by visible CPF digits', () => {
    expect(visibleCpfDigits('***.456.789-**')).toBe('456789');
    const result = searchSnapshot(snapshot, '456789');
    expect(result.map((item) => item.ticketId)).toEqual(['ticket-1']);
  });

  it('marks a ticket checked in and increments totals', () => {
    const next = markTicketCheckedIn(snapshot, 'ticket-1', '2026-01-02T00:00:00Z', 'Portaria');
    const ticket = next.tickets.find((item) => item.id === 'ticket-1');
    expect(ticket?.status).toBe('CHECKED_IN');
    expect(next.totals.checkedInTickets).toBe(2);
    expect(next.totals.totalEntries).toBe(4);
  });
});

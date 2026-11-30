import type { DoorSnapshot, SearchItem, SnapshotTicket, Totals } from '../portaria';

/**
 * Pure snapshot helpers (contracts §7.1/§7.3). They are intentionally free of
 * IndexedDB/network access so the offline matching rules can be unit tested.
 */

export function normalizeName(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();
}

/** Digits visible in `***.456.789-**` (positions 4–9 of the CPF). */
export function visibleCpfDigits(cpfMasked: string | null): string {
  if (!cpfMasked) {
    return '';
  }
  return cpfMasked.replace(/\D/g, '');
}

export function findTicketByHash(
  snapshot: DoorSnapshot | null,
  hash: string,
): SnapshotTicket | null {
  if (!snapshot) {
    return null;
  }
  const target = hash.toLowerCase();
  return snapshot.tickets.find((ticket) => ticket.qrTokenHash.toLowerCase() === target) ?? null;
}

export function findTicketById(
  snapshot: DoorSnapshot | null,
  ticketId: string,
): SnapshotTicket | null {
  return snapshot?.tickets.find((ticket) => ticket.id === ticketId) ?? null;
}

export function searchSnapshot(
  snapshot: DoorSnapshot | null,
  query: string,
  limit = 20,
): SearchItem[] {
  if (!snapshot) {
    return [];
  }
  const term = query.trim();
  if (term.length < 3) {
    return [];
  }

  const digits = term.replace(/\D/g, '');
  const byCpf = digits.length >= 3 && /^[0-9.\-\s]+$/.test(term);
  const needle = normalizeName(term);

  const matches = snapshot.tickets.filter((ticket) => {
    if (byCpf) {
      const visible = visibleCpfDigits(ticket.cpfMasked);
      if (!visible) {
        return false;
      }
      if (digits.length >= 11) {
        return visible === digits.slice(3, 9);
      }
      if (digits.length >= 6) {
        return visible === digits.slice(-6);
      }
      return false;
    }
    return normalizeName(ticket.holderName).includes(needle);
  });

  return matches.slice(0, limit).map(toSearchItem);
}

export function toSearchItem(ticket: SnapshotTicket): SearchItem {
  return {
    ticketId: ticket.id,
    holderName: ticket.holderName,
    cpfMasked: ticket.cpfMasked,
    category: ticket.category,
    status: ticket.status,
    checkedInAt: ticket.checkedInAt,
    checkedInByName: ticket.checkedInByName,
  };
}

export function markTicketCheckedIn(
  snapshot: DoorSnapshot,
  ticketId: string,
  at: string,
  checkedInByName: string | null,
): DoorSnapshot {
  let counted = 0;
  const tickets = snapshot.tickets.map((ticket) => {
    if (ticket.id !== ticketId) {
      return ticket;
    }
    if (ticket.status === 'VALID') {
      counted = 1;
    }
    return {
      ...ticket,
      status: 'CHECKED_IN',
      checkedInAt: at,
      checkedInByName,
    };
  });

  if (counted === 0) {
    return { ...snapshot, tickets };
  }

  return {
    ...snapshot,
    tickets,
    totals: {
      ...snapshot.totals,
      checkedInTickets: snapshot.totals.checkedInTickets + 1,
      totalEntries: snapshot.totals.totalEntries + 1,
    },
  };
}

export function adjustTotals(totals: Totals, delta: number): Totals {
  const doorSales = Math.max(0, totals.doorSales + delta);
  return {
    ...totals,
    doorSales,
    totalEntries: totals.checkedInTickets + doorSales,
  };
}

export function adjustDoorTotals(snapshot: DoorSnapshot, delta: number): DoorSnapshot {
  return { ...snapshot, totals: adjustTotals(snapshot.totals, delta) };
}

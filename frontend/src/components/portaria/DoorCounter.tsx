import { useState } from 'react';
import { doorSale, type Totals } from '../../lib/portaria';

interface Props {
  eventId: string;
  deviceId: string;
  totals: Totals;
  onTotals: (totals: Totals) => void;
  onEnqueue: (delta: 1 | -1) => Promise<void>;
}

export default function DoorCounter({ eventId, deviceId, totals, onTotals, onEnqueue }: Props) {
  const [busy, setBusy] = useState(false);

  async function apply(delta: 1 | -1) {
    setBusy(true);
    try {
      const response = await doorSale(eventId, {
        delta,
        deviceId,
        clientEventId: crypto.randomUUID(),
      });
      onTotals(response.totals);
    } catch {
      await onEnqueue(delta);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="space-y-4 rounded-card border border-slate-200 bg-white p-5">
      <div className="grid grid-cols-3 gap-3 text-center">
        <div>
          <p className="text-xs text-slate-500">Check-ins</p>
          <p className="text-2xl font-bold">{totals.checkedInTickets}</p>
        </div>
        <div>
          <p className="text-xs text-slate-500">Porta</p>
          <p className="text-2xl font-bold">{totals.doorSales}</p>
        </div>
        <div>
          <p className="text-xs text-slate-500">Total</p>
          <p className="text-2xl font-bold">{totals.totalEntries}</p>
        </div>
      </div>
      <div className="flex gap-3">
        <button
          type="button"
          disabled={busy}
          onClick={() => void apply(-1)}
          className="flex-1 rounded-card border border-slate-300 py-3 text-lg font-bold"
        >
          −1
        </button>
        <button
          type="button"
          disabled={busy}
          onClick={() => void apply(1)}
          className="flex-1 rounded-card bg-brand-600 py-3 text-lg font-bold text-white"
        >
          +1
        </button>
      </div>
    </section>
  );
}

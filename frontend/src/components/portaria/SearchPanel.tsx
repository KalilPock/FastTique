import { useEffect, useState } from 'react';
import { searchTickets, type SearchItem } from '../../lib/portaria';
import { searchSnapshot } from '../../lib/offline/snapshot';
import type { DoorSnapshot } from '../../lib/portaria';

interface Props {
  eventId: string;
  snapshot: DoorSnapshot | null;
  onManualCheckIn: (ticketId: string) => Promise<void>;
}

export default function SearchPanel({ eventId, snapshot, onManualCheckIn }: Props) {
  const [query, setQuery] = useState('');
  const [items, setItems] = useState<SearchItem[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (query.trim().length < 3) {
      setItems([]);
      return;
    }

    const timer = window.setTimeout(() => {
      void runSearch();
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  async function runSearch() {
    setBusy(true);
    setError(null);
    try {
      if (navigator.onLine) {
        const response = await searchTickets(eventId, query);
        setItems(response.items);
      } else {
        setItems(searchSnapshot(snapshot, query));
      }
    } catch {
      setItems(searchSnapshot(snapshot, query));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-3">
      <input
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        placeholder="Nome ou CPF (mín. 3 caracteres)"
        className="w-full rounded-card border border-slate-300 px-3 py-2 text-sm"
      />
      {busy && <p className="text-sm text-slate-500">Buscando…</p>}
      {error && <p className="text-sm text-red-700">{error}</p>}
      <div className="space-y-2">
        {items.map((item) => (
          <article key={item.ticketId} className="flex items-center justify-between rounded-card border border-slate-200 bg-white p-3">
            <div>
              <p className="text-sm font-semibold">{item.holderName}</p>
              <p className="text-xs text-slate-500">
                {item.cpfMasked ?? '—'} · {item.category} · {item.status}
              </p>
            </div>
            {item.status === 'VALID' && (
              <button
                type="button"
                onClick={() => void onManualCheckIn(item.ticketId)}
                className="rounded-card bg-brand-600 px-3 py-2 text-xs font-semibold text-white"
              >
                Check-in
              </button>
            )}
          </article>
        ))}
      </div>
    </div>
  );
}

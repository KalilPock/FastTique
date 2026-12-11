import { useCallback, useEffect, useState } from 'react';
import { clearSession, getCurrentUser, type AuthUser } from '../../lib/auth';
import { fetchSnapshot, manualCheckIn, scan, type DoorSnapshot, type ScanResponse, type Totals } from '../../lib/portaria';
import {
  loadSnapshot,
  saveSnapshot,
  markConsumed,
  consumeAndEnqueue,
  enqueueAction,
  queueSize,
  wipeLocalData,
} from '../../lib/offline/db';
import { getOrCreateDeviceId } from '../../lib/offline/device';
import { syncOfflineQueue } from '../../lib/offline/sync';
import { sha256Hex } from '../../lib/offline/hash';
import { findTicketByHash } from "../../lib/offline/snapshot";
import { playSound } from '../../lib/offline/audio';
import Scanner from './Scanner';
import ScanFeedback from './ScanFeedback';
import SearchPanel from './SearchPanel';
import DoorCounter from './DoorCounter';
import SyncStatus from './SyncStatus';

type Tab = 'scan' | 'search' | 'door' | 'sync';

export default function PortariaApp() {
  const [user, setUser] = useState<AuthUser | null | undefined>(undefined);
  const [eventId, setEventId] = useState('');
  const [deviceId] = useState(() => getOrCreateDeviceId());
  const [tab, setTab] = useState<Tab>('scan');
  const [snapshot, setSnapshot] = useState<DoorSnapshot | null>(null);
  const [etag, setEtag] = useState<string | null>(null);
  const [totals, setTotals] = useState<Totals>({ checkedInTickets: 0, doorSales: 0, totalEntries: 0 });
  const [outcome, setOutcome] = useState<ScanResponse | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [online, setOnline] = useState(typeof navigator === 'undefined' ? true : navigator.onLine);
  const [queueCount, setQueueCount] = useState(0);
  const [lastSync, setLastSync] = useState<string | null>(null);
  const [conflicts, setConflicts] = useState(0);
  const [syncBusy, setSyncBusy] = useState(false);

  useEffect(() => {
    const current = getCurrentUser();
    if (!current) {
      window.location.replace('/entrar');
      setUser(null);
      return;
    }
    if (current.role !== 'DOOR_OPERATOR' && current.role !== 'ORGANIZER' && current.role !== 'PLATFORM_ADMIN') {
      window.location.replace('/entrar');
      setUser(null);
      return;
    }
    setUser(current);
    const preferred = current.events[0];
    setEventId(preferred?.id ?? '');
  }, []);

  async function refreshSnapshot(force = false) {
    if (!eventId) {
      return;
    }
    try {
      const result = await fetchSnapshot(eventId, force ? null : etag);
      if (result.notModified) {
        setEtag(result.etag ?? etag);
        return;
      }
      setSnapshot(result.snapshot);
      setEtag(result.etag);
      setTotals(result.snapshot.totals);
      await saveSnapshot(eventId, result.snapshot, result.etag);
    } catch {
      const cached = await loadSnapshot(eventId);
      if (cached) {
        setSnapshot(cached.snapshot);
        setEtag(cached.etag);
        setTotals(cached.snapshot.totals);
      }
    }
  }

  useEffect(() => {
    if (!eventId) {
      return;
    }
    void refreshSnapshot(true);
    const interval = window.setInterval(() => void refreshSnapshot(), 60_000);
    const onlineHandler = () => {
      setOnline(true);
      void refreshSnapshot();
      void handleSync();
    };
    const offlineHandler = () => setOnline(false);
    window.addEventListener('online', onlineHandler);
    window.addEventListener('offline', offlineHandler);
    return () => {
      window.clearInterval(interval);
      window.removeEventListener('online', onlineHandler);
      window.removeEventListener('offline', offlineHandler);
    };
  }, [eventId]);

  useEffect(() => {
    if (!eventId) {
      return;
    }
    void queueSize(eventId).then(setQueueCount);
  }, [eventId, conflicts, syncBusy]);

  const handleScan = useCallback(async (value: string) => {
    setMessage(null);
    const clientEventId = crypto.randomUUID();

    if (online) {
      try {
        const response = await scan(eventId, { qrToken: value, deviceId, clientEventId });
        setOutcome(response);
        setTotals(response.totals);
        if (response.ticket) {
          await markConsumed(eventId, response.ticket.id);
        }
        return;
      } catch {
        // Fall through to offline validation.
      }
    }

    try {
      const hash = await sha256Hex(value);
      const ticket = findTicketByHash(snapshot, hash);
      if (!ticket) {
        setMessage('Não encontrado offline — use a busca ou aguarde a rede.');
        playSound('negado');
        setOutcome(null);
        return;
      }
      if (ticket.status === 'CHECKED_IN') {
        setMessage('Já utilizado.');
        playSound('negado');
        setOutcome(null);
        return;
      }
      const accepted = await consumeAndEnqueue(eventId, ticket.id, {
        type: 'CHECKIN',
        clientEventId,
        qrToken: value,
        scannedAt: new Date().toISOString(),
        locallyValidated: true,
      });
      if (!accepted) {
        setMessage('Já utilizado.');
        playSound('negado');
        setOutcome(null);
        return;
      }
      setQueueCount((count) => count + 1);
      setMessage('Liberado (offline)');
      playSound('liberado');
      setOutcome(null);
      setTotals((current) => ({
        ...current,
        checkedInTickets: current.checkedInTickets + 1,
        totalEntries: current.totalEntries + 1,
      }));
    } catch {
      setMessage('Não foi possível validar offline.');
      playSound('negado');
    }
  }, [online, eventId, deviceId, snapshot]);

  async function handleManualCheckIn(ticketId: string) {
    const clientEventId = crypto.randomUUID();
    if (online) {
      try {
        const response = await manualCheckIn(eventId, ticketId, { deviceId, clientEventId });
        setOutcome(response);
        setTotals(response.totals);
        await markConsumed(eventId, ticketId);
        return;
      } catch {
        // Fall through.
      }
    }

    const ticket = snapshot?.tickets.find((item) => item.id === ticketId);
    if (ticket && ticket.status === 'VALID') {
      const accepted = await consumeAndEnqueue(eventId, ticketId, {
        type: 'CHECKIN_MANUAL',
        clientEventId,
        ticketId,
        scannedAt: new Date().toISOString(),
        locallyValidated: true,
      });
      if (!accepted) {
        setMessage('Já utilizado.');
        playSound('negado');
        return;
      }
      setQueueCount((count) => count + 1);
      setMessage('Check-in manual enfileirado (offline).');
      playSound('liberado');
    } else {
      setMessage('Já utilizado.');
      playSound('negado');
    }
  }

  async function handleDoorEnqueue(delta: 1 | -1) {
    const clientEventId = crypto.randomUUID();
    await enqueueAction(eventId, {
      type: 'DOOR_SALE',
      clientEventId,
      delta,
      scannedAt: new Date().toISOString(),
      locallyValidated: false,
    });
    setQueueCount((count) => count + 1);
    setTotals((current) => ({
      ...current,
      doorSales: Math.max(0, current.doorSales + delta),
      totalEntries: current.checkedInTickets + Math.max(0, current.doorSales + delta),
    }));
  }

  async function handleSync() {
    if (!eventId) {
      return;
    }
    setSyncBusy(true);
    try {
      const outcome = await syncOfflineQueue(eventId, deviceId, etag, (result) => {
        setTotals(result.totals);
        setConflicts((count) => count + result.conflicts);
      });
      if (outcome) {
        setLastSync(new Date().toLocaleTimeString('pt-BR'));
      }
      await queueSize(eventId).then(setQueueCount);
      await refreshSnapshot();
    } finally {
      setSyncBusy(false);
    }
  }

  async function handleLogout() {
    if (eventId) {
      const pending = await queueSize(eventId);
      setQueueCount(pending);
      if (pending > 0) {
        setTab('sync');
        setMessage(`Há ${pending} ação(ões) pendente(s). Sincronize antes de sair.`);
        return;
      }
    }
    await wipeLocalData();
    clearSession();
    window.location.assign('/entrar');
  }

  if (user === undefined) {
    return <p className="px-5 py-10 text-center text-sm text-slate-500">Carregando portaria…</p>;
  }
  if (user === null) {
    return <p className="px-5 py-10 text-center text-sm text-slate-500">Redirecionando…</p>;
  }

  const selected = user.events.find((event) => event.id === eventId);

  return (
    <main className="mx-auto min-h-dvh max-w-md px-4 pb-16 pt-4">
      <header className="flex items-center justify-between border-b border-slate-200 pb-4">
        <div>
          <a href="/" className="text-sm font-semibold uppercase tracking-widest text-brand-600">
            FastTique
          </a>
          <h1 className="text-xl font-bold text-slate-900">{selected?.title ?? 'Portaria'}</h1>
          <p className="text-xs text-slate-500">{user.displayName}</p>
        </div>
        <button
          type="button"
          onClick={() => void handleLogout()}
          className="rounded-card border border-slate-300 px-3 py-2 text-sm font-semibold text-slate-700"
        >
          Sair
        </button>
      </header>

      <nav className="mt-4 flex gap-2 overflow-x-auto" role="tablist" aria-label="Seções da portaria">
        {(['scan', 'search', 'door', 'sync'] as Tab[]).map((item) => (
          <button
            key={item}
            type="button"
            role="tab"
            aria-selected={tab === item}
            onClick={() => setTab(item)}
            className={[
              'rounded-card px-4 py-2 text-sm font-semibold whitespace-nowrap',
              tab === item ? 'bg-brand-600 text-white' : 'border border-slate-300 text-slate-700',
            ].join(' ')}
          >
            {item === 'scan' ? 'Leitura' : item === 'search' ? 'Busca' : item === 'door' ? 'Porta' : 'Sync'}
          </button>
        ))}
      </nav>

      <div className="mt-4 space-y-4">
        <ScanFeedback outcome={outcome} message={message} />
        {tab === 'scan' && <Scanner onScan={handleScan} />}
        {tab === 'search' && (
          <SearchPanel eventId={eventId} snapshot={snapshot} onManualCheckIn={handleManualCheckIn} />
        )}
        {tab === 'door' && (
          <DoorCounter
            eventId={eventId}
            deviceId={deviceId}
            totals={totals}
            onTotals={setTotals}
            onEnqueue={handleDoorEnqueue}
          />
        )}
        {tab === 'sync' && (
          <SyncStatus
            online={online}
            queueCount={queueCount}
            lastSync={lastSync}
            conflicts={conflicts}
            onSync={() => void handleSync()}
            busy={syncBusy}
          />
        )}
      </div>
    </main>
  );
}

interface Props {
  online: boolean;
  queueCount: number;
  lastSync: string | null;
  conflicts: number;
  onSync: () => void;
  busy: boolean;
}

export default function SyncStatus({ online, queueCount, lastSync, conflicts, onSync, busy }: Props) {
  return (
    <section className="space-y-3 rounded-card border border-slate-200 bg-white p-5">
      <div className="flex items-center justify-between">
        <div>
          <p className="text-sm font-semibold">{online ? 'Online' : 'Offline'}</p>
          <p className="text-xs text-slate-500">
            Fila: {queueCount} · Última sincronização: {lastSync ?? '—'}
          </p>
          {conflicts > 0 && (
            <p className="text-xs text-amber-700">{conflicts} conflito(s) pendente(s)</p>
          )}
        </div>
        <button
          type="button"
          onClick={onSync}
          disabled={busy || queueCount === 0}
          className="rounded-card border border-brand-600 px-3 py-2 text-xs font-semibold text-brand-700 disabled:opacity-50"
        >
          {busy ? 'Sincronizando…' : 'Sincronizar'}
        </button>
      </div>
    </section>
  );
}

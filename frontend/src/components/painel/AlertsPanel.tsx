import { useEffect, useState } from 'react';
import { ApiError } from '../../lib/api';
import { acknowledgeAlert, listAlerts, type AlertItem } from '../../lib/organizer';

interface Props {
  eventId: string;
}

const resultLabels: Record<string, string> = {
  CONFLICT_DUPLICATE: 'Leitura duplicada',
  CONFLICT_UNKNOWN_TOKEN: 'Token desconhecido',
  CONFLICT_CANCELLED: 'Ingresso cancelado',
};

function formatMoment(iso: string | null): string {
  if (!iso) {
    return '—';
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString('pt-BR');
}

export default function AlertsPanel({ eventId }: Props) {
  const [scope, setScope] = useState<'open' | 'all'>('open');
  const [items, setItems] = useState<AlertItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<number | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let active = true;
    setError(null);
    listAlerts(eventId, scope)
      .then((response) => {
        if (active) {
          setItems(response.items);
        }
      })
      .catch((cause) => {
        if (active) {
          setError(cause instanceof ApiError ? cause.message : 'Não foi possível carregar os alertas.');
        }
      });
    return () => {
      active = false;
    };
  }, [eventId, scope, reloadKey]);

  async function acknowledge(id: number) {
    setBusy(id);
    setError(null);
    try {
      await acknowledgeAlert(eventId, id);
      setReloadKey((key) => key + 1);
    } catch (cause) {
      setError(cause instanceof ApiError ? cause.message : 'Não foi possível confirmar o alerta.');
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className="space-y-4">
      <section className="space-y-3 rounded-card border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold text-slate-900">Alertas de portaria</h2>
            <p className="text-sm text-slate-600">
              Conflitos de leitura offline e tentativas duplicadas para revisão.
            </p>
          </div>
          <div className="flex gap-2" role="group" aria-label="Filtro de alertas">
            <button
              type="button"
              onClick={() => setScope('open')}
              aria-pressed={scope === 'open'}
              className={[
                'rounded-card px-3 py-2 text-xs font-semibold',
                scope === 'open'
                  ? 'bg-brand-600 text-white'
                  : 'border border-slate-300 text-slate-700',
              ].join(' ')}
            >
              Abertos
            </button>
            <button
              type="button"
              onClick={() => setScope('all')}
              aria-pressed={scope === 'all'}
              className={[
                'rounded-card px-3 py-2 text-xs font-semibold',
                scope === 'all'
                  ? 'bg-brand-600 text-white'
                  : 'border border-slate-300 text-slate-700',
              ].join(' ')}
            >
              Todos
            </button>
          </div>
        </div>
      </section>

      {error && (
        <p className="rounded-card bg-red-50 px-4 py-3 text-sm text-red-700" role="alert">
          {error}
        </p>
      )}

      {!items && <p className="text-sm text-slate-600">Carregando alertas…</p>}

      {items?.length === 0 && (
        <p className="rounded-card border border-slate-200 bg-white px-4 py-4 text-sm text-slate-600">
          Nenhum alerta {scope === 'open' ? 'aberto' : 'registrado'}.
        </p>
      )}

      <div className="space-y-3">
        {items?.map((alert) => (
          <article key={alert.id} className="space-y-2 rounded-card border border-slate-200 bg-white p-4">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div>
                <p className="text-sm font-semibold text-slate-900">
                  {resultLabels[alert.result] ?? alert.result}
                </p>
                <p className="text-xs text-slate-600">
                  {alert.holderName ?? 'Titular desconhecido'} ·{' '}
                  {alert.operatorName ?? 'operador desconhecido'} · {alert.deviceId ?? 'dispositivo'}
                </p>
                <p className="text-xs text-slate-500">Leitura em {formatMoment(alert.scannedAt)}</p>
              </div>
              <span
                className={[
                  'rounded-full px-2 py-1 text-xs font-semibold',
                  alert.acknowledgedAt
                    ? 'bg-slate-100 text-slate-600'
                    : 'bg-amber-100 text-amber-800',
                ].join(' ')}
              >
                {alert.acknowledgedAt ? 'Confirmado' : 'Aberto'}
              </span>
            </div>

            {alert.firstCheckIn && (
              <p className="rounded-card bg-slate-50 px-3 py-2 text-xs text-slate-600">
                Primeira entrada em {formatMoment(alert.firstCheckIn.at)} por{' '}
                {alert.firstCheckIn.operatorName ?? 'operador'} ·{' '}
                {alert.firstCheckIn.deviceId ?? 'dispositivo'}
              </p>
            )}

            {!alert.acknowledgedAt && (
              <button
                type="button"
                onClick={() => acknowledge(alert.id)}
                disabled={busy === alert.id}
                className="rounded-card border border-brand-600 px-3 py-2 text-xs font-semibold text-brand-700 disabled:opacity-50"
              >
                {busy === alert.id ? 'Confirmando…' : 'Confirmar alerta'}
              </button>
            )}
          </article>
        ))}
      </div>
    </div>
  );
}

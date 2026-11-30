import { useEffect, useRef, useState } from 'react';
import { ApiError } from '../../lib/api';
import { formatBRL } from '../../lib/money';
import { fetchDashboard, type Dashboard as DashboardData } from '../../lib/organizer';

interface Props {
  eventId: string;
}

const POLL_MS = 3_000;

const lotStatusLabels: Record<string, string> = {
  ACTIVE: 'Ativo',
  SOLD_OUT: 'Esgotado',
  UPCOMING: 'Em breve',
};

export default function Dashboard({ eventId }: Props) {
  const [data, setData] = useState<DashboardData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [updatedAt, setUpdatedAt] = useState<string | null>(null);
  const etag = useRef<string | null>(null);

  useEffect(() => {
    let active = true;
    etag.current = null;
    setData(null);

    async function load() {
      try {
        const result = await fetchDashboard(eventId, etag.current);
        if (!active) {
          return;
        }
        etag.current = result.etag;
        if (!result.notModified) {
          setData(result.dashboard);
          setUpdatedAt(new Date(result.dashboard.generatedAt).toLocaleTimeString('pt-BR'));
        }
        setError(null);
      } catch (cause) {
        if (!active) {
          return;
        }
        setError(
          cause instanceof ApiError && cause.status === 404
            ? 'Evento não encontrado para esta conta.'
            : 'Não foi possível atualizar o painel.',
        );
      }
    }

    void load();
    const timer = window.setInterval(load, POLL_MS);
    const onVisibility = () => {
      if (!document.hidden) {
        void load();
      }
    };
    document.addEventListener('visibilitychange', onVisibility);

    return () => {
      active = false;
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisibility);
    };
  }, [eventId]);

  if (!data) {
    return (
      <section className="rounded-card border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-bold text-slate-900">Painel do evento</h2>
        <p className="mt-2 text-sm text-slate-600">
          {error ?? 'Carregando indicadores…'}
        </p>
      </section>
    );
  }

  const revenue = data.revenue;

  return (
    <div className="space-y-4">
      <section className="rounded-card border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold text-slate-900">Faturamento</h2>
            <p className="text-xs text-slate-500">
              {updatedAt ? `Atualizado às ${updatedAt}` : 'Atualizando…'}
            </p>
          </div>
          <span className="rounded-full bg-brand-50 px-3 py-1 text-xs font-semibold text-brand-700">
            {revenue.paidOrders} pagos · {revenue.pendingOrders} pendentes
          </span>
        </div>

        <dl className="mt-4 grid grid-cols-2 gap-3">
          <Metric label="Bruto" value={formatBRL(revenue.grossCents)} emphasis />
          <Metric label="Líquido" value={formatBRL(revenue.organizerNetCents)} emphasis />
          <Metric label="Taxa da plataforma" value={formatBRL(revenue.platformFeeCents)} />
          <Metric label="Tarifa do gateway" value={formatBRL(revenue.gatewayFeeCents)} />
        </dl>
      </section>

      <section className="rounded-card border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-bold text-slate-900">Entradas consolidadas</h2>
        <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <Metric label="Check-ins" value={String(data.checkins.total)} />
          <Metric label="Cortesias usadas" value={String(data.checkins.courtesy)} />
          <Metric label="Vendas na porta" value={String(data.door.sales)} />
          <Metric label="Total de entradas" value={String(data.totalEntries)} emphasis />
        </dl>
        <p className="mt-3 text-xs text-slate-500">
          Total de entradas = check-ins + vendas na porta. Use este número para conferir as
          pulseiras entregues.
        </p>
      </section>

      <section className="rounded-card border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-bold text-slate-900">Lotes</h2>
        <ul className="mt-3 space-y-3">
          {data.lots.map((lot) => (
            <li key={lot.lotId} className="rounded-card border border-slate-100 bg-slate-50 p-3">
              <div className="flex items-center justify-between gap-2">
                <span className="text-sm font-semibold text-slate-900">{lot.name}</span>
                <span className="rounded-full bg-white px-2 py-1 text-xs font-semibold text-slate-700">
                  {lotStatusLabels[lot.status] ?? lot.status}
                </span>
              </div>
              <p className="mt-1 text-xs text-slate-600">
                {formatBRL(lot.priceCents)} · {lot.sold}/{lot.capacity} vendidos ·{' '}
                {lot.available} disponíveis · {lot.pendingHold} em reserva
              </p>
            </li>
          ))}
          {data.lots.length === 0 && (
            <li className="text-sm text-slate-600">Nenhum lote cadastrado.</li>
          )}
        </ul>
      </section>

      <section className="rounded-card border border-slate-200 bg-white p-5">
        <h2 className="text-lg font-bold text-slate-900">Cortesias e alertas</h2>
        <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <Metric label="Cortesias emitidas" value={String(data.courtesies.issued)} />
          <Metric label="Conflitos abertos" value={String(data.alerts.openConflicts)} />
          <Metric label="Pagamentos tardios" value={String(data.alerts.latePayments)} />
          <Metric label="E-mails com falha" value={String(data.alerts.emailFailures)} />
        </dl>
      </section>

      {error && (
        <p role="alert" className="rounded-card bg-amber-50 px-4 py-3 text-sm text-amber-800">
          {error} Os dados exibidos podem estar desatualizados.
        </p>
      )}
    </div>
  );
}

function Metric({
  label,
  value,
  emphasis = false,
}: {
  label: string;
  value: string;
  emphasis?: boolean;
}) {
  return (
    <div className="rounded-card border border-slate-100 bg-slate-50 px-3 py-2">
      <dt className="text-xs font-medium uppercase tracking-wide text-slate-500">{label}</dt>
      <dd className={emphasis ? 'text-xl font-bold text-slate-900' : 'text-base font-semibold text-slate-800'}>
        {value}
      </dd>
    </div>
  );
}

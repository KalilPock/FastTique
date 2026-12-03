import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../../lib/api';
import { formatBRL } from '../../lib/money';
import {
  listOrders,
  resendOrderEmail,
  resolveLatePayment,
  type OrderFilters,
  type OrderItem,
  type OrderList,
} from '../../lib/organizer';

interface Props {
  eventId: string;
}

const statusLabels: Record<string, string> = {
  PENDING_PAYMENT: 'Aguardando Pix',
  PAID: 'Pago',
  PAID_LATE: 'Pago após o prazo',
  EXPIRED: 'Expirado',
  CANCELLED: 'Cancelado',
  REFUNDED: 'Estornado',
};

const emailLabels: Record<string, string> = {
  NOT_SENT: 'E-mail não enviado',
  SENT: 'E-mail enviado',
  FAILED: 'E-mail com falha',
};

const errorMessages: Record<string, string> = {
  INVALID_STATE: 'Ação não permitida para o estado atual do pedido.',
  STOCK_UNAVAILABLE: 'O lote não tem saldo suficiente para emitir os ingressos.',
  RATE_LIMITED: 'Muitas tentativas. Aguarde um minuto.',
};

export default function OrdersContingency({ eventId }: Props) {
  const [filters, setFilters] = useState<OrderFilters>({ limit: 50 });
  const [status, setStatus] = useState('');
  const [emailStatus, setEmailStatus] = useState('');
  const [q, setQ] = useState('');
  const [data, setData] = useState<OrderList | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [resendFor, setResendFor] = useState<string | null>(null);
  const [resendEmail, setResendEmail] = useState('');
  const [loadingMore, setLoadingMore] = useState(false);

  useEffect(() => {
    let active = true;
    setError(null);
    listOrders(eventId, filters)
      .then((response) => {
        if (active) {
          setData(response);
        }
      })
      .catch((cause) => {
        if (active) {
          setError(cause instanceof ApiError ? cause.message : 'Não foi possível carregar os pedidos.');
        }
      });
    return () => {
      active = false;
    };
  }, [eventId, filters, reloadKey]);

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFilters({
      status: status || undefined,
      emailStatus: emailStatus || undefined,
      q: q.trim() || undefined,
      limit: 50,
    });
  }

  async function run(orderId: string, action: () => Promise<void>) {
    setBusy(orderId);
    setError(null);
    setMessage(null);
    try {
      await action();
      setReloadKey((key) => key + 1);
    } catch (cause) {
      if (cause instanceof ApiError) {
        setError(errorMessages[cause.code] ?? cause.message);
      } else {
        setError('Não foi possível concluir a ação.');
      }
    } finally {
      setBusy(null);
    }
  }

  async function loadMore() {
    if (!data?.nextCursor) {
      return;
    }
    setLoadingMore(true);
    try {
      const next = await listOrders(eventId, { ...filters, cursor: data.nextCursor });
      setData({ items: [...data.items, ...next.items], nextCursor: next.nextCursor });
    } catch (cause) {
      setError(cause instanceof ApiError ? cause.message : 'Não foi possível carregar mais pedidos.');
    } finally {
      setLoadingMore(false);
    }
  }

  return (
    <div className="space-y-4">
      <form className="space-y-3 rounded-card border border-slate-200 bg-white p-5" onSubmit={applyFilters}>
        <div>
          <h2 className="text-lg font-bold text-slate-900">Pedidos e contingência</h2>
          <p className="text-sm text-slate-600">
            Reenvie o e-mail, emita ingressos de pagamentos tardios ou marque estornos.
          </p>
        </div>

        <div className="grid gap-2 sm:grid-cols-3">
          <label className="block space-y-1">
            <span className="text-sm font-medium text-slate-700">Status</span>
            <select
              value={status}
              onChange={(change) => setStatus(change.target.value)}
              className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
            >
              <option value="">Todos</option>
              {Object.entries(statusLabels).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span className="text-sm font-medium text-slate-700">E-mail</span>
            <select
              value={emailStatus}
              onChange={(change) => setEmailStatus(change.target.value)}
              className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
            >
              <option value="">Todos</option>
              {Object.entries(emailLabels).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label className="block space-y-1">
            <span className="text-sm font-medium text-slate-700">Buscar</span>
            <input
              value={q}
              onChange={(change) => setQ(change.target.value)}
              className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
              placeholder="Nome, e-mail ou CPF"
            />
          </label>
        </div>

        <button
          type="submit"
          className="rounded-card bg-brand-600 px-4 py-3 text-sm font-semibold text-white"
        >
          Filtrar
        </button>
      </form>

      {message && (
        <p className="rounded-card bg-green-50 px-4 py-3 text-sm text-green-800" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="rounded-card bg-red-50 px-4 py-3 text-sm text-red-700" role="alert">
          {error}
        </p>
      )}

      <section className="space-y-3">
        {!data && <p className="text-sm text-slate-600">Carregando pedidos…</p>}
        {data?.items.length === 0 && (
          <p className="rounded-card border border-slate-200 bg-white px-4 py-4 text-sm text-slate-600">
            Nenhum pedido encontrado com estes filtros.
          </p>
        )}

        {data?.items.map((order) => (
          <OrderCard
            key={order.orderId}
            order={order}
            busy={busy === order.orderId}
            resendOpen={resendFor === order.orderId}
            resendEmail={resendEmail}
            onResendEmailChange={setResendEmail}
            onOpenResend={() => {
              setResendFor(order.orderId);
              setResendEmail('');
            }}
            onCancelResend={() => setResendFor(null)}
            onResend={() =>
              run(order.orderId, async () => {
                await resendOrderEmail(
                  eventId,
                  order.orderId,
                  resendEmail.trim() || undefined,
                );
                setResendFor(null);
                setResendEmail('');
                setMessage('Reenvio de e-mail solicitado. O status final aparece na lista.');
              })
            }
            onIssue={() =>
              run(order.orderId, async () => {
                await resolveLatePayment(eventId, order.orderId, 'ISSUE');
                setMessage('Ingressos emitidos para o pagamento tardio.');
              })
            }
            onRefund={() => {
              if (
                !window.confirm(
                  `Marcar o pedido de ${order.buyerName} como estornado? Essa ação não devolve o ingresso automaticamente.`,
                )
              ) {
                return;
              }
              void run(order.orderId, async () => {
                await resolveLatePayment(eventId, order.orderId, 'MARK_REFUNDED');
                setMessage('Pedido marcado como estornado.');
              });
            }}
          />
        ))}

        {data?.nextCursor && (
          <button
            type="button"
            onClick={loadMore}
            disabled={loadingMore}
            className="w-full rounded-card border border-brand-600 px-4 py-3 text-sm font-semibold text-brand-700 disabled:opacity-60"
          >
            {loadingMore ? 'Carregando…' : 'Carregar mais pedidos'}
          </button>
        )}
      </section>
    </div>
  );
}

function OrderCard({
  order,
  busy,
  resendOpen,
  resendEmail,
  onResendEmailChange,
  onOpenResend,
  onCancelResend,
  onResend,
  onIssue,
  onRefund,
}: {
  order: OrderItem;
  busy: boolean;
  resendOpen: boolean;
  resendEmail: string;
  onResendEmailChange: (value: string) => void;
  onOpenResend: () => void;
  onCancelResend: () => void;
  onResend: () => void;
  onIssue: () => void;
  onRefund: () => void;
}) {
  return (
    <article className="space-y-2 rounded-card border border-slate-200 bg-white p-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <p className="text-sm font-semibold text-slate-900">{order.buyerName}</p>
          <p className="text-xs text-slate-600">
            {order.buyerEmailMasked ?? 'sem e-mail'} · {order.buyerCpfMasked ?? 'sem CPF'}
          </p>
          <p className="text-xs text-slate-500">
            {order.lotName ?? 'Lote removido'} · {order.quantity} ingresso(s) ·{' '}
            {formatBRL(order.totalCents)}
          </p>
        </div>
        <div className="text-right">
          <span className="rounded-full bg-slate-100 px-2 py-1 text-xs font-semibold text-slate-700">
            {statusLabels[order.status] ?? order.status}
          </span>
          <p className="mt-1 text-[11px] text-slate-500">
            {emailLabels[order.emailStatus] ?? order.emailStatus}
          </p>
        </div>
      </div>

      <div className="flex flex-wrap gap-2">
        <button
          type="button"
          onClick={onOpenResend}
          disabled={busy || order.status !== 'PAID'}
          className="rounded-card border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-700 disabled:opacity-50"
        >
          Reenviar e-mail
        </button>
        {order.status === 'PAID_LATE' && (
          <>
            <button
              type="button"
              onClick={onIssue}
              disabled={busy}
              className="rounded-card bg-brand-600 px-3 py-2 text-xs font-semibold text-white disabled:opacity-50"
            >
              Emitir ingressos
            </button>
            <button
              type="button"
              onClick={onRefund}
              disabled={busy}
              className="rounded-card border border-red-300 px-3 py-2 text-xs font-semibold text-red-700 disabled:opacity-50"
            >
              Marcar estornado
            </button>
          </>
        )}
      </div>

      {resendOpen && (
        <div className="space-y-2 rounded-card bg-slate-50 p-3">
          <label className="block space-y-1">
            <span className="text-xs font-medium text-slate-700">
              E-mail alternativo (opcional)
            </span>
            <input
              value={resendEmail}
              onChange={(change) => onResendEmailChange(change.target.value)}
              type="email"
              className="w-full rounded-card border border-slate-300 px-3 py-2 text-sm"
              placeholder={order.buyerEmailMasked ?? 'novo@exemplo.com'}
            />
          </label>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={onResend}
              disabled={busy}
              className="rounded-card bg-brand-600 px-3 py-2 text-xs font-semibold text-white disabled:opacity-50"
            >
              Confirmar reenvio
            </button>
            <button
              type="button"
              onClick={onCancelResend}
              className="rounded-card border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-700"
            >
              Cancelar
            </button>
          </div>
        </div>
      )}
    </article>
  );
}

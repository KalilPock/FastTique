import { useEffect, useState } from 'react';
import { API_BASE_URL } from '../../lib/api';
import { formatBRL } from '../../lib/money';
import { formatEventDate, type PublicOrder, type TicketItem } from '../../lib/public';
import QrCode from '../public/QrCode';
import { useOrderPolling } from '../public/useOrderPolling';
import WhatsAppShareButton from './WhatsAppShareButton';

interface Props {
  initialToken?: string;
}

const statusLabels: Record<string, string> = {
  PENDING_PAYMENT: 'Aguardando pagamento',
  PAID: 'Pago',
  EXPIRED: 'Expirado',
  CANCELLED: 'Cancelado',
  PAID_LATE: 'Pago após o prazo',
  REFUNDED: 'Estornado',
};

function ticketStatusLabel(status: string): string {
  if (status === 'VALID') return 'Válido';
  if (status === 'CHECKED_IN') return 'Já utilizado';
  if (status === 'CANCELLED') return 'Cancelado';
  return status;
}

export default function TicketView({ initialToken }: Props) {
  const [token, setToken] = useState(initialToken ?? '');
  const [input, setInput] = useState('');
  const { order, error, loading } = useOrderPolling(token || null, Boolean(token));

  useEffect(() => {
    if (initialToken) {
      return;
    }
    const pathMatch = window.location.pathname.match(/^\/ingresso\/([^/]+)\/?$/);
    const fromPath = pathMatch && pathMatch[1] !== 'index.html' ? decodeURIComponent(pathMatch[1]) : null;
    const fromQuery = new URLSearchParams(window.location.search).get('token');
    const resolved = (fromQuery ?? fromPath)?.trim();
    if (resolved) {
      setToken(resolved);
      setInput(resolved);
    }
  }, [initialToken]);

  function useToken(value: string) {
    const clean = value.trim();
    if (!clean) {
      return;
    }
    setToken(clean);
    const url = new URL(window.location.href);
    url.searchParams.set('token', clean);
    window.history.replaceState({}, '', url.toString());
  }

  return (
    <main className="mx-auto min-h-dvh max-w-xl px-5 pb-16 pt-5">
      <header className="mb-6 flex items-center justify-between">
        <a href="/" className="text-sm font-semibold uppercase tracking-widest text-brand-600">
          FastTique
        </a>
        <span className="text-xs text-slate-500">Meus ingressos</span>
      </header>

      {!token && (
        <section className="space-y-4 rounded-card border border-slate-200 bg-white p-5">
          <h1 className="text-2xl font-bold text-slate-900">Abrir meus ingressos</h1>
          <p className="text-sm text-slate-600">
            Cole o link ou o código recebido por e-mail após a compra.
          </p>
          <form
            className="space-y-3"
            onSubmit={(event) => {
              event.preventDefault();
              useToken(input);
            }}
          >
            <input
              value={input}
              onChange={(event) => setInput(event.target.value)}
              className="w-full rounded-card border border-slate-300 px-4 py-3 text-base"
              placeholder="Cole aqui o código do pedido"
              aria-label="Código do pedido"
            />
            <button
              type="submit"
              className="w-full rounded-card bg-brand-600 px-4 py-3 text-base font-semibold text-white"
            >
              Ver ingressos
            </button>
          </form>
        </section>
      )}

      {token && loading && !order && (
        <p className="py-10 text-center text-sm text-slate-500">Carregando seu pedido…</p>
      )}

      {token && error && (
        <section className="space-y-4 rounded-card border border-slate-200 bg-white p-5">
          <h1 className="text-xl font-bold text-slate-900">Não foi possível abrir o pedido</h1>
          <p className="text-sm text-slate-600">{error}</p>
          <button
            type="button"
            onClick={() => {
              setToken('');
              setInput('');
            }}
            className="w-full rounded-card border border-brand-600 px-4 py-3 text-base font-semibold text-brand-700"
          >
            Usar outro código
          </button>
        </section>
      )}

      {order && <OrderContent order={order} token={token} />}
    </main>
  );
}

function OrderContent({ order, token }: { order: PublicOrder; token: string }) {
  const event = order.event;
  const shareUrl = typeof window === 'undefined'
    ? ''
    : `${window.location.origin}/ingresso/${encodeURIComponent(token)}`;

  return (
    <div className="space-y-5">
      <section className="space-y-2">
        <p className="text-sm font-semibold uppercase tracking-widest text-brand-600">
          {statusLabels[order.status] ?? order.status}
        </p>
        <h1 className="text-3xl font-bold leading-tight text-slate-900">{event.title}</h1>
        <p className="text-sm text-slate-600">
          {event.startsAt ? formatEventDate(event.startsAt) : ''}
          {event.venue ? ` · ${event.venue.name}` : ''}
          {event.venue?.city ? ` · ${event.venue.city}` : ''}
        </p>
        {order.holder && (
          <p className="text-sm text-slate-600">
            Portador: <strong className="text-slate-900">{order.holder.name}</strong>
          </p>
        )}
      </section>

      {order.kind === 'ORDER' && order.status === 'PENDING_PAYMENT' && (
        <PendingPix order={order} />
      )}

      {order.kind === 'ORDER' && order.status === 'PAID_LATE' && (
        <p className="rounded-card bg-amber-50 px-4 py-3 text-sm text-amber-800">
          O pagamento foi confirmado depois do prazo da reserva. Fale com o organizador para
          validar seu ingresso.
        </p>
      )}

      {(order.status === 'EXPIRED' || order.status === 'CANCELLED' || order.status === 'REFUNDED') && (
        <div className="space-y-2">
          <p className="rounded-card bg-slate-100 px-4 py-3 text-sm text-slate-700">
            Este pedido não está mais ativo. Se você acredita que houve um erro, procure o organizador.
          </p>
          {order.status === 'EXPIRED' && (
            <p className="rounded-card bg-amber-50 px-4 py-3 text-sm font-semibold text-amber-900">
              Se você já pagou este Pix, não pague de novo: fale com o organizador.
            </p>
          )}
        </div>
      )}

      {(order.kind === 'COURTESY' || order.status === 'PAID') && (
        <>
          <section className="space-y-3" aria-label="Ingressos">
            {order.tickets?.map((ticket) => (
              <TicketCard key={ticket.id} ticket={ticket} />
            ))}
          </section>

          <div className="space-y-3">
            {order.pdfUrl && (
              <a
                href={new URL(order.pdfUrl, API_BASE_URL).toString()}
                className="block w-full rounded-card bg-brand-600 px-4 py-3 text-center text-base font-semibold text-white"
              >
                Baixar PDF dos ingressos
              </a>
            )}
            {shareUrl && (
              <WhatsAppShareButton eventTitle={event.title} shareUrl={shareUrl} />
            )}
          </div>
        </>
      )}

      <p className="text-xs text-slate-500">
        Apresente o QR de cada ingresso na entrada. O link é pessoal; não compartilhe com estranhos.
      </p>
    </div>
  );
}

function PendingPix({ order }: { order: Extract<PublicOrder, { kind: 'ORDER' }> }) {
  const [copied, setCopied] = useState(false);
  const pix = order.pix?.copyPaste;

  async function copy() {
    if (!pix) {
      return;
    }
    try {
      await navigator.clipboard.writeText(pix);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  }

  return (
    <section className="space-y-3 rounded-card border border-brand-200 bg-white p-5">
      <h2 className="text-lg font-bold text-slate-900">Finalize o pagamento</h2>
      <p className="text-sm text-slate-600">
        {order.quantity} ingresso(s) · <strong className="text-slate-900">{formatBRL(order.totalCents)}</strong>
      </p>
      {pix ? (
        <>
          <QrCode value={pix} alt="QR Code Pix" />
          <button
            type="button"
            onClick={copy}
            className="w-full rounded-card border border-brand-600 px-4 py-3 text-base font-semibold text-brand-700"
          >
            {copied ? 'Código copiado' : 'Copiar Pix copia e cola'}
          </button>
          <p className="break-all text-xs text-slate-500">{pix}</p>
        </>
      ) : (
        <p className="text-sm text-slate-600">Gerando o Pix…</p>
      )}
      <p className="text-xs text-slate-500">A página atualiza sozinha após o pagamento.</p>
    </section>
  );
}

function TicketCard({ ticket }: { ticket: TicketItem }) {
  const cancelled = ticket.status === 'CANCELLED';
  return (
    <article className="space-y-2 rounded-card border border-slate-200 bg-white p-5">
      <div className="flex items-center justify-between">
        <h3 className="text-base font-bold text-slate-900">
          {ticket.category === 'COURTESY' ? 'Cortesia' : `Ingresso ${ticket.index}`}
        </h3>
        <span
          className={[
            'rounded-full px-2 py-1 text-xs font-semibold',
            ticket.status === 'VALID'
              ? 'bg-green-100 text-green-800'
              : cancelled
                ? 'bg-red-100 text-red-800'
                : 'bg-slate-100 text-slate-700',
          ].join(' ')}
        >
          {ticketStatusLabel(ticket.status)}
        </span>
      </div>
      {!cancelled && ticket.qrToken && (
        <QrCode value={ticket.qrToken} size={220} alt={`QR do ingresso ${ticket.index}`} />
      )}
      {!cancelled && (
        <p className="break-all text-center text-[11px] text-slate-500">{ticket.qrToken}</p>
      )}
    </article>
  );
}

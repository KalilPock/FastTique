import { useEffect, useRef, useState } from 'react';
import { formatBRL } from '../../lib/money';
import type { CreateOrderResponse } from '../../lib/public';
import QrCode from './QrCode';
import { useOrderPolling } from './useOrderPolling';

interface Props {
  initial: CreateOrderResponse;
  onPaid: (accessToken: string) => void;
  onExpired: () => void;
}

function countdown(seconds: number): string {
  const safe = Math.max(0, seconds);
  const minutes = Math.floor(safe / 60);
  const rest = safe % 60;
  return `${minutes.toString().padStart(2, '0')}:${rest.toString().padStart(2, '0')}`;
}

export default function PixPayment({ initial, onPaid, onExpired }: Props) {
  const { order, error } = useOrderPolling(initial.accessToken);
  const [now, setNow] = useState(() => Date.now());
  const [copied, setCopied] = useState(false);
  const paidRef = useRef(false);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => {
    if (order?.kind === 'ORDER' && order.status === 'PAID' && !paidRef.current) {
      paidRef.current = true;
      onPaid(initial.accessToken);
    }
  }, [order, initial.accessToken, onPaid]);

  const expiresAt = new Date(initial.expiresAt).getTime();
  const remaining = Number.isNaN(expiresAt) ? 0 : Math.floor((expiresAt - now) / 1000);
  const status = order?.status ?? initial.status;
  const terminal = status === 'EXPIRED' || status === 'CANCELLED' || status === 'REFUNDED';
  const pix = initial.pix?.copyPaste ?? (order?.kind === 'ORDER' ? order.pix?.copyPaste : undefined);

  async function copyPix() {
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

  if (terminal) {
    return (
      <section className="space-y-4 rounded-card border border-slate-200 bg-white p-5">
        <h2 className="text-xl font-bold text-slate-900">Este Pix expirou</h2>
        <p className="text-sm text-slate-600">
          A reserva foi liberada e os ingressos voltaram para o estoque. Você pode tentar de novo.
        </p>
        {status === 'EXPIRED' && (
          <p className="rounded-card bg-amber-50 px-4 py-3 text-sm font-semibold text-amber-900">
            Se você já pagou este Pix, não pague de novo: fale com o organizador.
          </p>
        )}
        <button
          type="button"
          onClick={onExpired}
          className="w-full rounded-card bg-brand-600 px-4 py-3 text-base font-semibold text-white"
        >
          Escolher ingressos novamente
        </button>
      </section>
    );
  }

  return (
    <section className="space-y-4 rounded-card border border-brand-200 bg-white p-5">
      <div className="space-y-1">
        <p className="text-sm font-semibold uppercase tracking-widest text-brand-600">Pagamento Pix</p>
        <h2 className="text-xl font-bold text-slate-900">
          {status === 'PENDING_PAYMENT' ? 'Pague para garantir seus ingressos' : 'Confirmando pagamento…'}
        </h2>
        <p className="text-sm text-slate-600">
          {initial.lot.name} · {initial.quantity} ingresso(s) ·{' '}
          <strong className="text-slate-900">{formatBRL(initial.totalCents)}</strong>
        </p>
      </div>

      {status === 'PENDING_PAYMENT' && (
        <p className="rounded-card bg-amber-50 px-4 py-2 text-sm text-amber-800" aria-live="polite">
          {remaining > 0
            ? `O Pix expira em ${countdown(remaining)}.`
            : 'O prazo terminou; aguardando a confirmação do banco.'}
        </p>
      )}

      {pix && (
        <div className="space-y-3">
          <QrCode value={pix} alt="QR Code Pix" />
          <button
            type="button"
            onClick={copyPix}
            className="w-full rounded-card border border-brand-600 px-4 py-3 text-base font-semibold text-brand-700"
          >
            {copied ? 'Código copiado' : 'Copiar Pix copia e cola'}
          </button>
          <p className="break-all text-xs text-slate-500">{pix}</p>
        </div>
      )}

      <p className="text-xs text-slate-500">
        Abra o app do seu banco, escolha Pix e use o QR Code ou o código copiado. Esta página
        atualiza sozinha.
      </p>

      {error && (
        <p role="alert" className="rounded-card bg-red-50 px-4 py-3 text-sm text-red-700">
          {error}
        </p>
      )}
    </section>
  );
}

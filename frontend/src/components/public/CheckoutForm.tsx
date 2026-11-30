import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { ApiError, newIdempotencyKey } from '../../lib/api';
import { formatBRL } from '../../lib/money';
import { formatCpf, isValidCpf, normalizeCpf } from '../../lib/cpf';
import {
  activeLot,
  createOrder,
  maxSelectableTickets,
  type CreateOrderResponse,
  type PublicEvent,
} from '../../lib/public';

interface Props {
  event: PublicEvent;
  onCreated: (order: CreateOrderResponse) => void;
}

const errorMessages: Record<string, string> = {
  INVALID_CPF: 'CPF inválido. Confira os 11 dígitos.',
  SALES_NOT_OPEN: 'As vendas ainda não abriram.',
  SOLD_OUT: 'Os ingressos esgotaram.',
  INSUFFICIENT_STOCK: 'A quantidade pedida passou do estoque do lote atual.',
  TOO_MANY_PENDING_ORDERS: 'Você já tem pedidos pendentes. Pague ou aguarde a expiração.',
  IDEMPOTENCY_CONFLICT: 'Este pedido já foi enviado com outros dados. Recarregue a página.',
  GATEWAY_UNAVAILABLE: 'O Pix está indisponível agora. Tente novamente em instantes.',
  RATE_LIMITED: 'Muitas tentativas. Aguarde um minuto.',
  VALIDATION_ERROR: 'Confira os dados informados.',
};

export default function CheckoutForm({ event, onCreated }: Props) {
  const max = useMemo(() => maxSelectableTickets(event), [event]);
  const lot = useMemo(() => activeLot(event), [event]);
  const [quantity, setQuantity] = useState(1);
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [cpf, setCpf] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const idempotencyKey = useRef(newIdempotencyKey());

  useEffect(() => {
    setQuantity((current) => Math.min(Math.max(1, current), Math.max(1, max)));
  }, [max]);

  if (!lot || max === 0) {
    return (
      <div className="rounded-card border border-slate-200 bg-slate-50 px-4 py-4 text-sm text-slate-600">
        Este evento está esgotado ou as vendas estão fechadas.
      </div>
    );
  }

  const subtotal = lot.priceCents * quantity;

  async function submit(event_: FormEvent<HTMLFormElement>) {
    event_.preventDefault();
    setError(null);

    const cleanName = name.trim();
    const cleanEmail = email.trim();
    const cleanCpf = normalizeCpf(cpf);

    if (cleanName.length < 3) {
      setError('Informe seu nome completo.');
      return;
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleanEmail)) {
      setError('Informe um e-mail válido.');
      return;
    }
    if (!isValidCpf(cleanCpf)) {
      setError('CPF inválido. Confira os 11 dígitos.');
      return;
    }

    setSubmitting(true);
    try {
      const order = await createOrder(
        event.slug,
        { name: cleanName, email: cleanEmail, cpf: cleanCpf },
        quantity,
        idempotencyKey.current,
      );
      onCreated(order);
    } catch (cause) {
      if (cause instanceof ApiError) {
        setError(errorMessages[cause.code] ?? cause.message);
        if (cause.code === 'GATEWAY_UNAVAILABLE' || cause.code === 'INVALID_CPF') {
          idempotencyKey.current = newIdempotencyKey();
        }
      } else {
        setError('Não foi possível gerar o Pix. Verifique sua conexão.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <form className="space-y-4" onSubmit={submit} noValidate>
      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <span className="text-sm font-medium text-slate-700">Quantidade</span>
          <span className="text-xs text-slate-500">máx. {max}</span>
        </div>
        <div className="flex items-center gap-3">
          <button
            type="button"
            aria-label="Diminuir quantidade"
            onClick={() => setQuantity((value) => Math.max(1, value - 1))}
            disabled={quantity <= 1}
            className="h-11 w-11 rounded-card border border-slate-300 text-xl font-semibold text-slate-700 disabled:opacity-40"
          >
            −
          </button>
          <output className="min-w-8 text-center text-xl font-semibold text-slate-900" aria-live="polite">
            {quantity}
          </output>
          <button
            type="button"
            aria-label="Aumentar quantidade"
            onClick={() => setQuantity((value) => Math.min(max, value + 1))}
            disabled={quantity >= max}
            className="h-11 w-11 rounded-card border border-slate-300 text-xl font-semibold text-slate-700 disabled:opacity-40"
          >
            +
          </button>
          <span className="ml-auto text-sm text-slate-600">
            {formatBRL(lot.priceCents)} cada
          </span>
        </div>
      </div>

      <label className="block space-y-1">
        <span className="text-sm font-medium text-slate-700">Nome completo</span>
        <input
          value={name}
          onChange={(change) => setName(change.target.value)}
          autoComplete="name"
          maxLength={120}
          required
          className="w-full rounded-card border border-slate-300 px-4 py-3 text-base"
          placeholder="Como está no documento"
        />
      </label>

      <label className="block space-y-1">
        <span className="text-sm font-medium text-slate-700">E-mail</span>
        <input
          value={email}
          onChange={(change) => setEmail(change.target.value)}
          type="email"
          inputMode="email"
          autoComplete="email"
          required
          className="w-full rounded-card border border-slate-300 px-4 py-3 text-base"
          placeholder="voce@exemplo.com"
        />
        <span className="text-xs text-slate-500">O link dos ingressos será enviado para este e-mail.</span>
      </label>

      <label className="block space-y-1">
        <span className="text-sm font-medium text-slate-700">CPF</span>
        <input
          value={cpf}
          onChange={(change) => setCpf(formatCpf(change.target.value))}
          inputMode="numeric"
          autoComplete="off"
          required
          className="w-full rounded-card border border-slate-300 px-4 py-3 text-base"
          placeholder="000.000.000-00"
        />
      </label>

      <div className="flex items-center justify-between border-t border-slate-200 pt-4 text-sm text-slate-600">
        <span>Subtotal</span>
        <strong className="text-base text-slate-900">{formatBRL(subtotal)}</strong>
      </div>

      {error && (
        <p role="alert" className="rounded-card bg-red-50 px-4 py-3 text-sm text-red-700">
          {error}
        </p>
      )}

      <button
        type="submit"
        disabled={submitting}
        className="w-full rounded-card bg-brand-600 px-4 py-3 text-base font-semibold text-white disabled:opacity-60"
      >
        {submitting ? 'Gerando Pix…' : 'Continuar para o Pix'}
      </button>
    </form>
  );
}

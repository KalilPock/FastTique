import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../../lib/api';
import { formatCpf, isValidCpf, normalizeCpf } from '../../lib/cpf';
import {
  issueTickets,
  listTickets,
  type HolderInput,
  type IssuanceMode,
  type IssuedTicket,
  type OrganizerTicket,
  type TicketCategory,
} from '../../lib/organizer';

interface Props {
  eventId: string;
}

interface HolderDraft {
  name: string;
  cpf: string;
  email: string;
}

const MAX_HOLDERS = 50;

const categories: Array<{ value: TicketCategory; label: string }> = [
  { value: 'COURTESY', label: 'Cortesia' },
  { value: 'ARTIST', label: 'Artista' },
  { value: 'STAFF', label: 'Staff' },
  { value: 'VIP', label: 'VIP' },
  { value: 'MANUAL', label: 'Emissão manual' },
];

const courtesyCategories = new Set<string>(categories.map((category) => category.value));
const categoryLabels = Object.fromEntries(
  categories.map((category) => [category.value, category.label]),
) as Record<string, string>;

const issuanceLabels: Record<string, string> = {
  QR: 'QR + Magic Link',
  LIST_ONLY: 'Somente lista',
};

const ticketStatusLabels: Record<string, string> = {
  VALID: 'Válido',
  CHECKED_IN: 'Já utilizado',
  CANCELLED: 'Cancelado',
};

const errorMessages: Record<string, string> = {
  VALIDATION_ERROR: 'Confira os dados informados.',
  INVALID_CPF: 'CPF inválido. Confira os 11 dígitos.',
  INVALID_STATE: 'Não foi possível emitir este ingresso.',
  RATE_LIMITED: 'Muitas tentativas. Aguarde um minuto.',
};

const blankHolder = (): HolderDraft => ({ name: '', cpf: '', email: '' });

export default function CourtesyManager({ eventId }: Props) {
  const [category, setCategory] = useState<TicketCategory>('COURTESY');
  const [issuanceMode, setIssuanceMode] = useState<IssuanceMode>('QR');
  const [note, setNote] = useState('');
  const [sendEmail, setSendEmail] = useState(true);
  const [holders, setHolders] = useState<HolderDraft[]>([blankHolder()]);
  const [result, setResult] = useState<IssuedTicket[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [tickets, setTickets] = useState<OrganizerTicket[] | null>(null);
  const [ticketsError, setTicketsError] = useState<string | null>(null);
  const [ticketsLoading, setTicketsLoading] = useState(false);
  const [reloadTicketsKey, setReloadTicketsKey] = useState(0);
  const [copiedTicketId, setCopiedTicketId] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setTicketsLoading(true);
    setTicketsError(null);
    listTickets(eventId, { limit: 100 })
      .then((response) => {
        if (active) {
          setTickets(response.items.filter((ticket) => courtesyCategories.has(ticket.category)));
        }
      })
      .catch((cause) => {
        if (active) {
          setTicketsError(
            cause instanceof ApiError
              ? cause.message
              : 'Não foi possível carregar as cortesias emitidas.',
          );
        }
      })
      .finally(() => {
        if (active) {
          setTicketsLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [eventId, reloadTicketsKey]);

  async function copyMagicLink(ticket: OrganizerTicket) {
    if (!ticket.magicLink) {
      return;
    }
    const url = new URL(ticket.magicLink, window.location.origin).toString();
    try {
      await navigator.clipboard.writeText(url);
      setCopiedTicketId(ticket.ticketId);
      setTimeout(() => setCopiedTicketId(null), 2000);
    } catch {
      setCopiedTicketId(null);
    }
  }

  function updateHolder(index: number, patch: Partial<HolderDraft>) {
    setHolders((current) =>
      current.map((holder, position) => (position === index ? { ...holder, ...patch } : holder)),
    );
  }

  function addHolder() {
    setHolders((current) => (current.length >= MAX_HOLDERS ? current : [...current, blankHolder()]));
  }

  function removeHolder(index: number) {
    setHolders((current) =>
      current.length === 1 ? [blankHolder()] : current.filter((_, position) => position !== index),
    );
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setResult(null);

    const cleaned = holders
      .map((holder) => ({
        name: holder.name.trim(),
        cpf: normalizeCpf(holder.cpf),
        email: holder.email.trim(),
      }))
      .filter((holder) => holder.name || holder.cpf || holder.email);

    if (cleaned.length === 0) {
      setError('Informe ao menos um titular.');
      return;
    }
    if (cleaned.length > MAX_HOLDERS) {
      setError(`Máximo de ${MAX_HOLDERS} titulares por chamada.`);
      return;
    }
    for (const [index, holder] of cleaned.entries()) {
      if (holder.name.length < 3 || holder.name.length > 120) {
        setError(`O nome do titular ${index + 1} deve ter entre 3 e 120 caracteres.`);
        return;
      }
      if (holder.cpf && !isValidCpf(holder.cpf)) {
        setError(`CPF do titular ${index + 1} é inválido.`);
        return;
      }
      if (holder.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(holder.email)) {
        setError(`E-mail do titular ${index + 1} é inválido.`);
        return;
      }
    }
    if (category === 'MANUAL' && note.trim().length === 0) {
      setError('Emissão manual exige uma observação.');
      return;
    }

    const payloadHolders: HolderInput[] = cleaned.map((holder) => ({
      name: holder.name,
      cpf: holder.cpf || null,
      email: holder.email || null,
    }));

    setSubmitting(true);
    try {
      const response = await issueTickets(eventId, {
        category,
        issuanceMode,
        holders: payloadHolders,
        note: note.trim() || null,
        sendEmail,
      });
      setResult(response.items);
      setHolders([blankHolder()]);
      setNote('');
      setReloadTicketsKey((key) => key + 1);
    } catch (cause) {
      if (cause instanceof ApiError) {
        setError(errorMessages[cause.code] ?? cause.message);
      } else {
        setError(
          'Não foi possível confirmar a emissão. Confira a lista de cortesias antes de tentar novamente.',
        );
        setReloadTicketsKey((key) => key + 1);
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="space-y-4">
      <form className="space-y-4 rounded-card border border-slate-200 bg-white p-5" onSubmit={submit}>
        <div>
          <h2 className="text-lg font-bold text-slate-900">Cortesias e Lista VIP</h2>
          <p className="text-sm text-slate-600">
            Até {MAX_HOLDERS} titulares por chamada. QR gera Magic Link; LIST_ONLY aparece apenas
            na busca da portaria.
          </p>
        </div>

        <div className="grid gap-3 sm:grid-cols-2">
          <label className="block space-y-1">
            <span className="text-sm font-medium text-slate-700">Categoria</span>
            <select
              value={category}
              onChange={(change) => setCategory(change.target.value as TicketCategory)}
              className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
            >
              {categories.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>

          <label className="block space-y-1">
            <span className="text-sm font-medium text-slate-700">Modo de emissão</span>
            <select
              value={issuanceMode}
              onChange={(change) => setIssuanceMode(change.target.value as IssuanceMode)}
              className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
            >
              <option value="QR">QR + Magic Link</option>
              <option value="LIST_ONLY">Somente lista</option>
            </select>
          </label>
        </div>

        <label className="block space-y-1">
          <span className="text-sm font-medium text-slate-700">Observação</span>
          <input
            value={note}
            onChange={(change) => setNote(change.target.value)}
            maxLength={200}
            className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
            placeholder="Banda, lote de convidados, autorização…"
          />
          {category === 'MANUAL' && (
            <span className="text-xs text-amber-700">Obrigatória para emissão manual.</span>
          )}
        </label>

        <div className="space-y-3">
          {holders.map((holder, index) => (
            <fieldset key={index} className="space-y-2 rounded-card border border-slate-100 bg-slate-50 p-3">
              <legend className="px-1 text-xs font-semibold uppercase tracking-wide text-slate-500">
                Titular {index + 1}
              </legend>
              <label className="block space-y-1">
                <span className="text-sm font-medium text-slate-700">Nome do titular {index + 1}</span>
                <input
                  value={holder.name}
                  onChange={(change) => updateHolder(index, { name: change.target.value })}
                  maxLength={120}
                  className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
                  placeholder="Nome completo"
                />
              </label>
              <div className="grid gap-2 sm:grid-cols-2">
                <label className="block space-y-1">
                  <span className="text-sm font-medium text-slate-700">CPF do titular {index + 1}</span>
                  <input
                    value={holder.cpf}
                    onChange={(change) => updateHolder(index, { cpf: formatCpf(change.target.value) })}
                    inputMode="numeric"
                    className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
                    placeholder="Opcional"
                  />
                </label>
                <label className="block space-y-1">
                  <span className="text-sm font-medium text-slate-700">E-mail do titular {index + 1}</span>
                  <input
                    value={holder.email}
                    onChange={(change) => updateHolder(index, { email: change.target.value })}
                    type="email"
                    className="w-full rounded-card border border-slate-300 px-3 py-3 text-base"
                    placeholder="Opcional"
                  />
                </label>
              </div>
              <button
                type="button"
                onClick={() => removeHolder(index)}
                className="text-sm font-semibold text-red-700 underline"
              >
                Remover titular {index + 1}
              </button>
            </fieldset>
          ))}
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <button
            type="button"
            onClick={addHolder}
            disabled={holders.length >= MAX_HOLDERS}
            className="rounded-card border border-brand-600 px-4 py-3 text-sm font-semibold text-brand-700 disabled:opacity-50"
          >
            Adicionar titular
          </button>
          <label className="flex items-center gap-2 text-sm text-slate-700">
            <input
              type="checkbox"
              checked={sendEmail}
              onChange={(change) => setSendEmail(change.target.checked)}
              className="h-5 w-5"
            />
            Enviar e-mail
          </label>
          <span className="text-xs text-slate-500">
            {holders.length}/{MAX_HOLDERS} titulares
          </span>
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
          {submitting ? 'Emitindo…' : 'Emitir ingressos'}
        </button>
      </form>

      {result && (
        <section className="space-y-3 rounded-card border border-green-200 bg-green-50 p-5" aria-live="polite">
          <h2 className="text-lg font-bold text-green-900">Cortesias emitidas</h2>
          <ul className="space-y-2">
            {result.map((ticket) => (
              <li key={ticket.ticketId} className="rounded-card bg-white px-3 py-2 text-sm">
                <p className="font-semibold text-slate-900">{ticket.holderName}</p>
                <p className="text-xs text-slate-600">
                  {ticket.category} · {ticket.issuanceMode} · {ticket.status}
                  {ticket.emailSent ? ' · e-mail agendado' : ''}
                </p>
                {ticket.magicLink && (
                  <a className="text-xs font-semibold text-brand-700 underline" href={ticket.magicLink}>
                    Abrir Magic Link
                  </a>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}

      <section className="space-y-3 rounded-card border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold text-slate-900">Cortesias já emitidas</h2>
            <p className="text-sm text-slate-600">
              Recupere o Magic Link de cada cortesia sem precisar procurar na aba Pedidos.
            </p>
          </div>
          <button
            type="button"
            onClick={() => setReloadTicketsKey((key) => key + 1)}
            disabled={ticketsLoading}
            className="rounded-card border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-700 disabled:opacity-50"
          >
            {ticketsLoading ? 'Atualizando…' : 'Atualizar'}
          </button>
        </div>

        {ticketsError && (
          <p role="alert" className="rounded-card bg-red-50 px-4 py-3 text-sm text-red-700">
            {ticketsError}
          </p>
        )}

        {!tickets && ticketsLoading && (
          <p className="text-sm text-slate-600">Carregando cortesias…</p>
        )}

        {tickets && tickets.length === 0 && (
          <p className="rounded-card border border-slate-100 bg-slate-50 px-4 py-4 text-sm text-slate-600">
            Nenhuma cortesia emitida para este evento ainda.
          </p>
        )}

        <ul className="space-y-2">
          {tickets?.map((ticket) => (
            <li key={ticket.ticketId} className="rounded-card border border-slate-100 bg-slate-50 p-3">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-slate-900">{ticket.holderName}</p>
                  <p className="text-xs text-slate-600">
                    {categoryLabels[ticket.category] ?? ticket.category} ·{' '}
                    {issuanceLabels[ticket.issuanceMode] ?? ticket.issuanceMode}
                    {ticket.cpfMasked ? ` · ${ticket.cpfMasked}` : ''}
                  </p>
                </div>
                <span className="rounded-full bg-white px-2 py-1 text-xs font-semibold text-slate-700">
                  {ticketStatusLabels[ticket.status] ?? ticket.status}
                </span>
              </div>

              {ticket.magicLink ? (
                <div className="mt-2 space-y-2">
                  <p className="break-all text-xs text-slate-500">{ticket.magicLink}</p>
                  <div className="flex flex-wrap gap-2">
                    <a
                      href={ticket.magicLink}
                      className="rounded-card border border-brand-600 px-3 py-2 text-xs font-semibold text-brand-700"
                    >
                      Abrir Magic Link
                    </a>
                    <button
                      type="button"
                      onClick={() => copyMagicLink(ticket)}
                      className="rounded-card bg-brand-600 px-3 py-2 text-xs font-semibold text-white"
                    >
                      {copiedTicketId === ticket.ticketId ? 'Link copiado' : 'Copiar link'}
                    </button>
                  </div>
                </div>
              ) : (
                <p className="mt-2 text-xs text-slate-500">
                  Emitida como somente lista: encontre o titular pela busca da portaria.
                </p>
              )}
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}

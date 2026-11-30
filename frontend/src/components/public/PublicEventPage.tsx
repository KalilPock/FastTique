import { useEffect, useState } from 'react';
import { ApiError } from '../../lib/api';
import {
  formatEventDate,
  getPublicEvent,
  type CreateOrderResponse,
  type PublicEvent,
} from '../../lib/public';
import CheckoutForm from './CheckoutForm';
import LotList from './LotList';
import PixPayment from './PixPayment';

interface Props {
  slug: string;
}

export default function PublicEventPage({ slug }: Props) {
  const [event, setEvent] = useState<PublicEvent | null>(null);
  const [order, setOrder] = useState<CreateOrderResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    setLoading(true);
    getPublicEvent(slug)
      .then((data) => {
        if (active) {
          setEvent(data);
          setError(null);
        }
      })
      .catch((cause) => {
        if (!active) {
          return;
        }
        setError(
          cause instanceof ApiError && cause.status === 404
            ? 'Evento não encontrado ou ainda não publicado.'
            : 'Não foi possível carregar o evento. Verifique sua conexão.',
        );
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [slug]);

  function goToTickets(accessToken: string) {
    window.location.assign(`/ingresso/?token=${encodeURIComponent(accessToken)}`);
  }

  return (
    <main className="mx-auto min-h-dvh max-w-xl pb-16">
      <header className="flex items-center justify-between px-5 py-4">
        <a href="/" className="text-sm font-semibold uppercase tracking-widest text-brand-600">
          FastTique
        </a>
        <span className="text-xs text-slate-500">Compra segura via Pix</span>
      </header>

      {loading && (
        <p className="px-5 py-10 text-center text-sm text-slate-500">Carregando evento…</p>
      )}

      {error && !loading && (
        <section className="mx-5 rounded-card border border-slate-200 bg-white p-5">
          <h1 className="text-xl font-bold text-slate-900">Evento indisponível</h1>
          <p className="mt-2 text-sm text-slate-600">{error}</p>
        </section>
      )}

      {event && !order && (
        <>
          <div className="relative aspect-[16/9] w-full overflow-hidden bg-gradient-to-br from-brand-700 to-brand-900">
            {event.bannerUrl && (
              <img
                src={event.bannerUrl}
                alt=""
                className="h-full w-full object-cover"
                loading="eager"
              />
            )}
          </div>

          <div className="space-y-6 px-5 pt-5">
            <div className="space-y-2">
              <h1 className="text-3xl font-bold leading-tight text-slate-900">{event.title}</h1>
              <p className="text-sm font-medium text-brand-700">
                {formatEventDate(event.startsAt, event.timezone)}
              </p>
              <p className="text-sm text-slate-600">
                {event.venue.name}
                {event.venue.address ? ` · ${event.venue.address}` : ''}
                {event.venue.city ? ` · ${event.venue.city}` : ''}
              </p>
            </div>

            {event.description && (
              <p className="whitespace-pre-line text-sm leading-relaxed text-slate-700">
                {event.description}
              </p>
            )}

            {event.lineup && event.lineup.length > 0 && (
              <section className="space-y-2">
                <h2 className="text-sm font-semibold uppercase tracking-wide text-slate-500">
                  Atrações
                </h2>
                <ul className="flex flex-wrap gap-2">
                  {event.lineup.map((artist, index) => (
                    <li
                      key={`${artist.name ?? 'atracao'}-${index}`}
                      className="rounded-full bg-slate-100 px-3 py-1 text-sm text-slate-700"
                    >
                      {artist.name ?? String(index + 1)}
                    </li>
                  ))}
                </ul>
              </section>
            )}

            <section className="space-y-2">
              <h2 className="text-sm font-semibold uppercase tracking-wide text-slate-500">Lotes</h2>
              <LotList lots={event.lots} />
            </section>

            <section className="space-y-3 rounded-card border border-slate-200 bg-white p-5">
              <h2 className="text-lg font-bold text-slate-900">Seus dados</h2>
              <CheckoutForm event={event} onCreated={setOrder} />
            </section>
          </div>
        </>
      )}

      {event && order && (
        <div className="space-y-4 px-5 pt-4">
          <div className="space-y-1">
            <h1 className="text-2xl font-bold text-slate-900">{event.title}</h1>
            <p className="text-sm text-slate-600">
              {formatEventDate(event.startsAt, event.timezone)} · {event.venue.name}
            </p>
          </div>
          <PixPayment
            initial={order}
            onPaid={goToTickets}
            onExpired={() => setOrder(null)}
          />
        </div>
      )}
    </main>
  );
}

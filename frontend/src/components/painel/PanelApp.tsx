import { useEffect, useState } from 'react';
import { clearSession, getCurrentUser, type AuthUser } from '../../lib/auth';
import AlertsPanel from './AlertsPanel';
import CourtesyManager from './CourtesyManager';
import Dashboard from './Dashboard';
import OrdersContingency from './OrdersContingency';

type Tab = 'dashboard' | 'courtesy' | 'orders' | 'alerts';

const tabs: Array<{ id: Tab; label: string }> = [
  { id: 'dashboard', label: 'Painel' },
  { id: 'courtesy', label: 'Cortesias' },
  { id: 'orders', label: 'Pedidos' },
  { id: 'alerts', label: 'Alertas' },
];

export default function PanelApp() {
  const [user, setUser] = useState<AuthUser | null | undefined>(undefined);
  const [eventId, setEventId] = useState('');
  const [tab, setTab] = useState<Tab>('dashboard');

  useEffect(() => {
    const current = getCurrentUser();
    if (!current) {
      window.location.replace('/entrar');
      setUser(null);
      return;
    }
    if (current.role !== 'ORGANIZER' && current.role !== 'PLATFORM_ADMIN') {
      window.location.replace('/portaria/');
      setUser(null);
      return;
    }
    setUser(current);
    const requested = new URLSearchParams(window.location.search).get('event');
    const preferred = current.events.find((event) => event.id === requested) ?? current.events[0];
    setEventId(preferred?.id ?? '');
  }, []);

  function selectEvent(nextId: string) {
    setEventId(nextId);
    const url = new URL(window.location.href);
    url.searchParams.set('event', nextId);
    window.history.replaceState({}, '', url.toString());
  }

  function logout() {
    clearSession();
    window.location.assign('/entrar');
  }

  if (user === undefined) {
    return <p className="px-5 py-10 text-center text-sm text-slate-500">Carregando painel…</p>;
  }

  if (user === null) {
    return <p className="px-5 py-10 text-center text-sm text-slate-500">Redirecionando…</p>;
  }

  const selected = user.events.find((event) => event.id === eventId);

  return (
    <main className="mx-auto min-h-dvh max-w-3xl px-4 pb-16 pt-4">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-4">
        <div>
          <a href="/" className="text-sm font-semibold uppercase tracking-widest text-brand-600">
            FastTique
          </a>
          <h1 className="text-2xl font-bold text-slate-900">{selected?.title ?? 'Painel do organizador'}</h1>
          <p className="text-xs text-slate-500">{user.displayName}</p>
        </div>
        <div className="flex items-center gap-2">
          {user.events.length > 1 && (
            <label className="space-y-1">
              <span className="sr-only">Evento</span>
              <select
                value={eventId}
                onChange={(change) => selectEvent(change.target.value)}
                className="rounded-card border border-slate-300 px-3 py-2 text-sm"
              >
                {user.events.map((event) => (
                  <option key={event.id} value={event.id}>
                    {event.title}
                  </option>
                ))}
              </select>
            </label>
          )}
          <button
            type="button"
            onClick={logout}
            className="rounded-card border border-slate-300 px-3 py-2 text-sm font-semibold text-slate-700"
          >
            Sair
          </button>
        </div>
      </header>

      <nav className="mt-4 flex gap-2 overflow-x-auto" role="tablist" aria-label="Seções do painel">
        {tabs.map((item) => (
          <button
            key={item.id}
            type="button"
            role="tab"
            aria-selected={tab === item.id}
            onClick={() => setTab(item.id)}
            className={[
              'rounded-card px-4 py-2 text-sm font-semibold whitespace-nowrap',
              tab === item.id
                ? 'bg-brand-600 text-white'
                : 'border border-slate-300 text-slate-700',
            ].join(' ')}
          >
            {item.label}
          </button>
        ))}
      </nav>

      <div className="mt-4" role="tabpanel">
        {!eventId && (
          <p className="rounded-card border border-slate-200 bg-white px-4 py-4 text-sm text-slate-600">
            Nenhum evento vinculado a esta conta. Fale com o administrador da plataforma.
          </p>
        )}
        {eventId && tab === 'dashboard' && <Dashboard eventId={eventId} />}
        {eventId && tab === 'courtesy' && <CourtesyManager eventId={eventId} />}
        {eventId && tab === 'orders' && <OrdersContingency eventId={eventId} />}
        {eventId && tab === 'alerts' && <AlertsPanel eventId={eventId} />}
      </div>
    </main>
  );
}

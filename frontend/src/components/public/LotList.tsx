import type { PublicLot } from '../../lib/public';
import { formatBRL } from '../../lib/money';

interface Props {
  lots: PublicLot[];
}

const labels: Record<PublicLot['status'], string> = {
  ACTIVE: 'À venda',
  SOLD_OUT: 'Esgotado',
  UPCOMING: 'Em breve',
};

export default function LotList({ lots }: Props) {
  if (lots.length === 0) {
    return (
      <p className="rounded-card border border-slate-200 bg-slate-50 px-4 py-3 text-sm text-slate-600">
        Nenhum lote cadastrado ainda.
      </p>
    );
  }

  return (
    <ul className="space-y-2" aria-label="Lotes de ingressos">
      {lots.map((lot) => {
        const active = lot.status === 'ACTIVE';
        const soldOut = lot.status === 'SOLD_OUT';
        return (
          <li
            key={lot.id}
            aria-current={active ? 'true' : undefined}
            className={[
              'flex items-center justify-between gap-3 rounded-card border px-4 py-3',
              active
                ? 'border-brand-600 bg-brand-50'
                : 'border-slate-200 bg-white',
              soldOut ? 'opacity-60' : '',
            ].join(' ')}
          >
            <div className="min-w-0">
              <p className={['font-semibold', soldOut ? 'line-through text-slate-500' : 'text-slate-900'].join(' ')}>
                {lot.name}
              </p>
              <p className="text-xs uppercase tracking-wide text-slate-500">
                {labels[lot.status]}
                {active && lot.available !== undefined ? ` · ${lot.available} restantes` : ''}
              </p>
            </div>
            <span className="shrink-0 text-base font-semibold text-slate-900">
              {formatBRL(lot.priceCents)}
            </span>
          </li>
        );
      })}
    </ul>
  );
}

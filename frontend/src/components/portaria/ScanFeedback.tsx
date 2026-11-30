import { useEffect } from 'react';
import { playSound } from '../../lib/offline/audio';
import type { ScanResponse } from "../../lib/portaria";

interface Props {
  outcome: ScanResponse | null;
  message?: string | null;
}

function formatMoment(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleTimeString('pt-BR');
}

export default function ScanFeedback({ outcome, message }: Props) {
  useEffect(() => {
    if (!outcome) {
      return;
    }
    if (outcome.result === 'ADMITTED') {
      playSound('liberado');
    } else {
      playSound('negado');
    }
  }, [outcome]);

  if (!outcome && !message) {
    return null;
  }

  const tone =
    outcome?.result === 'ADMITTED'
      ? 'bg-green-50 text-green-800 border-green-200'
      : 'bg-red-50 text-red-800 border-red-200';

  return (
    <section className={`rounded-card border px-4 py-4 ${tone}`} role="status" aria-live="polite">
      <p className="text-lg font-bold">
        {outcome?.result === 'ADMITTED' ? 'Liberado' : outcome?.result === 'ALREADY_USED' ? 'Já utilizado' : outcome?.result ?? 'Resultado'}
      </p>
      {outcome?.ticket && (
        <p className="text-sm">
          {outcome.ticket.holderName} · {outcome.ticket.category}
        </p>
      )}
      {outcome?.firstCheckIn && (
        <p className="text-xs">
          Primeira entrada: {formatMoment(outcome.firstCheckIn.at)} · {outcome.firstCheckIn.operatorName ?? 'operador'} ·{' '}
          {outcome.firstCheckIn.deviceId}
        </p>
      )}
      {outcome?.totals && (
        <p className="text-xs">Total de entradas: {outcome.totals.totalEntries}</p>
      )}
      {message && <p className="text-sm">{message}</p>}
    </section>
  );
}

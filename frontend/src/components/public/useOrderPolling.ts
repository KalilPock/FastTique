import { useEffect, useState } from 'react';
import { ApiError } from '../../lib/api';
import { getPublicOrder, type PublicOrder } from '../../lib/public';

interface PollingState {
  order: PublicOrder | null;
  error: string | null;
  loading: boolean;
}

/**
 * 2 s polling (contracts §3.3) that stops as soon as the order leaves
 * PENDING_PAYMENT. Errors keep a slower retry so a flaky mobile connection does
 * not lose the ticket screen.
 */
export function useOrderPolling(accessToken: string | null, enabled = true): PollingState {
  const [order, setOrder] = useState<PublicOrder | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!accessToken || !enabled) {
      return;
    }

    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;

    const poll = async () => {
      try {
        const data = await getPublicOrder(accessToken);
        if (!active) {
          return;
        }
        setOrder(data);
        setError(null);
        setLoading(false);
        if (data.status === 'PENDING_PAYMENT') {
          timer = setTimeout(poll, 2000);
        }
      } catch (cause) {
        if (!active) {
          return;
        }
        setLoading(false);
        if (cause instanceof ApiError && cause.status === 404) {
          setError('Pedido não encontrado. Confira o link recebido por e-mail.');
          return;
        }
        setError('Não foi possível consultar o pedido. Nova tentativa em instantes.');
        timer = setTimeout(poll, 5000);
      }
    };

    setLoading(true);
    void poll();

    return () => {
      active = false;
      if (timer) {
        clearTimeout(timer);
      }
    };
  }, [accessToken, enabled]);

  return { order, error, loading };
}

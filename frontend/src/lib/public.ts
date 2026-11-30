import { api } from './api';

export type LotStatus = 'ACTIVE' | 'SOLD_OUT' | 'UPCOMING';
export type OrderStatus =
  | 'PENDING_PAYMENT'
  | 'PAID'
  | 'EXPIRED'
  | 'CANCELLED'
  | 'PAID_LATE'
  | 'REFUNDED';

export interface Venue {
  name: string;
  address?: string;
  city?: string;
}

export interface PublicLot {
  id: string;
  name: string;
  sequenceOrder: number;
  priceCents: number;
  status: LotStatus;
  endsAt?: string;
  available?: number;
}

export interface PublicEvent {
  id: string;
  slug: string;
  title: string;
  description?: string;
  bannerUrl?: string;
  venue: Venue;
  startsAt: string;
  doorsOpenAt?: string;
  timezone?: string;
  lineup?: Array<{ name?: string; [key: string]: unknown }>;
  salesOpensAt?: string;
  maxTicketsPerOrder?: number;
  lots: PublicLot[];
  serverTime: string;
}

export interface Buyer {
  name: string;
  email: string;
  cpf: string;
}

export interface PixView {
  copyPaste: string;
  expiresAt: string;
}

export interface LotRef {
  id: string;
  name: string;
}

export interface CreateOrderResponse {
  orderId: string;
  accessToken: string;
  status: OrderStatus;
  lot: LotRef;
  quantity: number;
  unitPriceCents: number;
  subtotalCents: number;
  serviceFeeCents: number;
  totalCents: number;
  expiresAt: string;
  pix?: PixView;
  statusUrl: string;
  pollIntervalMs: number;
}

export interface EventSummary {
  slug: string;
  title: string;
  startsAt?: string;
  venue?: { name: string; city?: string };
}

export interface HolderView {
  name: string;
  emailMasked?: string;
}

export interface TicketItem {
  id: string;
  index: number;
  qrToken: string;
  status: string;
  category: string;
}

export interface OrderStatusResponse {
  kind: 'ORDER';
  orderId: string;
  status: OrderStatus;
  expiresAt: string;
  paidAt?: string;
  totalCents: number;
  pix?: PixView;
  event: EventSummary;
  holder?: HolderView;
  quantity?: number;
  tickets?: TicketItem[];
  pdfUrl?: string;
  pollIntervalMs: number;
}

export interface CourtesyStatusResponse {
  kind: 'COURTESY';
  status: string;
  event: EventSummary;
  holder: HolderView;
  tickets: TicketItem[];
  pdfUrl?: string;
  pollIntervalMs: number;
}

export type PublicOrder = OrderStatusResponse | CourtesyStatusResponse;

export function getPublicEvent(slug: string): Promise<PublicEvent> {
  return api.get<PublicEvent>(`/public/events/${encodeURIComponent(slug)}`);
}

export function createOrder(
  slug: string,
  buyer: Buyer,
  quantity: number,
  idempotencyKey: string,
): Promise<CreateOrderResponse> {
  return api.post<CreateOrderResponse>(
    `/public/events/${encodeURIComponent(slug)}/orders`,
    { quantity, buyer },
    { idempotencyKey },
  );
}

export function getPublicOrder(accessToken: string): Promise<PublicOrder> {
  return api.get<PublicOrder>(`/public/orders/${encodeURIComponent(accessToken)}`, {
    timeoutMs: 8_000,
  });
}

export function activeLot(event: PublicEvent): PublicLot | undefined {
  return event.lots.find((lot) => lot.status === 'ACTIVE');
}

export function maxSelectableTickets(event: PublicEvent): number {
  const lot = activeLot(event);
  const eventCap = event.maxTicketsPerOrder ?? 6;
  if (!lot || lot.available === undefined) {
    return 0;
  }
  return Math.max(0, Math.min(eventCap, lot.available, 6));
}

export function formatEventDate(iso: string, timezone?: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  try {
    return new Intl.DateTimeFormat('pt-BR', {
      weekday: 'short',
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
      timeZone: timezone,
    }).format(date);
  } catch {
    return date.toLocaleString('pt-BR');
  }
}

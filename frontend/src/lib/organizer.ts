import { API_BASE_URL, ApiError, api, type ApiProblem } from './api';
import { authHeader } from './auth';

/**
 * Organizer panel API (contracts/api-contracts.md §6).
 *
 * The dashboard uses a raw fetch because it needs the `ETag` response header and
 * the `304 Not Modified` branch; every other call goes through `api`.
 */

export interface DashboardRevenue {
  grossCents: number;
  platformFeeCents: number;
  gatewayFeeCents: number;
  organizerNetCents: number;
  paidOrders: number;
  pendingOrders: number;
}

export interface DashboardLot {
  lotId: string;
  name: string;
  status: string;
  priceCents: number;
  capacity: number;
  available: number;
  sold: number;
  pendingHold: number;
}

export interface Dashboard {
  eventId: string;
  generatedAt: string;
  revenue: DashboardRevenue;
  lots: DashboardLot[];
  courtesies: { issued: number };
  checkins: { total: number; paid: number; courtesy: number };
  door: { sales: number };
  totalEntries: number;
  alerts: { openConflicts: number; latePayments: number; emailFailures: number };
}

export type DashboardFetch =
  | { notModified: true; etag: string | null }
  | { notModified: false; dashboard: Dashboard; etag: string | null };

export async function fetchDashboard(
  eventId: string,
  etag?: string | null,
): Promise<DashboardFetch> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 8_000);
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...authHeader(),
  };
  if (etag) {
    headers['If-None-Match'] = etag;
  }

  try {
    const response = await fetch(
      `${API_BASE_URL}/organizer/events/${encodeURIComponent(eventId)}/dashboard`,
      { headers, signal: controller.signal, cache: 'no-store' },
    );
    const nextEtag = response.headers.get('ETag');

    if (response.status === 304) {
      return { notModified: true, etag: nextEtag ?? etag ?? null };
    }

    if (!response.ok) {
      let problem: ApiProblem | null = null;
      try {
        problem = (await response.json()) as ApiProblem;
      } catch {
        problem = null;
      }
      throw new ApiError(response.status, problem);
    }

    return {
      notModified: false,
      dashboard: (await response.json()) as Dashboard,
      etag: nextEtag,
    };
  } finally {
    clearTimeout(timeout);
  }
}

export interface OrderItem {
  orderId: string;
  createdAt: string;
  status: string;
  buyerName: string;
  buyerEmailMasked: string | null;
  buyerCpfMasked: string | null;
  quantity: number;
  totalCents: number;
  lotName: string | null;
  emailStatus: string;
  accessToken: string;
}

export interface OrderList {
  items: OrderItem[];
  nextCursor: string | null;
}

export interface OrderFilters {
  status?: string;
  q?: string;
  emailStatus?: string;
  limit?: number;
  cursor?: string;
}

export function listOrders(eventId: string, filters: OrderFilters = {}): Promise<OrderList> {
  return api.get<OrderList>(withQuery(orderPath(eventId), filters));
}

export function resendOrderEmail(
  eventId: string,
  orderId: string,
  toEmail?: string,
): Promise<{ emailStatus: string }> {
  return api.post<{ emailStatus: string }>(
    `${orderPath(eventId)}/${encodeURIComponent(orderId)}/resend-email`,
    toEmail ? { toEmail } : {},
  );
}

export function resolveLatePayment(
  eventId: string,
  orderId: string,
  action: 'ISSUE' | 'MARK_REFUNDED',
  note?: string,
): Promise<{ orderId: string; status: string; ticketsIssued: number }> {
  return api.post(
    `${orderPath(eventId)}/${encodeURIComponent(orderId)}/resolve-late-payment`,
    { action, note },
  );
}

export type TicketCategory = 'COURTESY' | 'ARTIST' | 'STAFF' | 'VIP' | 'MANUAL';
export type IssuanceMode = 'QR' | 'LIST_ONLY';

export interface HolderInput {
  name: string;
  cpf?: string | null;
  email?: string | null;
}

export interface IssueTicketsRequest {
  category: TicketCategory;
  issuanceMode: IssuanceMode;
  holders: HolderInput[];
  note?: string | null;
  sendEmail?: boolean;
}

export interface IssuedTicket {
  ticketId: string;
  holderName: string;
  category: string;
  issuanceMode: string;
  status: string;
  magicLink: string | null;
  emailSent: boolean;
}

export interface OrganizerTicket {
  ticketId: string;
  index: number | null;
  holderName: string;
  cpfMasked: string | null;
  category: string;
  issuanceMode: string;
  status: string;
  checkedInAt: string | null;
  checkedInByName: string | null;
  magicLink: string | null;
}

export interface TicketList {
  items: OrganizerTicket[];
  nextCursor: string | null;
}

export interface TicketFilters {
  category?: string;
  status?: string;
  q?: string;
  limit?: number;
  cursor?: string;
}

export function listTickets(eventId: string, filters: TicketFilters = {}): Promise<TicketList> {
  return api.get<TicketList>(withQuery(ticketPath(eventId), filters));
}

export function issueTickets(
  eventId: string,
  request: IssueTicketsRequest,
): Promise<{ items: IssuedTicket[] }> {
  return api.post<{ items: IssuedTicket[] }>(ticketPath(eventId), request, { timeoutMs: 30_000 });
}

export function cancelTicket(
  eventId: string,
  ticketId: string,
  reason: string,
): Promise<{ ticketId: string; status: string }> {
  return api.post(
    `${ticketPath(eventId)}/${encodeURIComponent(ticketId)}/cancel`,
    { reason },
  );
}

export function resendTicket(
  eventId: string,
  ticketId: string,
  toEmail?: string,
): Promise<{ emailStatus: string }> {
  return api.post<{ emailStatus: string }>(
    `${ticketPath(eventId)}/${encodeURIComponent(ticketId)}/resend`,
    toEmail ? { toEmail } : {},
  );
}

export interface FirstCheckIn {
  at: string;
  operatorName: string | null;
  deviceId: string | null;
}

export interface AlertItem {
  id: number;
  result: string;
  ticketId: string | null;
  holderName: string | null;
  deviceId: string | null;
  operatorName: string | null;
  scannedAt: string;
  firstCheckIn: FirstCheckIn | null;
  acknowledgedAt: string | null;
}

export function listAlerts(
  eventId: string,
  status: 'open' | 'all' = 'open',
): Promise<{ items: AlertItem[] }> {
  return api.get<{ items: AlertItem[] }>(
    withQuery(`${basePath(eventId)}/checkin-alerts`, { status }),
  );
}

export function acknowledgeAlert(
  eventId: string,
  alertId: number,
): Promise<{ id: number; acknowledgedAt: string | null }> {
  return api.post(
    `${basePath(eventId)}/checkin-alerts/${encodeURIComponent(String(alertId))}/acknowledge`,
  );
}

function basePath(eventId: string): string {
  return `/organizer/events/${encodeURIComponent(eventId)}`;
}

function orderPath(eventId: string): string {
  return `${basePath(eventId)}/orders`;
}

function ticketPath(eventId: string): string {
  return `${basePath(eventId)}/tickets`;
}

function withQuery(path: string, params: object): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') {
      continue;
    }
    search.set(key, String(value));
  }
  const query = search.toString();
  return query ? `${path}?${query}` : path;
}

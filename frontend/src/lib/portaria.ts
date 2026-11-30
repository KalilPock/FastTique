import { API_BASE_URL, ApiError, api, type ApiProblem } from './api';
import { authHeader } from './auth';

/**
 * Door PWA API (contracts/api-contracts.md §7).
 *
 * Business outcomes (already used, cancelled, conflicts) come back as HTTP 200
 * with a `result`/`outcome` field, so a denied entry is never confused with a
 * network failure. `POST /scans` keeps the 2.5 s SLA timeout from `api`.
 */

export type CheckInResult = 'ADMITTED' | 'ALREADY_USED' | 'NOT_FOUND' | 'CANCELLED';

export type SyncOutcomeName =
  | 'APPLIED'
  | 'REPLAYED'
  | 'CONFLICT_DUPLICATE'
  | 'CONFLICT_UNKNOWN_TOKEN'
  | 'CONFLICT_CANCELLED'
  | 'REJECTED_BELOW_ZERO'
  | 'REJECTED_INVALID';

export interface Totals {
  checkedInTickets: number;
  doorSales: number;
  totalEntries: number;
}

export interface TotalsResponse extends Totals {
  checkedInByCategory: Record<string, number>;
}

export interface FirstCheckIn {
  at: string;
  operatorName: string | null;
  deviceId: string | null;
}

export interface TicketView {
  id: string;
  holderName: string;
  category: string;
  index: number | null;
}

export interface ScanResponse {
  result: CheckInResult;
  ticket: TicketView | null;
  firstCheckIn: FirstCheckIn | null;
  totals: Totals;
  replayed: boolean;
}

export interface SearchItem {
  ticketId: string;
  holderName: string;
  cpfMasked: string | null;
  category: string;
  issuanceMode?: string;
  status: string;
  checkedInAt: string | null;
  checkedInByName: string | null;
}

export interface SearchResponse {
  items: SearchItem[];
}

export interface DoorSaleResponse {
  applied: boolean;
  totals: Totals;
  replayed: boolean;
}

export interface SnapshotTicket {
  id: string;
  qrTokenHash: string;
  status: string;
  category: string;
  holderName: string;
  cpfMasked: string | null;
  checkedInAt: string | null;
  checkedInByName: string | null;
}

export interface DoorSnapshot {
  eventId: string;
  version: string;
  generatedAt: string;
  tickets: SnapshotTicket[];
  totals: Totals;
}

export type SnapshotFetch =
  | { notModified: true; etag: string | null }
  | { notModified: false; snapshot: DoorSnapshot; etag: string | null };

export interface SyncItem {
  type: 'CHECKIN' | 'CHECKIN_MANUAL' | 'DOOR_SALE';
  clientEventId: string;
  qrToken?: string;
  ticketId?: string;
  delta?: number;
  scannedAt: string;
  locallyValidated?: boolean;
}

export interface SyncItemResult {
  clientEventId: string;
  outcome: SyncOutcomeName;
  firstCheckIn: FirstCheckIn | null;
  alertId: number | null;
}

export interface SyncOutcome {
  results: SyncItemResult[];
  conflicts: number;
  totals: Totals;
}

export interface ScanRequest {
  qrToken: string;
  deviceId: string;
  clientEventId: string;
}

export interface ManualCheckInRequest {
  deviceId: string;
  clientEventId: string;
}

export interface DoorSaleRequest {
  delta: 1 | -1;
  deviceId: string;
  clientEventId: string;
}

export function checkinPath(eventId: string): string {
  return `/checkin/events/${encodeURIComponent(eventId)}`;
}

export function scan(eventId: string, request: ScanRequest): Promise<ScanResponse> {
  return api.post<ScanResponse>(`${checkinPath(eventId)}/scans`, request);
}

export function searchTickets(eventId: string, query: string): Promise<SearchResponse> {
  const search = new URLSearchParams({ q: query });
  return api.get<SearchResponse>(`${checkinPath(eventId)}/search?${search.toString()}`);
}

export function manualCheckIn(
  eventId: string,
  ticketId: string,
  request: ManualCheckInRequest,
): Promise<ScanResponse> {
  return api.post<ScanResponse>(
    `${checkinPath(eventId)}/tickets/${encodeURIComponent(ticketId)}/check-in`,
    request,
  );
}

export function doorSale(eventId: string, request: DoorSaleRequest): Promise<DoorSaleResponse> {
  return api.post<DoorSaleResponse>(`${checkinPath(eventId)}/door-sales`, request);
}

export function fetchTotals(eventId: string): Promise<TotalsResponse> {
  return api.get<TotalsResponse>(`${checkinPath(eventId)}/totals`);
}

export function syncBatch(
  eventId: string,
  body: { deviceId: string; snapshotVersion?: string | null; items: SyncItem[] },
): Promise<SyncOutcome> {
  return api.post<SyncOutcome>(`${checkinPath(eventId)}/sync`, body, { timeoutMs: 15_000 });
}

/**
 * Snapshot needs the `ETag` response header and the `304` branch, so it bypasses
 * `apiFetch`. Falls back to a longer timeout than the scan SLA.
 */
export async function fetchSnapshot(eventId: string, etag?: string | null): Promise<SnapshotFetch> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 5_000);
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...authHeader(),
  };
  if (etag) {
    headers['If-None-Match'] = etag;
  }

  try {
    const response = await fetch(`${API_BASE_URL}${checkinPath(eventId)}/snapshot`, {
      headers,
      signal: controller.signal,
      cache: 'no-store',
    });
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
      snapshot: (await response.json()) as DoorSnapshot,
      etag: nextEtag,
    };
  } finally {
    clearTimeout(timeout);
  }
}

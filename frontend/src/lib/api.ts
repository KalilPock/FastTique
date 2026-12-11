/**
 * Typed fetch helpers for the FastTique API.
 *
 * - base URL from PUBLIC_API_BASE_URL
 * - 2.5 s timeout (contracts §7: check-in SLA)
 * - optional Idempotency-Key
 * - RFC 7807 problem parsing
 */
import { authHeader } from './auth';

const DEV_BASE_URL = 'http://localhost:8081/api/v1';

const configuredBaseUrl = (
  (import.meta.env.PUBLIC_API_URL as string | undefined) ||
  (import.meta.env.PUBLIC_API_BASE_URL as string | undefined) ||
  ''
).trim();

if (!configuredBaseUrl && !import.meta.env.DEV) {
  throw new Error(
    'PUBLIC_API_URL is required for production builds (e.g. https://api.example.com/api/v1).',
  );
}

export const API_BASE_URL: string = (configuredBaseUrl || DEV_BASE_URL).replace(/\/+$/, '');

export interface ApiProblem {
  type: string;
  title: string;
  status: number;
  code: string;
  detail?: string;
  traceId?: string;
  [key: string]: unknown;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly problem: ApiProblem | null;

  constructor(status: number, problem: ApiProblem | null, message?: string) {
    super(message ?? problem?.detail ?? problem?.title ?? `HTTP ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = problem?.code ?? 'INTERNAL_ERROR';
    this.problem = problem;
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  idempotencyKey?: string;
  timeoutMs?: number;
  signal?: AbortSignal;
}

const DEFAULT_TIMEOUT_MS = 2_500;

/**
 * Attach the session JWT to authenticated endpoints. Public and login routes
 * intentionally omit it so a stale token cannot break anonymous requests.
 */
function authHeadersFor(path: string): Record<string, string> {
  if (path.startsWith('/public/') || path === '/auth/login') {
    return {};
  }
  return authHeader();
}

export async function apiFetch<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const {
    method = 'GET',
    body,
    headers = {},
    idempotencyKey,
    timeoutMs = DEFAULT_TIMEOUT_MS,
    signal,
  } = options;

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);
  const onAbort = () => controller.abort();
  signal?.addEventListener('abort', onAbort);

  const requestHeaders: Record<string, string> = {
    Accept: 'application/json',
    ...authHeadersFor(path),
    ...headers,
  };
  if (body !== undefined && !(body instanceof FormData)) {
    requestHeaders['Content-Type'] = 'application/json';
  }
  if (idempotencyKey) {
    requestHeaders['Idempotency-Key'] = idempotencyKey;
  }

  try {
    const response = await fetch(`${API_BASE_URL}${path}`, {
      method,
      headers: requestHeaders,
      body:
        body === undefined
          ? undefined
          : body instanceof FormData
            ? body
            : JSON.stringify(body),
      signal: controller.signal,
      cache: 'no-store',
    });

    if (response.status === 204) {
      return undefined as T;
    }

    const contentType = response.headers.get('Content-Type') ?? '';
    const isJson = contentType.includes('json');
    const payload: unknown = isJson ? await response.json() : await response.text();

    if (!response.ok) {
      const problem = isJson ? (payload as ApiProblem) : null;
      throw new ApiError(response.status, problem);
    }

    return payload as T;
  } finally {
    clearTimeout(timeout);
    signal?.removeEventListener('abort', onAbort);
  }
}

export const api = {
  get: <T>(path: string, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiFetch<T>(path, { ...options, method: 'GET' }),
  post: <T>(path: string, body?: unknown, options?: Omit<RequestOptions, 'method' | 'body'>) =>
    apiFetch<T>(path, { ...options, method: 'POST', body }),
};

export function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (char) => {
    const random = (Math.random() * 16) | 0;
    const value = char === 'x' ? random : (random & 0x3) | 0x8;
    return value.toString(16);
  });
}

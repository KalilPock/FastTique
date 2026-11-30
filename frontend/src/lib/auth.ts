import { api } from './api';

export type UserRole = 'PLATFORM_ADMIN' | 'ORGANIZER' | 'DOOR_OPERATOR';

export interface AuthEvent {
  id: string;
  slug: string;
  title: string;
}

export interface AuthUser {
  id: string;
  displayName: string;
  role: UserRole;
  organizationId: string | null;
  events: AuthEvent[];
}

export interface LoginResponse {
  accessToken: string;
  expiresAt: string;
  user: AuthUser;
}

const TOKEN_KEY = 'fasttique.jwt';
const USER_KEY = 'fasttique.user';

/**
 * JWT/session storage. Uses sessionStorage so the token disappears when the
 * tab closes and is never persisted across devices.
 */
export function saveSession(login: LoginResponse): void {
  if (typeof sessionStorage === 'undefined') {
    return;
  }
  sessionStorage.setItem(TOKEN_KEY, login.accessToken);
  sessionStorage.setItem(USER_KEY, JSON.stringify(login.user));
}

export function clearSession(): void {
  if (typeof sessionStorage === 'undefined') {
    return;
  }
  sessionStorage.removeItem(TOKEN_KEY);
  sessionStorage.removeItem(USER_KEY);
}

export function getToken(): string | null {
  if (typeof sessionStorage === 'undefined') {
    return null;
  }
  return sessionStorage.getItem(TOKEN_KEY);
}

export function getCurrentUser(): AuthUser | null {
  if (typeof sessionStorage === 'undefined') {
    return null;
  }
  const raw = sessionStorage.getItem(USER_KEY);
  if (!raw) {
    return null;
  }
  try {
    return JSON.parse(raw) as AuthUser;
  } catch {
    return null;
  }
}

export function isAuthenticated(): boolean {
  return getToken() !== null;
}

export function authHeader(): Record<string, string> {
  const token = getToken();
  return token ? { Authorization: `Bearer ${token}` } : {};
}

export async function login(email: string, password: string): Promise<LoginResponse> {
  const response = await api.post<LoginResponse>('/auth/login', { email, password });
  saveSession(response);
  return response;
}

export async function fetchMe(): Promise<AuthUser> {
  return api.get<AuthUser>('/auth/me', { headers: authHeader() });
}

export function landingPathFor(user: AuthUser): string {
  return user.role === 'DOOR_OPERATOR' ? '/portaria/' : '/painel/';
}

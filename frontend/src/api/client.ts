// Client HTTP minimal : jeton Bearer, erreurs RFC 9457 typées, détection de session expirée.

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly body: Record<string, unknown>;

  constructor(status: number, code: string, message: string, body: Record<string, unknown> = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.body = body;
  }

  /** Erreur réseau (serveur injoignable ou hors connexion). */
  get isNetwork(): boolean {
    return this.status === 0;
  }
}

const TOKEN_KEY = 'mediflux.session';

export interface StoredSession {
  token: string;
  expiresAt: string;
}

let session: StoredSession | null = readSession();
let onUnauthorized: (() => void) | null = null;

function readSession(): StoredSession | null {
  try {
    const raw = sessionStorage.getItem(TOKEN_KEY);
    return raw ? (JSON.parse(raw) as StoredSession) : null;
  } catch {
    return null;
  }
}

export function getSession(): StoredSession | null {
  return session;
}

export function setSession(s: StoredSession | null): void {
  session = s;
  try {
    if (s) sessionStorage.setItem(TOKEN_KEY, JSON.stringify(s));
    else sessionStorage.removeItem(TOKEN_KEY);
  } catch {
    // Stockage indisponible (navigation privée) : la session reste en mémoire.
  }
}

export function isSessionExpired(s: StoredSession | null = session, now = Date.now()): boolean {
  return !s || new Date(s.expiresAt).getTime() <= now;
}

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  onUnauthorized = handler;
}

export async function api<T>(path: string, options: { method?: string; body?: unknown; signal?: AbortSignal } = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (session) headers.Authorization = `Bearer ${session.token}`;

  let res: Response;
  try {
    res = await fetch(path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: options.signal,
    });
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e;
    throw new ApiError(0, 'NETWORK_ERROR', 'Network unavailable');
  }

  if (res.status === 204) return undefined as T;
  const text = await res.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }
  if (!res.ok) {
    const body = (data ?? {}) as Record<string, unknown>;
    const code = typeof body.code === 'string' ? body.code : res.status >= 500 ? 'INTERNAL_ERROR' : 'UNKNOWN';
    if (res.status === 401 && code === 'UNAUTHENTICATED' && session) {
      onUnauthorized?.();
    }
    throw new ApiError(res.status, code, typeof body.detail === 'string' ? body.detail : res.statusText, body);
  }
  return data as T;
}

/** Variante qui expose l'en-tête d'idempotence. */
export async function apiWithReplay<T>(path: string, body: unknown): Promise<{ data: T; replayed: boolean }> {
  const headers: Record<string, string> = { Accept: 'application/json', 'Content-Type': 'application/json' };
  if (session) headers.Authorization = `Bearer ${session.token}`;
  let res: Response;
  try {
    res = await fetch(path, { method: 'POST', headers, body: JSON.stringify(body) });
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Network unavailable');
  }
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    const b = (data ?? {}) as Record<string, unknown>;
    if (res.status === 401 && b.code === 'UNAUTHENTICATED' && session) onUnauthorized?.();
    throw new ApiError(res.status, typeof b.code === 'string' ? b.code : 'UNKNOWN',
      typeof b.detail === 'string' ? b.detail : res.statusText, b);
  }
  return { data: data as T, replayed: res.headers.get('Idempotent-Replayed') === 'true' };
}

export function newId(): string {
  return crypto.randomUUID();
}

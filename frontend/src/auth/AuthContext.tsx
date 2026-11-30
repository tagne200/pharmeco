import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, getSession, isSessionExpired, setSession, setUnauthorizedHandler } from '../api/client';
import type { CurrentUser, LoginResponse } from '../api/types';
import i18n from '../i18n';

interface AuthState {
  user: CurrentUser | null;
  loading: boolean;
  /** Vrai quand la déconnexion est due à l'expiration de la session. */
  expired: boolean;
  login: (username: string, password: string) => Promise<CurrentUser>;
  logout: () => void;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const [user, setUser] = useState<CurrentUser | null>(null);
  const [loading, setLoading] = useState(() => getSession() !== null);
  const [expired, setExpired] = useState(false);

  const endSession = useCallback((wasExpired: boolean) => {
    setSession(null);
    setUser(null);
    setExpired(wasExpired);
    queryClient.clear();
  }, [queryClient]);

  useEffect(() => {
    setUnauthorizedHandler(() => endSession(true));
    return () => setUnauthorizedHandler(null);
  }, [endSession]);

  // Restaure la session de l'onglet si le jeton est encore valide.
  useEffect(() => {
    const s = getSession();
    if (!s) return;
    if (isSessionExpired(s)) {
      endSession(true);
      setLoading(false);
      return;
    }
    api<CurrentUser>('/api/auth/me')
      .then(setUser)
      .catch(() => endSession(true))
      .finally(() => setLoading(false));
  }, [endSession]);

  // Déconnexion automatique à l'expiration du jeton.
  useEffect(() => {
    const s = getSession();
    if (!user || !s) return;
    const delay = new Date(s.expiresAt).getTime() - Date.now();
    const timer = window.setTimeout(() => endSession(true), Math.max(0, delay));
    return () => window.clearTimeout(timer);
  }, [user, endSession]);

  const login = useCallback(async (username: string, password: string) => {
    const res = await api<LoginResponse>('/api/auth/login', { method: 'POST', body: { username, password } });
    setSession({ token: res.token, expiresAt: res.expiresAt });
    setExpired(false);
    setUser(res.user);
    if (res.user.preferredLocale && !localStorage.getItem('mediflux.lang')) {
      void i18n.changeLanguage(res.user.preferredLocale);
    }
    return res.user;
  }, []);

  const logout = useCallback(() => endSession(false), [endSession]);

  const value = useMemo(() => ({ user, loading, expired, login, logout }), [user, loading, expired, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}

export function useUser(): CurrentUser {
  const { user } = useAuth();
  if (!user) throw new Error('No authenticated user');
  return user;
}

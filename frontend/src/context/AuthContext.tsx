import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { ROLES } from '../constants/catalogs';
import {
  api,
  getApiBaseUrl,
  setApiBaseUrl,
  setStoredToken,
  setUnauthorizedHandler,
} from '../services/apiClient';
import type { AuthSession, LoginRequest, LoginResponse, TotpEstadoResponse } from '../types/api';

const STORAGE_SESSION_KEY = 'puntored_auth_session';
const STORAGE_THEME_KEY = 'puntored_theme_mode';
const STORAGE_FALLBACK_KEY = 'puntored_respaldo_simulado';

export type ThemeMode = 'light' | 'dark';

export interface TotpStatus {
  loading: boolean;
  activo: boolean;
  configuradoPendiente: boolean;
}

interface AuthContextValue {
  session: AuthSession | null;
  isAdmin: boolean;
  theme: ThemeMode;
  apiBaseUrl: string;
  usarRespaldoSimulado: boolean;
  totpStatus: TotpStatus;
  refreshTotpStatus: () => Promise<TotpEstadoResponse | null>;
  toggleTheme: () => void;
  setUsarRespaldoSimulado: (enabled: boolean) => void;
  toggleUsarRespaldoSimulado: () => void;
  updateApiBaseUrl: (url: string) => void;
  login: (credentials: LoginRequest) => Promise<LoginResponse>;
  logout: () => Promise<void>;
  clearLocalSession: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

const INITIAL_TOTP_STATUS: TotpStatus = {
  loading: false,
  activo: false,
  configuradoPendiente: false,
};

function readStoredSession(): AuthSession | null {
  try {
    const raw = localStorage.getItem(STORAGE_SESSION_KEY);
    if (!raw) {
      return null;
    }
    const parsed = JSON.parse(raw) as AuthSession;
    if (!parsed?.jwt) {
      return null;
    }
    setStoredToken(parsed.jwt);
    return parsed;
  } catch {
    return null;
  }
}

function readInitialTheme(): ThemeMode {
  const stored = localStorage.getItem(STORAGE_THEME_KEY);
  return stored === 'dark' ? 'dark' : 'light';
}

function readInitialFallback(): boolean {
  const stored = localStorage.getItem(STORAGE_FALLBACK_KEY);
  if (stored === 'false') {
    return false;
  }
  return true;
}

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [session, setSession] = useState<AuthSession | null>(() => readStoredSession());
  const [theme, setTheme] = useState<ThemeMode>(() => readInitialTheme());
  const [apiBaseUrl, setApiBaseUrlState] = useState<string>(() => getApiBaseUrl());
  const [usarRespaldoSimulado, setUsarRespaldoSimuladoState] = useState<boolean>(() =>
    readInitialFallback(),
  );
  const [totpStatus, setTotpStatus] = useState<TotpStatus>(INITIAL_TOTP_STATUS);

  const clearLocalSession = useCallback(() => {
    setStoredToken(null);
    localStorage.removeItem(STORAGE_SESSION_KEY);
    setSession(null);
    setTotpStatus(INITIAL_TOTP_STATUS);
  }, []);

  const refreshTotpStatus = useCallback(async () => {
    if (!session?.jwt) {
      setTotpStatus(INITIAL_TOTP_STATUS);
      return null;
    }
    setTotpStatus((prev) => ({ ...prev, loading: true }));
    try {
      const res = await api.obtenerEstadoTotp();
      setTotpStatus({
        loading: false,
        activo: Boolean(res.activo),
        configuradoPendiente: Boolean(res.configuradoPendiente),
      });
      return res;
    } catch {
      setTotpStatus((prev) => ({ ...prev, loading: false }));
      return null;
    }
  }, [session?.jwt]);

  useEffect(() => {
    if (session?.jwt) {
      void refreshTotpStatus();
    }
  }, [session?.jwt, refreshTotpStatus]);

  useEffect(() => {
    document.documentElement.setAttribute('data-bs-theme', theme);
    localStorage.setItem(STORAGE_THEME_KEY, theme);
  }, [theme]);

  const toggleTheme = useCallback(() => {
    setTheme((prev) => (prev === 'light' ? 'dark' : 'light'));
  }, []);

  const setUsarRespaldoSimulado = useCallback((enabled: boolean) => {
    localStorage.setItem(STORAGE_FALLBACK_KEY, String(enabled));
    setUsarRespaldoSimuladoState(enabled);
  }, []);

  const toggleUsarRespaldoSimulado = useCallback(() => {
    setUsarRespaldoSimuladoState((prev) => {
      const next = !prev;
      localStorage.setItem(STORAGE_FALLBACK_KEY, String(next));
      return next;
    });
  }, []);

  const updateApiBaseUrl = useCallback((url: string) => {
    const clean = setApiBaseUrl(url);
    setApiBaseUrlState(clean);
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => clearLocalSession());
    return () => setUnauthorizedHandler(null);
  }, [clearLocalSession]);

  useEffect(() => {
    if (!session) {
      return;
    }
    const elapsedMs = Date.now() - session.loginAt;
    const ttlMs = (session.expiraEnSegundos || 900) * 1000;
    const remaining = ttlMs - elapsedMs;
    if (remaining <= 0) {
      clearLocalSession();
      return;
    }
    const timer = window.setTimeout(() => clearLocalSession(), remaining);
    return () => window.clearTimeout(timer);
  }, [session, clearLocalSession]);

  const login = useCallback(async (credentials: LoginRequest): Promise<LoginResponse> => {
    const cleanEmail = credentials.correo.trim();
    const cleanCode = credentials.codigoTotp?.trim();
    const resp = await api.login({
      correo: cleanEmail,
      password: credentials.password,
      ...(cleanCode ? { codigoTotp: cleanCode } : {}),
      canal: 'WEB',
    });

    if (resp.totpRequerido || !resp.jwt) {
      return resp;
    }

    const nextSession: AuthSession = {
      jwt: resp.jwt,
      clienteId: resp.clienteId,
      rol: resp.rol === ROLES.ADMIN ? 1 : 2,
      correo: cleanEmail,
      expiraEnSegundos: resp.expiraEnSegundos || 900,
      loginAt: Date.now(),
    };
    setStoredToken(nextSession.jwt);
    localStorage.setItem(STORAGE_SESSION_KEY, JSON.stringify(nextSession));
    setSession(nextSession);
    setTotpStatus({
      loading: false,
      activo: Boolean(resp.totpActivo),
      configuradoPendiente: false,
    });
    return resp;
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.logout();
    } catch {
      // Si el token ya expiro, de todas formas limpiamos la sesion local.
    } finally {
      clearLocalSession();
    }
  }, [clearLocalSession]);

  return (
    <AuthContext.Provider
      value={{
        session,
        isAdmin: session?.rol === ROLES.ADMIN,
        theme,
        apiBaseUrl,
        usarRespaldoSimulado,
        totpStatus,
        refreshTotpStatus,
        toggleTheme,
        setUsarRespaldoSimulado,
        toggleUsarRespaldoSimulado,
        updateApiBaseUrl,
        login,
        logout,
        clearLocalSession,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth debe usarse dentro de AuthProvider');
  }
  return ctx;
}

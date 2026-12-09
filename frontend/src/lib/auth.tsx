import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { api, clearTokens, getAccessToken, storeTokens } from './api';
import type { AuthResponse, LoginRequest, RegisterRequest, User } from './types';

interface AuthContextValue {
  user: User | null;
  initializing: boolean;
  login: (body: LoginRequest) => Promise<void>;
  register: (body: RegisterRequest) => Promise<void>;
  logout: () => Promise<void>;
  refreshUser: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [initializing, setInitializing] = useState(true);

  const adopt = useCallback((auth: AuthResponse) => {
    storeTokens(auth);
    setUser(auth.user);
  }, []);

  const logout = useCallback(async () => {
    await api.auth.logout();
    clearTokens();
    setUser(null);
  }, []);

  const refreshUser = useCallback(async () => {
    const me = await api.auth.me();
    setUser(me);
  }, []);

  useEffect(() => {
    let cancelled = false;
    const bootstrap = async () => {
      if (!getAccessToken()) {
        setInitializing(false);
        return;
      }
      try {
        const me = await api.auth.me();
        if (!cancelled) {
          setUser(me);
        }
      } catch {
        if (!cancelled) {
          clearTokens();
          setUser(null);
        }
      } finally {
        if (!cancelled) {
          setInitializing(false);
        }
      }
    };
    void bootstrap();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    const onForcedLogout = () => setUser(null);
    window.addEventListener('collab:logout', onForcedLogout);
    return () => window.removeEventListener('collab:logout', onForcedLogout);
  }, []);

  const login = useCallback(
    async (body: LoginRequest) => {
      adopt(await api.auth.login(body));
    },
    [adopt],
  );

  const register = useCallback(
    async (body: RegisterRequest) => {
      adopt(await api.auth.register(body));
    },
    [adopt],
  );

  const value = useMemo(
    () => ({ user, initializing, login, register, logout, refreshUser }),
    [user, initializing, login, register, logout, refreshUser],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return context;
}

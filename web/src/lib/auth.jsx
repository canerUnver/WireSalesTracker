import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { z } from 'zod';
import {
  api,
  clearSession,
  getRefreshToken,
  refreshSession,
  setAccessToken,
  setAuthHandlers,
  setRefreshToken,
} from './api.js';
import { t } from '../i18n/tr.js';

const userSchema = z
  .object({ id: z.string(), fullName: z.string(), role: z.enum(['REP', 'MANAGER']), mustChangePassword: z.boolean() })
  .passthrough();
const authSchema = z
  .object({ accessToken: z.string(), refreshToken: z.string(), user: userSchema })
  .passthrough();

const AuthContext = createContext(null);
export const useAuth = () => useContext(AuthContext);

function browserName() {
  const ua = navigator.userAgent || '';
  if (/Edg\//.test(ua)) return 'Edge';
  if (/Firefox\//.test(ua)) return 'Firefox';
  if (/Chrome\//.test(ua)) return 'Chrome';
  if (/Safari\//.test(ua)) return 'Safari';
  return 'Tarayıcı';
}

/**
 * Holds the session user. status: loading | anon | authed | error (startup refresh failed on the network).
 * `sessionMessage` is the banner text for the login screen after the session ended.
 */
export function AuthProvider({ children }) {
  const qc = useQueryClient();
  const [state, setState] = useState({ status: getRefreshToken() ? 'loading' : 'anon', user: null, sessionMessage: null });

  const startup = useCallback(async () => {
    if (!getRefreshToken()) {
      setState({ status: 'anon', user: null, sessionMessage: null });
      return;
    }
    setState((s) => ({ ...s, status: 'loading' }));
    try {
      const data = authSchema.parse(await refreshSession());
      setState({ status: 'authed', user: data.user, sessionMessage: null });
    } catch (e) {
      // A network error keeps the stored token (spec S1); anything else means logged out.
      if (e?.code === 'NETWORK' || e?.status >= 500) setState({ status: 'error', user: null, sessionMessage: null });
      else setState({ status: 'anon', user: null, sessionMessage: null });
    }
  }, []);

  useEffect(() => {
    setAuthHandlers({
      onLogout: () => {
        qc.clear();
        setState({ status: 'anon', user: null, sessionMessage: t.states.sessionEnded });
      },
      onPasswordChange: () => setState((s) => (s.user ? { ...s, user: { ...s.user, mustChangePassword: true } } : s)),
    });
    startup();
  }, [qc, startup]);

  const login = useCallback(async (email, password) => {
    const data = authSchema.parse(
      await api('/auth/login', {
        method: 'POST',
        auth: false,
        body: { email, password, deviceName: t.auth.deviceName(browserName()) },
      }),
    );
    setAccessToken(data.accessToken);
    setRefreshToken(data.refreshToken);
    setState({ status: 'authed', user: data.user, sessionMessage: null });
    return data.user;
  }, []);

  const logout = useCallback(async () => {
    const rt = getRefreshToken();
    try {
      if (rt) await api('/auth/logout', { method: 'POST', body: { refreshToken: rt }, auth: false });
    } catch {
      /* the token is deleted even if the call fails (spec S20) */
    }
    clearSession();
    qc.clear();
    setState({ status: 'anon', user: null, sessionMessage: null });
  }, [qc]);

  const reloadUser = useCallback(async () => {
    const me = await api('/me');
    setState((s) => ({ ...s, user: { ...s.user, ...me } }));
    return me;
  }, []);

  const value = useMemo(() => ({ ...state, login, logout, reloadUser, retryStartup: startup }), [state, login, logout, reloadUser, startup]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export const isManager = (user) => user?.role === 'MANAGER';

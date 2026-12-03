import { render } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { vi } from 'vitest';
import App from '../App.jsx';
import { AuthProvider } from '../lib/auth.jsx';
import { ToastProvider } from '../components/ui.jsx';
import { clearSession } from '../lib/api.js';

export const jsonResponse = (status, body, headers = {}) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });

/**
 * Mock fetch by "METHOD /path". A handler is a value, or a function (call) -> value or Response.
 * Values: [status, body, headers] or a plain body (status 200). Returns the list of recorded calls.
 */
export function mockApi(handlers) {
  const calls = [];
  globalThis.fetch = vi.fn(async (url, init = {}) => {
    const method = (init.method || 'GET').toUpperCase();
    const u = new URL(url, 'http://localhost');
    const call = {
      method,
      path: u.pathname,
      search: u.search,
      params: Object.fromEntries(u.searchParams),
      body: init.body ? JSON.parse(init.body) : undefined,
      headers: init.headers,
    };
    calls.push(call);
    let h = handlers[`${method} ${u.pathname}`];
    if (h === undefined) return jsonResponse(404, { code: 'NOT_FOUND' });
    if (typeof h === 'function') h = await h(call);
    if (h instanceof Response) return h;
    if (Array.isArray(h)) return jsonResponse(h[0], h[1], h[2]);
    return jsonResponse(200, h);
  });
  return calls;
}

export const REP = { id: 'u-rep', email: 'ayse@example.com', fullName: 'Ayşe Yılmaz', role: 'REP', mustChangePassword: false };
export const MANAGER = { id: 'u-mgr', email: 'mehmet@example.com', fullName: 'Mehmet Kaya', role: 'MANAGER', mustChangePassword: false };

/** Handlers for a logged-in session via the stored refresh token. */
export const sessionFor = (user) => ({
  'POST /api/auth/refresh': { accessToken: 'acc-1', accessTokenExpiresInSeconds: 900, refreshToken: 'ref-2', user },
  'GET /api/me/badges': { dueFollowUps: 2, pendingApprovals: user.role === 'MANAGER' ? 3 : null },
});

export function renderApp(route = '/today', { loggedIn = true } = {}) {
  clearSession();
  if (loggedIn) localStorage.setItem('app.refresh', 'ref-1');
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  return render(
    <MemoryRouter initialEntries={[route]}>
      <QueryClientProvider client={client}>
        <AuthProvider>
          <ToastProvider>
            <App />
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>
    </MemoryRouter>,
  );
}

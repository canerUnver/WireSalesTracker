// Plain fetch wrapper. Access token in memory, refresh token in localStorage (key `app.refresh`).
import { ApiError, SESSION_CODES } from './errors.js';

export const REFRESH_KEY = 'app.refresh';

let accessToken = null;
let refreshPromise = null;
const handlers = { onLogout: () => {}, onPasswordChange: () => {} };

/** AuthProvider registers what happens when the session is lost or a password change is forced. */
export function setAuthHandlers(h) {
  Object.assign(handlers, h);
}
export const getAccessToken = () => accessToken;
export function setAccessToken(tok) {
  accessToken = tok;
}
export const getRefreshToken = () => localStorage.getItem(REFRESH_KEY);
export function setRefreshToken(tok) {
  if (tok) localStorage.setItem(REFRESH_KEY, tok);
  else localStorage.removeItem(REFRESH_KEY);
}
export function clearSession() {
  accessToken = null;
  setRefreshToken(null);
}

function buildUrl(path, params) {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params || {})) {
    if (v === undefined || v === null || v === '') continue;
    if (Array.isArray(v)) v.forEach((x) => qs.append(k, x));
    else qs.append(k, String(v));
  }
  const s = qs.toString();
  return `/api${path}${s ? `?${s}` : ''}`;
}

async function parseError(res) {
  let body = null;
  try {
    body = await res.json();
  } catch {
    /* empty or non-JSON body */
  }
  return new ApiError(res.status, body?.code || (res.status === 401 ? 'UNAUTHENTICATED' : 'HTTP_ERROR'), body?.details, body?.message);
}

async function rawFetch(path, { method = 'GET', body, params, auth = true } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth && accessToken) headers.Authorization = `Bearer ${accessToken}`;
  try {
    return await fetch(buildUrl(path, params), {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, 'NETWORK');
  }
}

/**
 * Single-flight refresh: concurrent 401s share one call. Returns the new session or throws.
 * A network error keeps the stored token; an auth rejection removes it.
 */
export function refreshSession() {
  if (refreshPromise) return refreshPromise;
  const stored = getRefreshToken();
  if (!stored) return Promise.reject(new ApiError(401, 'UNAUTHENTICATED'));
  refreshPromise = (async () => {
    const res = await rawFetch('/auth/refresh', { method: 'POST', body: { refreshToken: stored }, auth: false });
    if (!res.ok) {
      const err = await parseError(res);
      if (res.status === 401 || res.status === 400) clearSession();
      throw err;
    }
    const data = await res.json();
    accessToken = data.accessToken;
    setRefreshToken(data.refreshToken);
    return data;
  })().finally(() => {
    refreshPromise = null;
  });
  return refreshPromise;
}

async function request(path, opts = {}) {
  let res = await rawFetch(path, opts);
  if (res.status === 401 && opts.auth !== false) {
    const err = await parseError(res);
    if (SESSION_CODES.includes(err.code)) {
      clearSession();
      handlers.onLogout(err.code);
      throw err;
    }
    // TOKEN_EXPIRED (or a missing token): one refresh, one retry, then logout.
    try {
      await refreshSession();
    } catch (refreshErr) {
      if (refreshErr.code === 'NETWORK') throw refreshErr;
      clearSession();
      handlers.onLogout(refreshErr.code || 'SESSION_EXPIRED');
      throw refreshErr;
    }
    res = await rawFetch(path, opts);
    if (res.status === 401) {
      const err2 = await parseError(res);
      clearSession();
      handlers.onLogout(err2.code);
      throw err2;
    }
  }
  if (!res.ok) {
    const err = await parseError(res);
    if (res.status === 403 && err.code === 'PASSWORD_CHANGE_REQUIRED') handlers.onPasswordChange();
    throw err;
  }
  return res;
}

/** JSON request. Resolves the parsed body, or null for 204. */
export async function api(path, opts) {
  const res = await request(path, opts);
  if (res.status === 204) return null;
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

/** Like api() but also returns the response headers (customers list total: X-Total-Count). */
export async function apiWithHeaders(path, opts) {
  const res = await request(path, opts);
  const text = await res.text();
  return { data: text ? JSON.parse(text) : null, total: Number(res.headers.get('X-Total-Count') ?? 0) };
}

/** Download a file (CSV) with the access token: fetch + blob. */
export async function downloadFile(path, params, fileName) {
  const res = await request(path, { params });
  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export const get = (path, params) => api(path, { params });
export const post = (path, body) => api(path, { method: 'POST', body: body ?? {} });
export const put = (path, body) => api(path, { method: 'PUT', body });
export const patch = (path, body) => api(path, { method: 'PATCH', body });
export const del = (path) => api(path, { method: 'DELETE' });

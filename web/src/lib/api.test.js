import { beforeEach, describe, expect, it, vi } from 'vitest';
import { api, clearSession, getAccessToken, setAccessToken, setAuthHandlers, setRefreshToken } from './api.js';
import { describeError, ApiError } from './errors.js';
import { jsonResponse, mockApi } from '../test/utils.jsx';

const onLogout = vi.fn();

beforeEach(() => {
  clearSession();
  onLogout.mockReset();
  setAuthHandlers({ onLogout, onPasswordChange: vi.fn() });
  setAccessToken('old');
  setRefreshToken('ref-1');
});

describe('api client', () => {
  it('sends the access token and parses JSON', async () => {
    const calls = mockApi({ 'GET /api/things': { ok: 1 } });
    expect(await api('/things')).toEqual({ ok: 1 });
    expect(calls[0].headers.Authorization).toBe('Bearer old');
  });

  it('refreshes once on a TOKEN_EXPIRED 401 and repeats the request', async () => {
    let n = 0;
    const calls = mockApi({
      'GET /api/things': () => (++n === 1 ? [401, { code: 'TOKEN_EXPIRED' }] : { ok: 2 }),
      'POST /api/auth/refresh': { accessToken: 'new', refreshToken: 'ref-2', user: {} },
    });
    expect(await api('/things')).toEqual({ ok: 2 });
    expect(calls.filter((c) => c.path === '/api/auth/refresh')).toHaveLength(1);
    expect(calls[2].headers.Authorization).toBe('Bearer new');
    expect(localStorage.getItem('app.refresh')).toBe('ref-2');
    expect(onLogout).not.toHaveBeenCalled();
  });

  it('shares one refresh between parallel requests (single flight)', async () => {
    let refreshed = false;
    const calls = mockApi({
      'GET /api/a': () => (refreshed ? { a: 1 } : [401, { code: 'TOKEN_EXPIRED' }]),
      'GET /api/b': () => (refreshed ? { b: 1 } : [401, { code: 'TOKEN_EXPIRED' }]),
      'POST /api/auth/refresh': () => {
        refreshed = true;
        return { accessToken: 'new', refreshToken: 'ref-2', user: {} };
      },
    });
    const [a, b] = await Promise.all([api('/a'), api('/b')]);
    expect(a).toEqual({ a: 1 });
    expect(b).toEqual({ b: 1 });
    expect(calls.filter((c) => c.path === '/api/auth/refresh')).toHaveLength(1);
  });

  it('logs out when the retry is still 401 (only one refresh)', async () => {
    const calls = mockApi({
      'GET /api/things': [401, { code: 'TOKEN_EXPIRED' }],
      'POST /api/auth/refresh': { accessToken: 'new', refreshToken: 'ref-2', user: {} },
    });
    await expect(api('/things')).rejects.toMatchObject({ status: 401 });
    expect(calls.filter((c) => c.path === '/api/auth/refresh')).toHaveLength(1);
    expect(onLogout).toHaveBeenCalledTimes(1);
    expect(localStorage.getItem('app.refresh')).toBeNull();
    expect(getAccessToken()).toBeNull();
  });

  it('logs out when the refresh itself is rejected', async () => {
    mockApi({
      'GET /api/things': [401, { code: 'TOKEN_EXPIRED' }],
      'POST /api/auth/refresh': [401, { code: 'SESSION_REVOKED' }],
    });
    await expect(api('/things')).rejects.toMatchObject({ code: 'SESSION_REVOKED' });
    expect(onLogout).toHaveBeenCalledWith('SESSION_REVOKED');
  });

  it('ends the session at once for SESSION_EXPIRED without a refresh attempt', async () => {
    const calls = mockApi({ 'GET /api/things': [401, { code: 'SESSION_EXPIRED' }] });
    await expect(api('/things')).rejects.toMatchObject({ code: 'SESSION_EXPIRED' });
    expect(calls).toHaveLength(1);
    expect(onLogout).toHaveBeenCalledWith('SESSION_EXPIRED');
  });

  it('keeps the refresh token when the refresh fails on the network', async () => {
    globalThis.fetch = vi.fn(async (url) => {
      if (String(url).includes('/auth/refresh')) throw new TypeError('offline');
      return jsonResponse(401, { code: 'TOKEN_EXPIRED' });
    });
    await expect(api('/things')).rejects.toMatchObject({ code: 'NETWORK' });
    expect(localStorage.getItem('app.refresh')).toBe('ref-1');
    expect(onLogout).not.toHaveBeenCalled();
  });

  it('turns a failed fetch into a NETWORK error', async () => {
    globalThis.fetch = vi.fn(async () => {
      throw new TypeError('offline');
    });
    await expect(api('/things')).rejects.toMatchObject({ code: 'NETWORK' });
  });
});

describe('error messages', () => {
  const d = (code, details, status = 409) => describeError(new ApiError(status, code, details, 'English text'));

  it('maps known codes to Turkish and never shows the backend message', () => {
    expect(d('INVALID_CREDENTIALS', {}, 401).message).toBe('E-posta veya şifre yanlış.');
    expect(d('QUOTE_NOT_EDITABLE').message).toContain('Revize et');
  });
  it('marks every validation field', () => {
    const r = d('VALIDATION_ERROR', { fields: { 'lines[0].unitPrice': 'Birim fiyat boş olamaz.', note: 5 } }, 400);
    expect(r.message).toBe('Bazı alanlar eksik veya hatalı.');
    expect(r.fields['lines[0].unitPrice']).toBe('Birim fiyat boş olamaz.');
    expect(r.fields.note).toBe('Bu alanı kontrol edin.');
  });
  it('handles the three DUPLICATE_CUSTOMER variants', () => {
    expect(d('DUPLICATE_CUSTOMER', { existingCustomerId: 'c1' }).action).toBe('existingCustomer');
    expect(d('DUPLICATE_CUSTOMER', { ownerName: 'Ali Veli' }).message).toContain('Ali Veli');
    expect(d('DUPLICATE_CUSTOMER', {}).message).toBe('Bu ülkede bu isimde bir müşteri zaten var.');
  });
  it('rounds the lock-out minutes up', () => {
    expect(d('TOO_MANY_ATTEMPTS', { retryAfterSeconds: 61 }, 429).message).toContain('2 dakika');
  });
  it('lists line numbers for PRICE_APPROVAL_REQUIRED', () => {
    const r = d('PRICE_APPROVAL_REQUIRED', { lineNos: [1, 3] });
    expect(r.message).toContain('1, 3. kalemin');
    expect(r.action).toBe('approval');
  });
  it('explains weak passwords by reason', () => {
    expect(d('WEAK_PASSWORD', { reason: 'TOO_COMMON' }, 400).message).toContain('çok yaygın');
  });
  it('uses the generic text and logs unknown codes', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {});
    expect(d('SOMETHING_NEW', {}, 500).message).toBe('Bir sorun oluştu. Tekrar deneyin.');
    expect(spy).toHaveBeenCalled();
    spy.mockRestore();
  });
  it('reports network failures', () => {
    const r = describeError(new ApiError(0, 'NETWORK'));
    expect(r.message).toBe('Bağlantı kurulamadı.');
    expect(r.network).toBe(true);
  });
});

import { describe, expect, it } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';
import { getRefreshToken } from '../lib/api.js';

const emptyToday = {
  'GET /api/quotes/my-follow-ups': { due: [], recentlyExpired: [], expiringSoon: [] },
  'GET /api/quotes/awaiting-confirmation': { alertDays: 3, items: [] },
  'GET /api/me/badges': { dueFollowUps: 0, pendingApprovals: null },
};

describe('Login', () => {
  it('keeps the button enabled and names the missing fields on submit', async () => {
    const calls = mockApi({});
    renderApp('/login', { loggedIn: false });
    const user = userEvent.setup();
    const btn = await screen.findByRole('button', { name: 'Giriş yap' });
    expect(btn).toBeEnabled();
    await user.click(btn);
    expect(await screen.findByText(/E-posta adresinizi yazın./)).toBeInTheDocument();
    expect(screen.getByText(/Şifrenizi yazın./)).toBeInTheDocument();
    expect(calls.some((c) => c.path === '/api/auth/login')).toBe(false);
  });

  it('shows the credentials error, keeps the email and clears the password', async () => {
    mockApi({ 'POST /api/auth/login': [401, { code: 'INVALID_CREDENTIALS', message: 'Bad credentials' }] });
    renderApp('/login', { loggedIn: false });
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('E-posta'), 'ayse@example.com');
    await user.type(screen.getByLabelText('Şifre'), 'yanlis-sifre');
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }));

    expect(await screen.findByText('E-posta veya şifre yanlış.')).toBeInTheDocument();
    expect(screen.queryByText('Bad credentials')).not.toBeInTheDocument();
    expect(screen.getByLabelText('E-posta')).toHaveValue('ayse@example.com');
    expect(screen.getByLabelText('Şifre')).toHaveValue('');
  });

  it('logs in, stores the refresh token and lands on Bugün', async () => {
    const calls = mockApi({
      ...emptyToday,
      'POST /api/auth/login': { accessToken: 'a', accessTokenExpiresInSeconds: 900, refreshToken: 'r-1', user: REP },
    });
    renderApp('/login', { loggedIn: false });
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('E-posta'), 'ayse@example.com');
    await user.type(screen.getByLabelText('Şifre'), 'galvaniz tel rulo 2026');
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }));

    expect(await screen.findByRole('heading', { name: 'Bugün' })).toBeInTheDocument();
    expect(getRefreshToken()).toBe('r-1');
    const login = calls.find((c) => c.path === '/api/auth/login');
    expect(login.body).toMatchObject({ email: 'ayse@example.com' });
    expect(login.body.deviceName).toMatch(/^Web – /);
  });

  it('forces the change-password screen when mustChangePassword is set', async () => {
    mockApi({
      ...emptyToday,
      'POST /api/auth/login': { accessToken: 'a', refreshToken: 'r-1', user: { ...REP, mustChangePassword: true } },
    });
    renderApp('/login', { loggedIn: false });
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('E-posta'), 'ayse@example.com');
    await user.type(screen.getByLabelText('Şifre'), 'gecici-sifre-1');
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }));
    expect(await screen.findByText('Yeni şifre belirleyin')).toBeInTheDocument();
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument();
  });

  it('skips the login screen when a stored refresh token works', async () => {
    mockApi({ ...emptyToday, ...sessionFor(MANAGER), 'GET /api/reports/weekly-digest': [500, { code: 'INTERNAL_ERROR' }] });
    renderApp('/login');
    expect(await screen.findByRole('heading', { name: 'Bugün' })).toBeInTheDocument();
  });

  it('keeps the token and offers a retry when the startup refresh has no network', async () => {
    globalThis.fetch = async () => {
      throw new TypeError('offline');
    };
    renderApp('/today');
    expect(await screen.findByText('Bağlantı kurulamadı.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tekrar dene' })).toBeInTheDocument();
    await waitFor(() => expect(getRefreshToken()).toBe('ref-1'));
  });
});

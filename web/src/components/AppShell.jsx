import { useQuery } from '@tanstack/react-query';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useEffect } from 'react';
import { useAuth } from '../lib/auth.jsx';
import { get } from '../lib/api.js';
import { t } from '../i18n/tr.js';
import { formatNumber } from '../lib/format.js';
import GlobalSearch from './GlobalSearch.jsx';

/** Navigation items per role (spec section 1): rep 4, manager 5. Exported for tests. */
export function navItemsFor(role) {
  const items = [
    { key: 'today', to: '/today', label: t.nav.today, badge: 'dueFollowUps', tone: 'r' },
    { key: 'quotes', to: '/quotes', label: t.nav.quotes },
    { key: 'customers', to: '/customers', label: t.nav.customers },
    { key: 'reports', to: '/reports', label: t.nav.reports },
  ];
  if (role === 'MANAGER') items.push({ key: 'approvals', to: '/approvals', label: t.nav.approvals, badge: 'pendingApprovals', tone: 'a' });
  return items;
}

const ICONS = {
  today: 'M8 2v4M16 2v4M3 10h18M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z',
  quotes: 'M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9zM14 3v6h6M8 13h8M8 17h6',
  customers: 'M17 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM21 21v-2a4 4 0 0 0-3-3.87',
  reports: 'M4 20V10M10 20V4M16 20v-8M22 20H2',
  approvals: 'M20 6 9 17l-5-5',
};
const Icon = ({ name }) => (
  <svg className="i" viewBox="0 0 24 24" aria-hidden="true">
    <path d={ICONS[name]} />
  </svg>
);

/** Badge counts: refresh on navigation and every 5 minutes while the tab is visible. */
function useBadges() {
  const location = useLocation();
  const q = useQuery({
    queryKey: ['badges'],
    queryFn: () => get('/me/badges'),
    refetchInterval: 5 * 60 * 1000,
    refetchIntervalInBackground: false,
    staleTime: 0,
  });
  const { refetch } = q;
  useEffect(() => {
    refetch();
  }, [location.pathname, refetch]);
  return q.data || {};
}

function NavLinks({ items, badges, itemClass }) {
  return items.map((it) => {
    const n = badges[it.badge];
    return (
      <NavLink
        key={it.key}
        to={it.to}
        className={({ isActive }) => [itemClass, isActive ? 'active' : ''].filter(Boolean).join(' ')}
        aria-label={n ? `${it.label}, ${n}` : undefined}
      >
        <Icon name={it.key} />
        <span>{it.label}</span>
        {n > 0 && <span className={`badge-n ${it.tone}`}>{formatNumber(n)}</span>}
      </NavLink>
    );
  });
}

export function AppShell() {
  const { user } = useAuth();
  const badges = useBadges();
  const items = navItemsFor(user.role);
  const first = (user.fullName || '').split(' ')[0];
  // F18: the quote form has its own save bar at the bottom of a phone, so the tab bar is hidden there.
  const { pathname } = useLocation();
  const formRoute = /^\/quotes\/(new|[^/]+\/(edit|revise))\/?$/.test(pathname);
  const initial = first.slice(0, 1).toUpperCase();
  return (
    <div className={formRoute ? 'shell no-tabs' : 'shell'}>
      <a className="skip" href="#main">
        {t.common.skipToContent}
      </a>
      <aside className="side">
        <Link className="side-logo" to="/today">
          <span className="wordmark">{t.appName}</span>
        </Link>
        <nav aria-label={t.nav.main} className="side-nav">
          <NavLinks items={items} badges={badges} itemClass="nav-item" />
        </nav>
        <span className="side-spacer" />
        <Link className="side-user" to="/account" aria-label={t.nav.openAccount}>
          <span className="avatar" aria-hidden="true">{initial}</span>
          <span className="nm">{first}</span>
          <span className="lbl">{t.nav.account}</span>
        </Link>
      </aside>
      <div className="main" id="main" tabIndex={-1}>
        <header className="topbar">
          <Link className="logo-sm" to="/today">
            <span className="wordmark">{t.appName}</span>
          </Link>
          <span className="spacer" />
          <div className="search-slot">
            <GlobalSearch />
          </div>
          <Link className="who" to="/account" aria-label={t.nav.openAccount}>
            <span className="avatar" aria-hidden="true">{initial}</span>
            <span className="sr-only">{first}</span>
          </Link>
        </header>
        <div className="page">
          <Outlet />
        </div>
      </div>
      <nav className="tabs" aria-label={t.nav.main}>
        <NavLinks items={items} badges={badges} itemClass="tab-item" />
      </nav>
    </div>
  );
}

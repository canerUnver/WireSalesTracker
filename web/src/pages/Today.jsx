import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { awaitingSchema, focusSchema, parse } from '../lib/schemas.js';
import { useIsPhone, useOpenParam, useRepOptions } from '../lib/hooks.js';
import { readWho, saveWho } from '../lib/focus.js';
import { t } from '../i18n/tr.js';
import { formatLongDate, todayIso } from '../lib/format.js';
import { allOrdersLink } from '../lib/period.js';
import { extractWarnings } from '../lib/warnings.js';
import { Button, EmptyState, Loading, PageHeader, Select, WarningsNote, useToast } from '../components/ui.jsx';
import { ExpiredItem, FocusItem, MoreSheet, OrderItem } from '../components/FocusParts.jsx';
import FollowUpQueue from '../components/FollowUpQueue.jsx';
import FollowUpSheet from '../components/FollowUpSheet.jsx';
import PostponeSheet from '../components/PostponeSheet.jsx';
import { QuoteDrawer } from '../components/RecordDrawers.jsx';
import TodayTeam from './TodayTeam.jsx';

/** Caps (display choices, not business rules: the order inside a group always comes from the API). */
const CAP = 10;
const CAP_ORDERS = 5;
const OPEN_KEY = 'app.today.open';
const GROUP_IDS = ['overdue', 'today', 'thisWeek', 'orders', 'expired'];

const readOpen = () => {
  try {
    return JSON.parse(sessionStorage.getItem(OPEN_KEY) || '{}');
  } catch {
    return {};
  }
};

/**
 * Who the list is for (spec 4.5). A rep always sees his own. A manager: `?who=team|me|rep&repId=`, the last choice is
 * remembered on the device (Q89) and "Ekip" is the default.
 */
function useWho(manager) {
  const [params, setParams] = useSearchParams();
  if (!manager) return { who: 'me', repId: '', setWho: () => {} };
  const fromUrl = params.get('who');
  const stored = readWho();
  const who = ['team', 'me', 'rep'].includes(fromUrl) ? fromUrl : stored.who;
  const repId = fromUrl ? params.get('repId') || '' : stored.repId || '';
  const setWho = (next, id = '') => {
    saveWho(next, id);
    setParams((prev) => {
      const p = new URLSearchParams(prev);
      p.set('who', next);
      if (next === 'rep') p.set('repId', id);
      else p.delete('repId');
      p.delete('open');
      return p;
    }, { replace: true });
  };
  return { who: who === 'rep' && !repId ? 'team' : who, repId, setWho };
}

/** Segmented control Ekip | Benim listem | Satış temsilcisi ▾ (manager). */
function WhoSwitch({ who, repId, setWho, user }) {
  const reps = useRepOptions(true);
  const options = (reps.data || []).filter((r) => r.active !== false && r.id !== user.id).map((r) => ({ value: r.id, label: r.fullName }));
  return (
    <div className="who-switch" role="group" aria-label={t.today.whoLabel}>
      {['team', 'me'].map((w) => (
        <button key={w} type="button" className="who-btn" aria-pressed={who === w} onClick={() => setWho(w)}>
          {t.today.who[w]}
        </button>
      ))}
      <Select
        aria-label={t.today.who.rep}
        value={who === 'rep' ? repId : ''}
        onChange={(v) => v && setWho('rep', v)}
        placeholder={t.today.who.rep}
        options={options}
      />
    </div>
  );
}

/** One collapsible group: a 44 px header button with the count, then its lines. */
function Group({ id, title, count, red, open, onToggle, query, shown, moreTo, children, footer }) {
  const hid = `fg-${id}-h`;
  const bid = `fg-${id}-b`;
  if (query.isPending) {
    return (
      <section id={`sec-${id}`} className="fg"><h2 className="fg-title">{title}</h2><Loading rows={3} /></section>
    );
  }
  if (query.isError) {
    return (
      <section id={`sec-${id}`} className="fg">
        <h2 className="fg-title">{title}</h2>
        <div className="state" role="alert">
          <p>{t.today.sectionError}</p>
          <Button onClick={() => query.refetch()}>{t.common.retry}</Button>
        </div>
      </section>
    );
  }
  if (!count && !footer) return null; // an empty group is hidden; its number in the summary is 0
  return (
    <section id={`sec-${id}`} className="fg" aria-labelledby={hid}>
      <h2 className="fg-h" id={hid}>
        <button type="button" className="fg-btn" aria-expanded={open} aria-controls={bid} onClick={onToggle}>
          <span aria-hidden="true">{open ? '▾' : '▸'}</span>
          <span className="fg-t">{title}</span>
          {count > 0 && <span className={red ? 'count r' : 'count'}>{count}</span>}
        </button>
      </h2>
      {open && (
        <div id={bid}>
          <ul className="fi-list">{children}</ul>
          {count > shown && (
            moreTo ? <Link className="btn ghost sm" to={moreTo}>{t.today.seeAll(count)}</Link> : <p className="small">{t.today.firstN(shown, count)}</p>
          )}
          {footer}
        </div>
      )}
    </section>
  );
}

function jump(id) {
  const el = document.getElementById(id);
  el?.scrollIntoView?.({ block: 'start' });
  const b = el?.querySelector('button');
  b?.focus?.({ preventScroll: true });
}

/** S3. Bugün: the focus list (web-redesign 4). */
export default function Today() {
  const { user } = useAuth();
  const manager = isManager(user);
  const toast = useToast();
  const phone = useIsPhone();
  const { who, repId, setWho } = useWho(manager);
  const { openId, open: openDrawer, close: closeDrawer } = useOpenParam();
  const [openState, setOpenState] = useState(readOpen);
  const [sheet, setSheet] = useState(null); // queue | postpone | more | single
  const [warnings, setWarnings] = useState([]);
  const reps = useRepOptions(manager && who === 'rep');

  const team = manager && who === 'team';
  const readOnly = who === 'rep';
  // `me` for a manager sends no ownerId (own list); a rep list sends the rep's id.
  const ownerId = who === 'rep' ? repId : undefined;
  const ownerKey = who === 'rep' ? repId : 'me';
  const repName = (reps.data || []).find((r) => r.id === repId)?.fullName || '';

  const focus = useQuery({
    queryKey: ['focus', ownerKey],
    enabled: !team,
    queryFn: async () => parse(focusSchema, await get('/quotes/my-focus', { limit: CAP, ownerId })),
  });
  const awaiting = useQuery({
    // F01: a manager's own list shows his own orders only; a rep's list shows that rep's.
    queryKey: ['awaiting', 'mine', manager ? (who === 'rep' ? repId : user.id) : null],
    enabled: !team,
    queryFn: async () => parse(awaitingSchema, await get('/quotes/awaiting-confirmation', { ownerId: manager ? (who === 'rep' ? repId : user.id) : undefined, size: CAP_ORDERS })),
  });

  const d = focus.data;
  const c = d?.counts || {};
  const lists = {
    overdue: d?.overdue || [],
    today: d?.today || [],
    thisWeek: d?.thisWeek || [],
    expired: d?.recentlyExpired || [],
  };
  const orders = awaiting.data?.items || [];
  const counts = {
    overdue: c.overdue ?? lists.overdue.length,
    today: c.today ?? lists.today.length,
    thisWeek: c.thisWeek ?? lists.thisWeek.length,
    expired: c.recentlyExpired ?? lists.expired.length,
    orders: awaiting.data?.totalItems ?? orders.length,
  };
  const overdueOld = c.overdueOld || 0;
  const firstNonEmpty = GROUP_IDS.find((g) => (counts[g] || 0) > 0 || (g === 'overdue' && overdueOld > 0));
  const isOpen = (g) => (openState[g] !== undefined ? openState[g] : g === firstNonEmpty);
  const toggle = (g) => {
    const next = { ...openState, [g]: !isOpen(g) };
    setOpenState(next);
    sessionStorage.setItem(OPEN_KEY, JSON.stringify(next));
  };
  const expand = (g) => {
    const next = { ...openState, [g]: true };
    setOpenState(next);
    sessionStorage.setItem(OPEN_KEY, JSON.stringify(next));
    setTimeout(() => jump(`sec-${g}`), 0);
  };

  const allEmpty = focus.isSuccess && awaiting.isSuccess && GROUP_IDS.every((g) => !counts[g]) && !overdueOld;
  const summary = focus.isSuccess ? t.today.summary(counts.overdue, counts.today, counts.thisWeek) : null;
  const showSummary = focus.isSuccess && counts.overdue + counts.today + counts.thisWeek > 0;
  const ownerParam = manager ? `&ownerId=${who === 'rep' ? repId : 'me'}` : '';

  const handlers = {
    onOpen: (q) => (phone ? undefined : openDrawer(q.id)),
    onFollow: (q, list) => setSheet({ type: 'queue', ...queueFrom(list, q, '') }),
    onOutcome: (q, outcome, list) => setSheet({ type: 'queue', ...queueFrom(list, q, outcome) }),
    onPostponeSheet: (q, date) => setSheet({ type: 'postpone', quote: q, date }),
    onPostponed: (res, msg) => {
      setWarnings(extractWarnings(res));
      toast(msg);
    },
    onMore: (q, list) => setSheet({ type: 'more', q, list }),
  };
  /** Snapshot of the group from the clicked item to the end (spec 4.3, max 10). */
  function queueFrom(list = [], q, outcome) {
    const i = Math.max(0, list.findIndex((x) => x.id === q.id));
    return { items: list.slice(i, i + CAP).map((x) => ({ id: x.id, name: x.customer.name })), outcome };
  }
  const forGroup = (list) => ({
    ...handlers,
    onFollow: (q) => handlers.onFollow(q, list),
    onOutcome: (q, o) => handlers.onOutcome(q, o, list),
    onMore: (q) => handlers.onMore(q, list),
  });

  const visibleIds = [...lists.overdue, ...lists.today, ...lists.thisWeek, ...lists.expired].map((x) => x.id);
  const item = (list) => {
    const h = forGroup(list);
    return list.map((q) => <FocusItem key={q.id} q={q} phone={phone} readOnly={readOnly} handlers={h} selected={openId === q.id} />);
  };
  const oldLine = overdueOld > 0 && (
    <p className="fg-old"><Link className="btn ghost sm" to={`/quotes?view=old${ownerParam}`}>{t.today.old(overdueOld)}</Link></p>
  );

  const title = who === 'rep' && repName ? t.today.repTitle(repName) : t.today.title;

  return (
    <div className={`page-today${openId && !phone ? ' has-drawer' : ''}`}>
      <PageHeader title={title} sub={formatLongDate(todayIso())}>
        <Link className="btn primary" to="/quotes/new">{t.today.newQuote}</Link>
      </PageHeader>

      {manager && <WhoSwitch who={who} repId={repId} setWho={setWho} user={user} />}
      <WarningsNote warnings={warnings} />

      {team && <TodayTeam onPickRep={(id) => setWho('rep', id)} />}

      {!team && (
        <>
          {showSummary && (
            <p className="fi-summary" aria-label={t.today.jobsHeading}>
              {['overdue', 'today', 'thisWeek'].map((g, i) => (
                <span key={g}>
                  {i > 0 && ' · '}
                  <button type="button" className={g === 'overdue' && counts.overdue > 0 ? 'link-btn red' : 'link-btn'} disabled={!counts[g]} onClick={() => expand(g)}>{summary[i]}</button>
                </span>
              ))}
            </p>
          )}

          {allEmpty && (
            who === 'me' && manager ? (
              <EmptyState action={<Button variant="ghost" onClick={() => setWho('team')}>{t.today.who.team}</Button>}>{t.today.mineEmpty}</EmptyState>
            ) : who === 'rep' ? (
              <EmptyState>{t.today.repEmpty(repName)}</EmptyState>
            ) : (
              <EmptyState action={<Link className="btn secondary" to="/quotes/new">{t.quotes.newQuote}</Link>}>{t.today.emptyAll}</EmptyState>
            )
          )}

          {focus.isPending && <Loading rows={3} />}
          {focus.isError && (
            <div className="state" role="alert">
              <p>{t.today.sectionError}</p>
              <Button onClick={() => focus.refetch()}>{t.common.retry}</Button>
            </div>
          )}
          {focus.isSuccess && (
            <>
          <Group id="overdue" title={t.today.groups.overdue} count={counts.overdue} red open={isOpen('overdue')} onToggle={() => toggle('overdue')} query={focus} shown={lists.overdue.length} moreTo={`/quotes?view=overdue${ownerParam}`} footer={oldLine || undefined}>
            {item(lists.overdue)}
          </Group>
          <Group id="today" title={t.today.groups.today} count={counts.today} open={isOpen('today')} onToggle={() => toggle('today')} query={focus} shown={lists.today.length} moreTo={`/quotes?view=today${ownerParam}`}>
            {item(lists.today)}
          </Group>
          <Group id="thisWeek" title={t.today.groups.thisWeek} count={counts.thisWeek} open={isOpen('thisWeek')} onToggle={() => toggle('thisWeek')} query={focus} shown={lists.thisWeek.length} moreTo={`/quotes?view=week${ownerParam}`}>
            {item(lists.thisWeek)}
          </Group>
            </>
          )}
          <Group id="orders" title={t.today.groups.orders} count={counts.orders} open={isOpen('orders')} onToggle={() => toggle('orders')} query={awaiting} shown={orders.length} moreTo={allOrdersLink()}>
            {orders.map((o) => <OrderItem key={o.id} o={o} phone={phone} readOnly={readOnly} />)}
          </Group>
          {focus.isSuccess && (
          <Group id="expired" title={t.today.groups.expired} count={counts.expired} open={isOpen('expired')} onToggle={() => toggle('expired')} query={focus} shown={lists.expired.length}>
            {lists.expired.map((q) => <ExpiredItem key={q.id} q={q} phone={phone} readOnly={readOnly} onCloseLost={(x) => setSheet({ type: 'single', id: x.id, mode: 'closeLost' })} />)}
          </Group>
          )}
        </>
      )}

      {openId && !phone && !team && <QuoteDrawer id={openId} ids={visibleIds} onOpen={openDrawer} onClose={() => closeDrawer(openId)} />}

      {sheet?.type === 'queue' && (
        <FollowUpQueue
          items={sheet.items}
          initialOutcome={sheet.outcome}
          onClose={() => setSheet(null)}
          onDone={(detail, msg) => {
            setWarnings(extractWarnings(detail));
            toast(msg);
          }}
        />
      )}
      {sheet?.type === 'single' && (
        <FollowUpSheet
          quoteId={sheet.id}
          mode={sheet.mode}
          onClose={() => setSheet(null)}
          onDone={(detail, msg) => {
            setSheet(null);
            setWarnings(extractWarnings(detail));
            toast(msg);
          }}
        />
      )}
      {sheet?.type === 'postpone' && (
        <PostponeSheet
          quote={sheet.quote}
          initialDate={sheet.date}
          onClose={() => setSheet(null)}
          onDone={(detail, msg) => {
            setSheet(null);
            handlers.onPostponed(detail, msg);
          }}
        />
      )}
      {sheet?.type === 'more' && <MoreSheet q={sheet.q} handlers={forGroup(sheet.list)} onClose={() => setSheet(null)} />}
    </div>
  );
}

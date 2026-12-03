import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { get } from '../../lib/api.js';
import { useUrlFilters } from '../../lib/hooks.js';
import { lastWeekStart } from '../../lib/period.js';
import { t } from '../../i18n/tr.js';
import { countryName, formatDate, formatMoney, formatMoneyList, formatNumber, formatTons, shiftDate } from '../../lib/format.js';
import { Button, Card, EmptyState, ErrorState, Loading } from '../../components/ui.jsx';
import { MoneyLines } from '../../components/fmt.jsx';
import BarList from '../../components/charts/BarList.jsx';
import BigNumber, { BigNumbers } from '../../components/charts/BigNumber.jsx';
import { RepLink, ReportPage, SeeAll } from './common.jsx';

const figTons = (f) => formatTons(f?.tons?.tons, { incomplete: f?.tons?.incomplete > 0 });

/** One big number of the week: tons, the count and money per currency as lines, comparison arrows against other weeks. */
function Group({ title, f, prev, last, good }) {
  const lines = [t.reports.countTons(f.count, figTons(f)), ...formatMoneyList(f.value)];
  return (
    <BigNumber
      label={title}
      value={figTons(f)}
      lines={lines}
      sub={last ? `${t.reports.vsLastYear}: ${figTons(last)}` : undefined}
      compare={prev ? { label: t.reports.vsPrev, value: figTons(prev), a: f.tons?.tons, b: prev.tons?.tons, good } : undefined}
    />
  );
}

function QuoteLink({ id, children }) {
  return <Link to={`/quotes/${id}`}>{children}</Link>;
}

function DealList({ title, items, count, to }) {
  return (
    <Card title={title} count={count ?? items?.length}>
      {!items || items.length === 0 ? (
        <p className="small">{t.reports.nothing}</p>
      ) : (
        <div className="rows">
          {items.map((d) => (
            <div className="row" key={d.quoteId}>
              <div className="grow">
                <div className="t"><QuoteLink id={d.quoteId}>{d.customer}</QuoteLink> <span className="small">{countryName(d.country)}</span></div>
                <div className="m">{d.quoteNo} · <RepLink repId={d.repId}>{d.rep}</RepLink> · {formatDate(d.validUntil)}</div>
              </div>
              <div className="r">
                <div className="big num">{formatMoney(d.value, d.currency)}</div>
                <div className="m num">{formatTons(d.tons, { incomplete: d.tonsIncomplete })}</div>
              </div>
            </div>
          ))}
        </div>
      )}
      <SeeAll count={count} shown={items?.length || 0} to={to} />
    </Card>
  );
}

/** S11. Haftalık özet. Sections the API sends as null (rep) are not rendered. */
export default function Weekly() {
  const [filters, setValue] = useUrlFilters({ weekStart: lastWeekStart() });
  const query = useQuery({ queryKey: ['digest', filters.weekStart], queryFn: () => get('/reports/weekly-digest', { weekStart: filters.weekStart }) });
  const d = query.data;
  const nav = (
    <div className="row-btns" style={{ alignItems: 'center', marginBottom: 12 }}>
      <Button onClick={() => setValue('weekStart', shiftDate(filters.weekStart, -7))}>← {t.reports.prevWeek}</Button>
      <strong>{d ? t.reports.weekRange(formatDate(d.weekStart), formatDate(d.weekEnd)) : formatDate(filters.weekStart)}</strong>
      <Button onClick={() => setValue('weekStart', shiftDate(filters.weekStart, 7))}>{t.reports.nextWeek} →</Button>
    </div>
  );
  return (
    <ReportPage title={t.reports.cards.weekly.title} question={t.reports.cards.weekly.q} filterArea={nav}>
      {query.isPending && <Loading rows={5} tall />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (
        <>
          {d.week && (
            <BigNumbers cols={3}>
              <Group title={t.reports.sent} f={d.week.sent} prev={d.previousWeek?.sent} last={d.sameWeekLastYear?.sent} good="up" />
              <Group title={t.reports.wonG} f={d.week.won} prev={d.previousWeek?.won} last={d.sameWeekLastYear?.won} good="up" />
              <Group title={t.reports.missedG} f={d.week.missed} prev={d.previousWeek?.missed} last={d.sameWeekLastYear?.missed} good="down" />
            </BigNumbers>
          )}
          {d.openPipeline && (
            <Card title={t.reports.openPipeline}>
              <p className="num">{t.reports.countTons(d.openPipeline.count, figTons(d.openPipeline))}</p>
              <MoneyLines list={d.openPipeline.value} />
              {d.openPipeline.value?.length > 1 && <p className="small">{t.common.currencyNote}</p>}
            </Card>
          )}
          {d.expiringThisWeek && <DealList title={t.reports.expiringThisWeek} items={d.expiringThisWeek} count={d.expiringThisWeekCount} />}
          {d.overdueFollowUps && (
            <Card title={t.reports.overdueFollowUps} count={d.overdueFollowUpsCount ?? d.overdueFollowUps.length}>
              <BarList
                ariaLabel={t.charts.overdueByRep}
                limit={7}
                items={d.overdueFollowUps.map((r) => ({ key: r.repId, label: r.repName, sub: `${t.reports.avgDays(formatNumber(r.medianDaysOverdue, 0))}`, value: r.count, display: `${formatNumber(r.count)} ${t.charts.teams}`, href: `/reps/${r.repId}` }))}
              />
              <SeeAll count={d.overdueFollowUpsCount} shown={d.overdueFollowUps.length} to="/reports/follow-up" />
            </Card>
          )}
          {d.topOpenDeals && <DealList title={t.reports.topOpen} items={d.topOpenDeals} />}
          {d.wonNotConfirmed && (
            <Card title={t.reports.wonNotConfirmed} count={d.wonNotConfirmedCount ?? d.wonNotConfirmed.length}>
              {d.wonNotConfirmed.length === 0 ? <p className="small">{t.reports.nothing}</p> : d.wonNotConfirmed.map((o) => (
                <div className="row" key={o.quoteId}>
                  <div className="grow">
                    <div className="t"><QuoteLink id={o.quoteId}>{o.customer}</QuoteLink></div>
                    <div className="m">{o.quoteNo} · <RepLink repId={o.repId}>{o.rep}</RepLink> · {t.common.daysAgoWon(o.daysSinceWon)}</div>
                  </div>
                  <div className="r"><div className="big num">{formatMoney(o.wonValue, o.currency)}</div><div className="m num">{formatTons(o.wonTons, { incomplete: o.wonTonsIncomplete })}</div></div>
                </div>
              ))}
              <SeeAll count={d.wonNotConfirmedCount} shown={d.wonNotConfirmed.length} to="/reports/orders" />
            </Card>
          )}
          {d.lateReorders && (
            <Card title={t.reports.lateReorders} count={d.lateReordersCount ?? d.lateReorders.length}>
              {d.lateReorders.length === 0 ? <p className="small">{t.reports.nothing}</p> : d.lateReorders.map((r) => (
                <div className="row" key={r.customerId}>
                  <div className="grow">
                    <div className="t"><Link to={`/customers/${r.customerId}`}>{r.customer}</Link> <span className="small">{countryName(r.country)}</span></div>
                    <div className="m"><RepLink repId={r.repId}>{r.rep}</RepLink></div>
                  </div>
                  <div className="r red">{r.daysLate != null && t.reports.daysLateText(r.daysLate)}</div>
                </div>
              ))}
              <SeeAll count={d.lateReordersCount} shown={d.lateReorders.length} to="/reports/reorder?status=LATE" />
            </Card>
          )}
          {d.pendingPriceApprovals && (
            <Card title={t.reports.pendingApprovals} count={d.pendingPriceApprovalsCount ?? d.pendingPriceApprovals.length} countTone="a">
              {d.pendingPriceApprovals.length === 0 ? <p className="small">{t.reports.nothing}</p> : d.pendingPriceApprovals.map((p) => (
                <div className="row" key={p.approvalId}>
                  <div className="grow"><div className="t"><Link to="/approvals?sort=createdAt&dir=asc">{p.quoteNo}</Link></div><div className="m"><RepLink repId={p.repId}>{p.rep}</RepLink> · {formatDate(p.requestedAt)} · {p.reason}</div></div>
                </div>
              ))}
              <SeeAll count={d.pendingPriceApprovalsCount} shown={d.pendingPriceApprovals.length} to="/approvals?sort=createdAt&dir=asc" />
            </Card>
          )}
          {!d.week && !d.expiringThisWeek?.length && !d.overdueFollowUps?.length && !d.wonNotConfirmed?.length && !d.lateReorders?.length && (
            <EmptyState>{t.states.emptyPeriod}</EmptyState>
          )}
        </>
      )}
    </ReportPage>
  );
}

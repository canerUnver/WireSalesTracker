import { useQuery } from '@tanstack/react-query';
import { get } from '../../lib/api.js';
import { periodRange } from '../../lib/period.js';
import { t } from '../../i18n/tr.js';
import { formatNumber, formatPercent, formatTons } from '../../lib/format.js';
import { Button, Card, ChipGroup, EmptyState, ErrorState, Loading } from '../../components/ui.jsx';
import BarList from '../../components/charts/BarList.jsx';
import BigNumber, { BigNumbers } from '../../components/charts/BigNumber.jsx';
import OutcomeBar from '../../components/charts/OutcomeBar.jsx';
import TargetProgress from '../../components/charts/TargetProgress.jsx';
import { MoneyLines, WinRate } from '../../components/fmt.jsx';
import { GroupChips, PeriodPicker, RepLink, RepPicker, ReportPage, SortPhone, SortTh, useReportFilters, useSort } from './common.jsx';

const figTons = (f) => formatTons(f?.tons?.tons, { incomplete: f?.tons?.incomplete > 0 });

function TargetCard({ row, title, showRunRate }) {
  const p = row.period;
  const noTarget = p.target?.tons == null && !(p.valueAttainment || []).length;
  return (
    <Card title={title}>
      {noTarget ? (
        <p className="small">{t.reports.noTarget}</p>
      ) : (
        <>
          <TargetProgress
            label={t.reports.tonTarget}
            actual={{ tons: p.won?.tons?.tons, incomplete: p.won?.tons?.incomplete > 0 }}
            target={p.target?.tons != null ? { tons: p.target.tons } : null}
            attainment={p.tonsAttainment}
            projected={showRunRate && row.runRate ? { tons: row.runRate.projectedTons, attainment: row.runRate.projectedAttainment } : null}
          />
          {(p.valueAttainment || []).map((v) => (
            <p className="num small" key={v.currency}>
              {v.currency === 'TRY' ? 'TL' : v.currency}: {formatNumber(v.actual)} / {formatNumber(v.target)} · {formatPercent(v.attainment)}
            </p>
          ))}
          <p className="small">{t.reports.confirmedTons}: {figTons(p.confirmed)}</p>
          {row.ytd && <p className="small">{t.reports.ytd}: {formatPercent(row.ytd.tonsAttainment)}</p>}
        </>
      )}
    </Card>
  );
}

/** S14. Hedef durumu. */
export function Targets() {
  const { filters, setValue, manager } = useReportFilters({ g: 'MONTH' }, { period: false });
  const g = filters.g;
  const range = periodRange(g === 'QUARTER' ? 'quarter' : g === 'YEAR' ? 'year' : 'month');
  const params = { ...range, granularity: g, repId: manager ? filters.repId : undefined };
  const query = useQuery({ queryKey: ['report', 'targets', params], queryFn: () => get('/reports/target-attainment', params) });
  const d = query.data;
  const chips = [
    { value: 'MONTH', label: t.reports.gMonth },
    { value: 'QUARTER', label: t.reports.gQuarter },
    { value: 'YEAR', label: t.reports.gYear },
  ];
  return (
    <ReportPage
      title={t.reports.cards.targets.title}
      question={t.reports.cards.targets.q}
      filterArea={
        <div>
          <ChipGroup ariaLabel={t.reports.period} options={chips} value={g} onChange={(v) => setValue('g', v)} />
          {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
        </div>
      }
    >
      {query.isPending && <Loading rows={4} tall />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (
        <>
          {manager && d.overall && <TargetCard row={d.overall} title={t.reports.overall} showRunRate={g === 'MONTH'} />}
          {[...(d.reps || [])].sort((x, y) => (y.period.tonsAttainment == null ? -1 : Number(y.period.tonsAttainment)) - (x.period.tonsAttainment == null ? -1 : Number(x.period.tonsAttainment))).map((r) => (
            <TargetCard key={r.repId} row={r} title={r.active ? r.repName : `${r.repName} ${t.common.inactiveSuffix}`} showRunRate={g === 'MONTH'} />
          ))}
          {!d.overall && !(d.reps || []).length && <EmptyState>{t.states.emptyPeriod}</EmptyState>}
        </>
      )}
    </ReportPage>
  );
}

/** S15. Satış temsilcisi performansı. A rep sees own KPI tiles and own buckets only (the API scopes). */
export function Reps() {
  const { filters, params, setValue, setMany, manager } = useReportFilters({ g: 'MONTH' });
  const apiParams = { ...params, granularity: filters.g };
  const query = useQuery({ queryKey: ['report', 'reps', apiParams], queryFn: () => get('/reports/rep-performance', apiParams) });
  const d = query.data;
  // BE-16: where did the tons quoted in the period go? Scope = own data for a rep, the repId filter (or all) for a manager.
  const outcomeParams = { from: params.from, to: params.to, repId: manager ? params.repId : undefined };
  const outcome = useQuery({ queryKey: ['report', 'quoted-outcome', outcomeParams], queryFn: () => get('/reports/quoted-outcome', outcomeParams) });
  const o = outcome.data;
  const inc = (f) => Number(f?.incomplete) > 0;
  const chips = [
    { value: 'WEEK', label: t.reports.gWeek },
    { value: 'MONTH', label: t.reports.gMonth },
    { value: 'YEAR', label: t.reports.gYear },
  ];
  // F21: the manager table is a complete list (not paged), so it is sorted in the browser by tons, rate and counts.
  // Never by money: rows have different currencies.
  const sortState = useSort(filters, setMany, { sort: 'won', dir: 'desc', descFirst: ['sent', 'won', 'missed', 'winRate', 'followUps'] });
  const keyOf = {
    sent: (r) => Number(r.overall.sent.tons.tons),
    won: (r) => Number(r.overall.won.tons.tons),
    missed: (r) => Number(r.overall.missed.missed.tons.tons),
    winRate: (r) => (r.overall.rates.winRate == null ? -1 : Number(r.overall.rates.winRate)),
    followUps: (r) => r.overall.followUpsLogged,
  }[sortState.sort] || (() => 0);
  const sortedReps = [...(d?.reps || [])].sort((a, b) => (sortState.dir === 'asc' ? 1 : -1) * (keyOf(a) - keyOf(b)));
  return (
    <ReportPage
      title={t.reports.cards.reps.title}
      question={manager ? t.reports.cards.reps.q : t.reports.cards.reps.qRep}
      filterArea={
        <div>
          <PeriodPicker filters={filters} setMany={setMany} />
          {!manager && <GroupChips options={chips} value={filters.g} onChange={(v) => setValue('g', v)} />}
          {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
        </div>
      }
    >
      {query.isPending && <Loading rows={4} tall />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (d.reps || []).length === 0 && <EmptyState>{t.states.emptyPeriod}</EmptyState>}
      {outcome.isError && (
        <div className="state" role="alert">
          <p>{t.today.blockError}</p>
          <Button onClick={() => outcome.refetch()}>{t.common.retry}</Button>
        </div>
      )}
      {o?.quoted && (
        <Card as="div">
          <OutcomeBar
            quoted={{ tons: o.quoted.tons, count: o.quoted.count, incomplete: inc(o.quoted) }}
            segments={['won', 'missed', 'open', 'other'].map((k) => ({ key: k, label: t.charts.outcomeSeg[k], tons: o[k]?.tons ?? '0', incomplete: inc(o[k]) }))}
          />
        </Card>
      )}
      {d && !manager && d.reps?.[0] && (
        <>
          <BigNumbers>
            <BigNumber label={t.reports.repSent} value={formatNumber(d.reps[0].overall.sent.count)} sub={figTons(d.reps[0].overall.sent)} />
            <BigNumber label={t.reports.wonTonsBars} value={figTons(d.reps[0].overall.won)} />
            <BigNumber label={t.reports.winRate} value={<WinRate value={d.reps[0].overall.rates.winRate} />} />
            <BigNumber label={t.reports.repFollowUps} value={formatNumber(d.reps[0].overall.followUpsLogged)} />
          </BigNumbers>
          <Card as="div" className="tbl-wrap">
            <table className="tbl">
              <thead><tr><th>{t.reports.period}</th><th>{t.reports.repSent}</th><th>{t.reports.repWon}</th><th>{t.reports.repMissed}</th></tr></thead>
              <tbody>
                {d.reps[0].buckets.map((b) => (
                  <tr key={b.bucketStart}>
                    <td className="c1 num">{b.bucketStart}</td>
                    <td className="cm">{t.reports.countTons(b.metrics.sent.count, figTons(b.metrics.sent))}</td>
                    <td className="cm">{t.reports.countTons(b.metrics.won.count, figTons(b.metrics.won))}</td>
                    <td className="cm">{t.reports.countTons(b.metrics.missed.missed.count, figTons(b.metrics.missed.missed))}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        </>
      )}
      {d && manager && (d.reps || []).length > 0 && (
        <>
          <SortPhone sortState={sortState} options={[
            { value: 'sent', label: t.reports.sortSent }, { value: 'won', label: t.reports.sortWon }, { value: 'missed', label: t.reports.sortMissed },
            { value: 'winRate', label: t.reports.winRate }, { value: 'followUps', label: t.reports.sortFollowUps },
          ]} />
          <Card as="div" className="tbl-wrap">
            <table className="tbl">
              <thead>
                <tr>
                  <th>{t.reports.rep}</th><SortTh k="sent" sortState={sortState}>{t.reports.repSent}</SortTh>
                  <SortTh k="followUps" sortState={sortState}>{t.reports.repFollowUps}</SortTh><SortTh k="won" sortState={sortState}>{t.reports.repWon}</SortTh>
                  <SortTh k="missed" sortState={sortState}>{t.reports.repMissed}</SortTh><SortTh k="winRate" sortState={sortState}>{t.reports.winRate}</SortTh><th>{t.reports.medianDaysToWin}</th>
                </tr>
              </thead>
              <tbody>
                {sortedReps.map((r) => (
                  <tr key={r.repId}>
                    <td className="c1"><RepLink repId={r.repId}>{r.active ? r.repName : `${r.repName} ${t.common.inactiveSuffix}`}</RepLink></td>
                    <td className="cm">{t.reports.countTons(r.overall.sent.count, figTons(r.overall.sent))}</td>
                    <td className="cm num">{r.overall.followUpsLogged}</td>
                    <td className="cm">{t.reports.countTons(r.overall.won.count, figTons(r.overall.won))}<br /><MoneyLines list={r.overall.won.value} /></td>
                    <td className="cm">{t.reports.countTons(r.overall.missed.missed.count, figTons(r.overall.missed.missed))}</td>
                    <td className="cm"><WinRate value={r.overall.rates.winRate} /></td>
                    <td className="cm num">{r.overall.rates.medianDaysToWin != null ? t.reports.days(formatNumber(r.overall.rates.medianDaysToWin, 0)) : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
          <Card title={t.reports.wonTonsBars}>
            <BarList
              tone="won"
              ariaLabel={t.charts.byRepWon}
              items={sortedReps.map((r) => ({ key: r.repId, label: r.repName, value: r.overall.won.tons.tons, display: figTons(r.overall.won), href: `/reps/${r.repId}` }))}
            />
          </Card>
        </>
      )}
    </ReportPage>
  );
}

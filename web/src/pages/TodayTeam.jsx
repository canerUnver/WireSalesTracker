import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { t } from '../i18n/tr.js';
import { formatDayRange, formatNumber, formatTons, todayIso } from '../lib/format.js';
import { allOrdersLink, periodRange } from '../lib/period.js';
import { Button, Loading } from '../components/ui.jsx';
import BarList from '../components/charts/BarList.jsx';
import BigNumber, { BigNumbers } from '../components/charts/BigNumber.jsx';
import TargetProgress from '../components/charts/TargetProgress.jsx';

/** One block's own failure line (spec 4.7): "Bu bölüm yüklenemedi." + "Tekrar dene". */
function BlockError({ query }) {
  return (
    <div className="state" role="alert">
      <p>{t.today.blockError}</p>
      <Button onClick={() => query.refetch()}>{t.common.retry}</Button>
    </div>
  );
}

const tonsOf = (f) => ({ value: formatTons(f?.tons), prefix: f?.incomplete > 0 ? '≥' : undefined });

/**
 * Manager "Ekip" (web-redesign 4.5): "Ekipte bu hafta ne oldu, kim geride?" Four big numbers and the overdue-by-rep bars come
 * from the weekly digest, the month target bar from target-attainment, "Ekip işleri" from /me/badges. Each block loads and
 * fails on its own. `onPickRep(id)` switches Bugün to that rep (a bar click).
 */
export default function TodayTeam({ onPickRep }) {
  const today = todayIso();
  const digest = useQuery({
    queryKey: ['digest', 'current-week'],
    queryFn: () => get('/reports/weekly-digest', { weekStart: today }),
    retry: false,
  });
  const month = periodRange('month', today);
  const target = useQuery({
    queryKey: ['today-target', month.from],
    queryFn: () => get('/reports/target-attainment', { from: month.from, to: month.to, granularity: 'MONTH' }),
    retry: false,
  });
  const badges = useQuery({ queryKey: ['badges'], queryFn: () => get('/me/badges') });

  const d = digest.data;
  const range = d?.weekStart && d?.weekEnd ? formatDayRange(d.weekStart, d.weekEnd) : '';
  const approvals = d?.pendingPriceApprovalsCount ?? (d?.pendingPriceApprovals || []).length;
  const overdue = (d?.overdueFollowUps || []).map((r) => ({
    key: r.repId,
    label: r.repName,
    sub: t.today.overdueSub(formatNumber(r.medianDaysOverdue, 0)),
    value: r.count,
    display: t.today.overdueUnit(r.count),
    onClick: () => onPickRep(r.repId),
  }));
  const p = target.data?.overall?.period;
  const run = target.data?.overall?.runRate;
  const b = badges.data;
  const teamRows = [
    b?.pendingApprovals != null && { text: t.today.teamApprovals(b.pendingApprovals), to: '/approvals', go: t.today.teamApprovalsGo },
    b?.teamAwaitingConfirmation != null && { text: t.today.teamAwaiting(b.teamAwaitingConfirmation), to: allOrdersLink(), go: t.today.teamAwaitingGo },
  ].filter(Boolean);

  return (
    <div className="today-team">
      <section aria-labelledby="week-h">
        <div className="strip-h">
          <h2 id="week-h">{t.today.weekHeading}</h2>
          {range && <span className="small">({range})</span>}
        </div>
        {digest.isPending && <Loading rows={1} tall />}
        {digest.isError && <BlockError query={digest} />}
        {d?.week && (
          <BigNumbers cols={4}>
            <BigNumber
              label={t.today.statWon}
              {...tonsOf(d.week.won.tons)}
              href="/reports/won"
              compare={d.previousWeek?.won ? { label: t.today.lastWeekLabel, value: formatTons(d.previousWeek.won.tons.tons), a: d.week.won.tons.tons, b: d.previousWeek.won.tons.tons, good: 'up' } : undefined}
            />
            <BigNumber
              label={t.today.statMissed}
              {...tonsOf(d.week.missed.tons)}
              href="/reports/missed"
              compare={d.previousWeek?.missed ? { label: t.today.lastWeekLabel, value: formatTons(d.previousWeek.missed.tons.tons), a: d.week.missed.tons.tons, b: d.previousWeek.missed.tons.tons, good: 'down' } : undefined}
            />
            <BigNumber label={t.today.statOpen} {...tonsOf(d.openPipeline?.tons)} href="/reports/pipeline" />
            <BigNumber label={t.today.statApprovals} value={String(approvals)} sub={t.today.statApprovalsSub} href="/approvals" />
          </BigNumbers>
        )}
      </section>

      <section aria-label={t.today.target}>
        {target.isPending && <Loading rows={1} />}
        {target.isError && <BlockError query={target} />}
        {target.isSuccess && (
          p?.target?.tons != null ? (
            <TargetProgress
              label={t.today.target}
              actual={{ tons: p.won?.tons?.tons, incomplete: p.won?.tons?.incomplete > 0 }}
              target={{ tons: p.target.tons }}
              attainment={p.tonsAttainment}
              projected={run ? { tons: run.projectedTons, attainment: run.projectedAttainment } : null}
              href="/reports/targets"
            />
          ) : (
            <p className="small"><Link to="/reports/targets">{t.today.noTarget}</Link></p>
          )
        )}
      </section>

      {!digest.isError && (
        <section aria-labelledby="overdue-h">
          <h2 id="overdue-h">{t.today.overdueByRep}</h2>
          {digest.isPending && <Loading rows={2} />}
          {d && (overdue.length ? (
            <>
              <BarList items={overdue} limit={7} ariaLabel={t.today.overdueByRep} />
              {(d.overdueFollowUpsCount ?? overdue.length) > 7 && (
                <Link className="btn ghost sm" to="/reports/follow-up">{t.today.allReps(d.overdueFollowUpsCount)}</Link>
              )}
            </>
          ) : <p className="small">{t.charts.noData}</p>)}
        </section>
      )}

      {teamRows.length > 0 && (
        <section aria-labelledby="teamwork-h">
          <h2 id="teamwork-h">{t.today.teamWork}</h2>
          <div className="rows plain">
            {teamRows.map((r) => (
              <div className="row" key={r.to}>
                <div className="grow">{r.text}</div>
                <Link className="btn sm secondary" to={r.to}>{r.go}</Link>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

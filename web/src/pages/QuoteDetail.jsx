import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { del, get, patch, post } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { useQuoteDefaults } from '../lib/hooks.js';
import { backdateDaysFrom, boundsFor } from '../lib/dateRules.js';
import { extractWarnings, mergeWarnings } from '../lib/warnings.js';
import { quoteDetailSchema, parse } from '../lib/schemas.js';
import { enums, label, t } from '../i18n/tr.js';
import { countryName, daysLeftText, formatDate, formatMoney, formatNumber, formatPricePerTon, formatQuoteNo, formatTons, formatContainers, overdueText, todayIso } from '../lib/format.js';
import { Banner, Button, Card, ErrorBanner, ErrorState, Field, Loading, Select, Signal, StatusDot, TextInput, useToast } from '../components/ui.jsx';
import { MenuButton } from '../components/Popover.jsx';
import { StageBar } from '../components/StageBar.jsx';
import { Collapse, InfoList, LinesTable, RelatedColumn, Timeline, WarningsLine } from '../components/QuoteParts.jsx';
import { rememberRecent } from '../lib/recent.js';
import { useIsPhone } from '../lib/hooks.js';
import { DateField } from '../components/DateField.jsx';
import { Sheet, SheetFooter } from '../components/Sheet.jsx';
import FollowUpSheet, { invalidateQuoteData } from '../components/FollowUpSheet.jsx';
import ApprovalRequestSheet from '../components/ApprovalRequestSheet.jsx';
import PostponeSheet from '../components/PostponeSheet.jsx';
import { PriceCheck } from './QuoteForm.jsx';

const opts = (group, skip = []) => Object.entries(enums[group]).filter(([k]) => !skip.includes(k)).map(([value, text]) => ({ value, label: text }));

/** "1. Galvaniz tel 2,50 mm 50x50 mm": the coating word is left out when it repeats the product name. */
export function lineTitle(l) {
  const parts = [label('productCategory', l.productCategory)];
  const repeats = l.coating === 'GALVANIZED' && l.productCategory === 'GALVANIZED_WIRE';
  if (l.coating && !repeats) parts.push(label('coating', l.coating));
  if (l.diameterMm) parts.push(t.detail.mm(formatNumber(l.diameterMm, 2)));
  if (l.aperture) parts.push(l.aperture);
  if (l.panelOrRollSize) parts.push(l.panelOrRollSize);
  return `${l.lineNo}. ${parts.join(' ')}`;
}

/** S6. Quote page (web-redesign 5.1): header with actions, numbers, stage bar, one warnings line, three columns (tabs on a phone). */
export default function QuoteDetail() {
  const { id } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const phone = useIsPhone();
  const [sheet, setSheet] = useState(null); // followUp | closeLost | send | notQuoted | cancelOrder | approval | restoreOrder
  const [closeOutcome, setCloseOutcome] = useState('');
  const [moreSheet, setMoreSheet] = useState(false);
  // Soft warnings: from the form that navigated here and from the last save on this page (lib/warnings.js).
  const location = useLocation();
  const [saveWarnings, setSaveWarnings] = useState(() => location.state?.warnings || []);
  const query = useQuery({ queryKey: ['quote', id], queryFn: async () => parse(quoteDetailSchema, await get(`/quotes/${id}`)) });
  const q = query.data;
  const owner = q && q.owner.id === user.id;
  const manager = isManager(user);
  const draftBelow = q?.status === 'DRAFT' && owner && q.lines.some((l) => l.belowFloor);
  const approvals = useQuery({
    queryKey: ['approvals', 'quote', id],
    // A single quote has few approvals: one request with the maximum page size (200) is enough.
    queryFn: async () => (await get('/price-approvals', { quoteId: id, size: 200 })).items,
    enabled: !!draftBelow,
  });
  if (q) rememberRecent(user.id, { type: 'quote', id: q.id, label: `${formatQuoteNo(q.quoteNo, q.revisionNo)} · ${q.customer.name}`, sub: countryName(q.customer.countryCode) });

  const dup = useMutation({
    mutationFn: () => post(`/quotes/${id}/duplicate`),
    onSuccess: (res) => {
      invalidateQuoteData(qc);
      toast(t.detail.duplicated(res.quoteNo));
      navigate(`/quotes/${res.id}/edit`);
    },
  });
  const remove = useMutation({
    mutationFn: () => del(`/quotes/${id}`),
    onSuccess: () => {
      invalidateQuoteData(qc, id);
      toast(t.detail.deleted);
      navigate('/quotes', { replace: true });
    },
  });

  if (query.isPending) return <Loading rows={8} tall />;
  if (query.isError) return <ErrorState error={query.error} onRetry={() => query.refetch()} onBack={() => navigate('/quotes')} />;

  const done = (res, msg) => {
    setSheet(null);
    setSaveWarnings(extractWarnings(res));
    if (msg) toast(msg);
    query.refetch();
  };
  const cur = q.currency;
  const s = q.status;
  const approvalList = approvals.data || [];
  const pendingApproval = approvalList.find((a) => a.status === 'PENDING');
  const rejectedApproval = !pendingApproval && approvalList.find((a) => a.status === 'REJECTED');

  // Actions by status and role (S6 table, web-redesign 5.1). Nothing is rendered disabled.
  const act = (key, text, onClick, extra = {}) => ({ key, text, onClick, ...extra });
  const primary = [];
  const secondary = [];
  const menus = []; // [{ label, items }]
  const diger = [];
  const copy = act('dup', t.detail.duplicate, () => dup.mutate());
  if (owner) {
    if (s === 'DRAFT') {
      primary.push(act('send', t.detail.markSent, () => setSheet('send')));
      secondary.push(act('edit', t.common.edit, () => navigate(`/quotes/${id}/edit`)));
      diger.push(act('nq', t.detail.notQuotedAction, () => setSheet('notQuoted')), copy, act('del', t.detail.deleteDraft, () => { if (window.confirm(t.detail.deleteConfirm)) remove.mutate(); }));
    } else if (s === 'SENT' || s === 'NEGOTIATING') {
      primary.push(act('fu', t.today.logFollowUp, () => { setCloseOutcome(''); setSheet('followUp'); }));
      secondary.push(act('rev', t.today.revise, () => navigate(`/quotes/${id}/revise`)));
      menus.push({
        label: t.record.close,
        items: [
          act('won', t.record.won, () => { setCloseOutcome('ACCEPTED'); setSheet('followUp'); }),
          act('lost', t.record.lost, () => { setCloseOutcome('REJECTED'); setSheet('followUp'); }),
        ],
      });
      // BE-13 "Takibi ertele" (D8: no later date exists when the validity ends today, so the item is hidden then).
      if (!q.validUntil || q.validUntil > todayIso()) diger.push(act('post', t.detail.postpone, () => setSheet('postpone')));
      diger.push(copy);
    } else if (s === 'EXPIRED') {
      primary.push(act('cl', t.today.closeLost, () => setSheet('closeLost')));
      secondary.push(act('rev', t.today.revise, () => navigate(`/quotes/${id}/revise`)));
      diger.push(copy);
    } else {
      secondary.push(copy);
    }
  } else if (manager && s === 'DRAFT') {
    secondary.push(act('nq', t.detail.notQuotedAction, () => setSheet('notQuoted')));
    diger.push(copy);
  } else {
    secondary.push(copy);
  }
  const busy = (a) => (a.key === 'dup' && dup.isPending) || (a.key === 'del' && remove.isPending);
  const allOthers = [...secondary, ...menus.flatMap((m) => m.items), ...diger];

  const warnItems = [];
  if (rejectedApproval) warnItems.push({ key: 'rej', text: t.detail.approvalRejected(rejectedApproval.decisionNote), danger: true });
  if (pendingApproval) warnItems.push({ key: 'pend', text: t.detail.approvalPending });
  if (draftBelow && !pendingApproval) {
    warnItems.push({ key: 'below', text: t.detail.belowFloorBanner, action: <Button small onClick={() => setSheet('approval')}>{t.form.approvalSheetTitle}</Button> });
  }
  (q.warnings || []).filter((w) => w.code === 'TRADE_MEASURE' || w.code === 'MELT_COUNTRY_MISSING').forEach((w) => {
    warnItems.push({
      key: `${w.code}-${w.tradeMeasureId || ''}`,
      text: w.code === 'TRADE_MEASURE' ? t.detail.tradeMeasureWarn((q.tradeMeasures || []).find((m) => m.id === w.tradeMeasureId)?.name || '') : t.detail.meltMissing,
    });
  });
  mergeWarnings(extractWarnings(q), saveWarnings).forEach((w) => warnItems.push({ key: `w-${w.message}`, text: w.message }));
  if (q.freightExpired) warnItems.push({ key: 'freight', text: t.common.freightExpired });
  if (q.priceListChanged) warnItems.push({ key: 'plc', text: t.common.priceListChanged });

  const overdue = q.nextFollowUpDate && ['SENT', 'NEGOTIATING'].includes(s) && q.nextFollowUpDate < todayIso();
  const nextStep = (() => {
    if (s === 'SENT' || s === 'NEGOTIATING') {
      if (!q.nextFollowUpDate) return null;
      return overdue
        ? <Signal tone="bad">{`${formatDate(q.nextFollowUpDate)} (${overdueText(q.daysOverdue ?? 1)})`}</Signal>
        : t.stage.nextFollowUp(formatDate(q.nextFollowUpDate));
    }
    if (s === 'DRAFT') return t.stage.nextDraft;
    if (s === 'EXPIRED') return t.stage.nextExpired(formatDate(q.validUntil));
    if (s === 'WON' && q.order) return <StatusDot kind="order" status={q.order.orderStatus} />;
    if (s === 'LOST') return t.stage.nextLost(label('lostReason', q.lostReason));
    return null;
  })();
  const nextNode = overdue ? <>{t.detail.nextFollowUp('')}<Signal tone="bad">{`${formatDate(q.nextFollowUpDate)} (${overdueText(q.daysOverdue ?? 1)})`}</Signal></> : nextStep;

  const left = left_days(q);
  const info = [
    [t.form.incoterm, `${q.incoterm || ''} ${q.namedPlace || ''}`.trim() + (q.freightIncluded ? ` · ${t.common.freightIncluded}` : '')],
    [t.record.freightValid, q.freightValidUntil && formatDate(q.freightValidUntil)],
    [t.quotes.colValidity, q.validUntil && `${formatDate(q.validUntil)}${left ? ` · ${left}` : ''}`],
    [t.quotes.colNextFollowUp, q.nextFollowUpDate && ['SENT', 'NEGOTIATING'].includes(s) && formatDate(q.nextFollowUpDate)],
    [t.detail.payment, q.advancePercent != null ? `${Number(q.advancePercent) === 100 ? t.detail.advanceFull : t.detail.advanceOf(q.advancePercent, label('balanceMethod', q.balanceMethod))}${q.paymentNote ? ` · ${q.paymentNote}` : ''}` : q.paymentNote],
    [t.detail.leadTime, q.leadTimeWeeksMin != null && (q.leadTimeWeeksMax != null && q.leadTimeWeeksMax !== q.leadTimeWeeksMin ? t.detail.weeksRange(q.leadTimeWeeksMin, q.leadTimeWeeksMax) : t.detail.weeks(q.leadTimeWeeksMin))],
    [t.detail.inquiry, q.inquiryReceivedAt && formatDate(q.inquiryReceivedAt)],
    [t.detail.source, q.source && `${label('source', q.source)}${q.sourceDetail ? ` – ${q.sourceDetail}` : ''}`],
    [t.common.note, q.note],
  ];

  const hash = location.hash;
  const tab = hash === '#kalemler' ? 'lines' : hash === '#gecmis' ? 'history' : 'summary';
  const pickTab = (k) => navigate({ hash: k === 'lines' ? '#kalemler' : k === 'history' ? '#gecmis' : '#ozet' }, { replace: true, state: location.state });
  const listUrl = location.state?.from || '/quotes';

  const orderBlock = q.status === 'WON' && q.order && (
    <OrderCard q={q} manager={manager} onSaved={(res) => { setSaveWarnings(extractWarnings(res)); query.refetch(); }} onCancel={() => setSheet('cancelOrder')} onRestore={() => setSheet('restoreOrder')} />
  );
  const country = (q.countryRule?.requiredDocuments?.length > 0 || q.countryRule?.notes || q.tradeMeasures?.length > 0) && (
    <Collapse title={t.detail.country}>
      {q.countryRule?.requiredDocuments?.length > 0 && <ul>{q.countryRule.requiredDocuments.map((d) => <li key={d}>{d}</li>)}</ul>}
      {q.countryRule?.notes && <p>{q.countryRule.notes}</p>}
      {(q.tradeMeasures || []).map((m) => <p key={m.id}>{t.detail.measure(m.name, m.status, m.dutyRate)}</p>)}
    </Collapse>
  );
  const revisions = (q.revisions?.length > 0 || q.relatedTo || q.relatedBy?.length > 0) && (
    <Collapse title={t.detail.revisions}>
      <ul>
        {(q.revisions || []).map((r) => (
          <li key={r.id}><Link to={`/quotes/${r.id}`}>{t.detail.revisionLink(r.revisionNo, label('quoteStatus', r.status))}</Link></li>
        ))}
      </ul>
      {q.relatedTo && <p>{t.detail.relatedTo} <Link to={`/quotes/${q.relatedTo.id}`}>{q.relatedTo.quoteNo}</Link></p>}
      {q.relatedBy?.length > 0 && (
        <p>{t.detail.relatedBy} {q.relatedBy.map((r, i) => (<span key={r.id}>{i > 0 && ', '}<Link to={`/quotes/${r.id}`}>{r.quoteNo}</Link></span>))}</p>
      )}
    </Collapse>
  );
  const phoneLines = q.lines.map((l) => (
    <div className="line" key={l.id}>
      <h3>{lineTitle(l)}</h3>
      {l.specification && <p className="small">{l.specification}{l.zincGsm ? ` · ${t.detail.zinc(l.zincGsm)}` : ''}</p>}
      <dl className="kv-grid">
        <div><dt>{t.detail.qty}</dt><dd className="num">{formatNumber(l.quantity, 3)} {label('unit', l.unit)}</dd></div>
        <div><dt>{t.detail.unitPrice}</dt><dd className="num">{formatNumber(l.unitPrice, 2)} {cur === 'TRY' ? 'TL' : cur}/{label('unit', l.unit)}</dd></div>
        <div><dt>{t.detail.tons}</dt><dd className="num">{l.tonsUnknown ? t.common.tonsUnknown : formatTons(l.estimatedTons, { decimals: 3 })}</dd></div>
        <div><dt>{t.detail.amount}</dt><dd className="num">{formatMoney(l.lineTotal, cur, 2)}</dd></div>
      </dl>
      <div className="computed"><PriceCheck line={l} currency={cur} /></div>
    </div>
  ));

  const header = (
    <div className="qhead">
      <div className="qtitle">
        <h1><Link className="qname" to={`/customers/${q.customer.id}`}>{q.customer.name}</Link></h1>
        <span className="muted">{countryName(q.customer.countryCode)}</span>
      </div>
      {!phone && (
        <div className="qactions">
          {primary.map((a) => <Button key={a.key} variant="primary" onClick={a.onClick} busy={busy(a)}>{a.text}</Button>)}
          {secondary.map((a) => <Button key={a.key} variant="secondary" onClick={a.onClick} busy={busy(a)}>{a.text}</Button>)}
          {menus.map((m) => <MenuButton key={m.label} label={m.label} items={m.items} small={false} />)}
          {diger.length > 0 && <MenuButton label={t.record.more} items={diger.map((a) => ({ ...a, label: a.text }))} small={false} />}
        </div>
      )}
    </div>
  );

  return (
    <div id="v-quote" className="qrec">
      <p className="back"><Link className="btn ghost sm" to={listUrl}>{t.record.back(t.titles.quotes)}</Link></p>
      {header}
      <div className="meta-line">
        <span>{formatQuoteNo(q.quoteNo, q.revisionNo)}</span>
        <span>{t.detail.owner}: {q.owner.fullName}{q.owner.active === false ? ` ${t.common.inactiveSuffix}` : ''}</span>
        {q.sentAt ? <span>{t.detail.sentAt(formatDate(q.sentAt))}</span> : q.createdAt && s === 'DRAFT' && <span>{t.record.created(formatDate(q.createdAt))}</span>}
      </div>

      <div className="qnums">
        <div><div className="l">{t.detail.kpiTotal}</div><div className="v">{formatMoney(q.quoteTotal, cur, 2)}</div>{cur === 'TRY' && <div className="d">{t.common.kdvExcluded}</div>}</div>
        <div><div className="l">{t.detail.kpiTons}</div><div className="v">{formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</div>{q.tonsIncomplete && <div className="d">{t.common.tonsIncomplete}</div>}</div>
        <div><div className="l">{t.detail.kpiContainers}</div><div className="v">{formatContainers(q.containerEstimate, q.tonsIncomplete)}</div></div>
        {s === 'WON' && q.wonTotal != null && (
          <div><div className="l">{t.record.won12}</div><div className="v">{formatMoney(q.wonTotal, cur, 2)}</div><div className="d">{formatTons(q.wonTotalTons, { incomplete: q.wonTonsIncomplete })}</div></div>
        )}
      </div>

      <div className="qstage">
        <StageBar status={s} compact={phone} revisions={q.revisions} />
        {nextNode && <p className="qnext">{nextNode}</p>}
      </div>
      <WarningsLine items={warnItems} />
      <ErrorBanner error={dup.error || remove.error} />

      {phone ? (
        <>
          <div className="qtabs" role="tablist" aria-label={t.record.tabsLabel}>
            {[['summary', t.record.tabs.summary], ['lines', t.record.tabs.lines(q.lines.length)], ['history', t.record.tabs.history]].map(([k, text]) => (
              <button key={k} type="button" role="tab" aria-selected={tab === k} className="vtab" onClick={() => pickTab(k)}>{text}</button>
            ))}
          </div>
          {tab === 'summary' && (
            <>
              <InfoList rows={info} />
              <Result q={q} cur={cur} />
              {orderBlock}
              <RelatedColumn q={q} manager={manager} />
              {country}
            </>
          )}
          {tab === 'lines' && (
            <>
              {phoneLines}
              <p className="num"><strong>{t.record.totalRow}: {formatMoney(q.quoteTotal, cur, 2)} · {formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</strong></p>
            </>
          )}
          {tab === 'history' && (
            <>
              <Timeline q={q} />
              {revisions}
            </>
          )}
          <div className="sticky-act">
            {primary.map((a) => <Button key={a.key} variant="primary" onClick={a.onClick} busy={busy(a)}>{a.text}</Button>)}
            {allOthers.length > 0 && <Button onClick={() => setMoreSheet(true)}>{t.record.more}</Button>}
          </div>
        </>
      ) : (
        <div className="qcols">
          <aside className="qinfo" aria-label={t.record.info}>
            <h2>{t.record.info}</h2>
            <InfoList rows={info} />
          </aside>
          <main className="qmain">
            <section className="card first">
              <div className="card-h"><h2>{t.detail.lines}</h2></div>
              <LinesTable q={q} />
            </section>
            {orderBlock}
            <Result q={q} cur={cur} />
            <Card title={t.detail.history}><Timeline q={q} /></Card>
          </main>
          <aside className="qright">
            <RelatedColumn q={q} manager={manager} />
            {revisions}
            {country}
          </aside>
        </div>
      )}

      {moreSheet && (
        <Sheet title={t.record.moreActions} onClose={() => setMoreSheet(false)}>
          {allOthers.map((a) => (
            <button key={a.key} type="button" className="menu-item sheet-row" onClick={() => { setMoreSheet(false); a.onClick(); }}>{a.text}</button>
          ))}
        </Sheet>
      )}
      {sheet === 'followUp' && <FollowUpSheet quoteId={id} initialOutcome={closeOutcome} onClose={() => setSheet(null)} onDone={done} />}
      {sheet === 'postpone' && <PostponeSheet quote={q} onClose={() => setSheet(null)} onDone={done} />}
      {sheet === 'closeLost' && <FollowUpSheet quoteId={id} mode="closeLost" onClose={() => setSheet(null)} onDone={done} />}
      {sheet === 'send' && <SendSheet q={q} onClose={() => setSheet(null)} onDone={(res) => { invalidateQuoteData(qc, id); done(res, t.detail.sent); }} onApproval={() => setSheet('approval')} />}
      {sheet === 'notQuoted' && <NotQuotedSheet q={q} onClose={() => setSheet(null)} onDone={(res) => { invalidateQuoteData(qc, id); done(res, t.detail.notQuotedDone); }} />}
      {sheet === 'restoreOrder' && <RestoreOrderSheet q={q} onClose={() => setSheet(null)} onDone={(res) => { invalidateQuoteData(qc, id); done(res, t.detail.restoreDone); }} />}
      {sheet === 'cancelOrder' && <CancelOrderSheet q={q} onClose={() => setSheet(null)} onDone={(res) => { invalidateQuoteData(qc, id); done(res, t.detail.cancelOrderDone); }} />}
      {sheet === 'approval' && (
        <ApprovalRequestSheet
          quoteId={id}
          currency={cur}
          lines={q.lines}
          lineNos={q.lines.filter((l) => l.belowFloor).map((l) => l.lineNo)}
          onClose={() => setSheet(null)}
          onDone={() => { setSheet(null); toast(t.form.approvalSent); query.refetch(); approvals.refetch(); }}
        />
      )}
    </div>
  );
}

/** "3 gün kaldı" for the validity line; the quote detail has no daysLeft for live quotes, so nothing is guessed. */
function left_days(q) {
  if (!q.validUntil || !['SENT', 'NEGOTIATING', 'EXPIRED'].includes(q.status)) return '';
  return daysLeftText(q.daysLeft ?? (q.status === 'EXPIRED' ? -1 : null));
}

function Result({ q, cur }) {
  if (q.status === 'WON') {
    return (
      <Card title={t.detail.result}>
        <p>{t.detail.wonResult(formatDate(q.wonAt), formatMoney(q.wonTotal, cur, 2), formatTons(q.wonTotalTons, { incomplete: q.wonTonsIncomplete }))}</p>
        {q.orderReference && <p>{t.detail.orderRef}: {q.orderReference}</p>}
      </Card>
    );
  }
  if (q.status === 'LOST') {
    return (
      <Card title={t.detail.result}>
        <p>{t.detail.lostResult(formatDate(q.missedAt), label('lostReason', q.lostReason))}</p>
        {q.lostNote && <p>{q.lostNote}</p>}
        {(q.competitorOrigin || q.competitorPrice) && (
          <p>{t.detail.competitor(label('competitorOrigin', q.competitorOrigin), q.competitorPrice ? formatPricePerTon(q.competitorPrice, cur) : '')}</p>
        )}
      </Card>
    );
  }
  if (q.status === 'NOT_QUOTED') {
    return (
      <Card title={t.detail.result}>
        <p>{t.detail.notQuoted(label('notQuotedReason', q.notQuotedReason))}</p>
        {q.notQuotedNote && <p>{q.notQuotedNote}</p>}
      </Card>
    );
  }
  return null;
}

function OrderCard({ q, onSaved, onCancel, onRestore }) {
  const o = q.order;
  const location = useLocation();
  // Bugün links to `/quotes/{id}#siparis`: bring the order card into view.
  useEffect(() => {
    if (location.hash === '#siparis') document.getElementById('siparis')?.scrollIntoView?.({ block: 'start' });
  }, [location.hash]);
  const qc = useQueryClient();
  const toast = useToast();
  const [f, setF] = useState({ piNo: o.piNo || '', piDate: o.piDate || '', advanceReceivedAt: o.advanceReceivedAt || '', lcReceivedAt: o.lcReceivedAt || '' });
  // Date fields report unreadable or out-of-range text; the save is blocked until they are fixed.
  const [dateErr, setDateErr] = useState({});
  const [tried, setTried] = useState(false);
  const onDateError = useCallback((name, e) => setDateErr((s) => (s[name] === e || (!s[name] && !e) ? s : { ...s, [name]: e })), []);
  const m = useMutation({
    mutationFn: () => {
      setTried(true);
      if (Object.values(dateErr).some(Boolean)) throw Object.assign(new Error(t.dates.checkFields), { handled: true });
      // Only changed fields are sent.
      const body = {};
      for (const k of Object.keys(f)) if (f[k] !== (o[k] || '')) body[k] = f[k];
      return patch(`/quotes/${q.id}/order`, body);
    },
    onSuccess: (res) => { invalidateQuoteData(qc, q.id); toast(t.detail.orderSaved); onSaved(res); },
  });
  const cancelled = o.orderStatus === 'CANCELLED';
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const setDate = (k) => (iso) => setF((s) => ({ ...s, [k]: iso }));
  return (
    <Card anchor="siparis" title={t.detail.order} actions={<StatusDot kind="order" status={o.orderStatus} />}>
      {cancelled ? (
        <>
          <p>{t.detail.cancelledAt(formatDate(o.cancelledAt), label('cancelReason', o.cancelReason))}{o.cancelNote ? ` – ${o.cancelNote}` : ''}</p>
          {o.cancelReason === 'AUTO_CLOSED' && (
            <div className="row-btns">
              <Button onClick={onRestore}>{t.detail.restoreOrder}</Button>
            </div>
          )}
        </>
      ) : (
        <form onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
          <ErrorBanner error={m.error?.handled ? null : m.error} onRefresh={() => onSaved()} />
          {o.autoCloseOn && <Banner tone="warning" role="status">{t.detail.autoCloseNotice(formatDate(o.autoCloseOn))}</Banner>}
          {tried && Object.values(dateErr).some(Boolean) && <Banner tone="error">{t.dates.checkFields}</Banner>}
          <div className="grid2">
            <Field label={t.detail.piNo} render={(p) => <TextInput {...p} maxLength={50} value={f.piNo} onChange={set('piNo')} />} />
            <DateField label={t.detail.piDate} name="piDate" value={f.piDate} onChange={setDate('piDate')} bounds={boundsFor('piDate', { inquiryReceivedAt: q.inquiryReceivedAt })} onErrorChange={onDateError} />
            {o.advanceRequired && (
              <DateField label={t.detail.advanceReceived} name="advanceReceivedAt" value={f.advanceReceivedAt} onChange={setDate('advanceReceivedAt')} bounds={boundsFor('advanceReceivedAt')} onErrorChange={onDateError} />
            )}
            {o.lcRequired && (
              <DateField label={t.detail.lcReceived} name="lcReceivedAt" value={f.lcReceivedAt} onChange={setDate('lcReceivedAt')} bounds={boundsFor('lcReceivedAt')} onErrorChange={onDateError} />
            )}
          </div>
          <div className="row-btns">
            <Button type="submit" variant="primary" busy={m.isPending}>{t.detail.saveOrder}</Button>
            <Button variant="danger" onClick={onCancel}>{t.detail.cancelOrder}</Button>
          </div>
          <p className="small">{t.detail.orderHint}</p>
        </form>
      )}
    </Card>
  );
}

/** Undo an automatic close (owner or manager): the note is required. */
function RestoreOrderSheet({ q, onClose, onDone }) {
  const [note, setNote] = useState('');
  const [err, setErr] = useState('');
  const m = useMutation({ mutationFn: () => post(`/quotes/${q.id}/order/restore`, { note: note.trim() }), onSuccess: onDone });
  const submit = () => {
    if (!note.trim()) {
      setErr(t.common.fieldCheck);
      return;
    }
    setErr('');
    m.mutate();
  };
  return (
    <Sheet title={t.detail.restoreOrder} onClose={onClose} dirty={!!note} footer={<SheetFooter onCancel={onClose} busy={m.isPending} onSubmit={submit} submitLabel={t.detail.restoreOrder} />}>
      <ErrorBanner error={m.error} />
      <p className="small">{t.detail.restoreHint}</p>
      <Field label={t.detail.restoreNote} error={err} render={(p) => <TextInput {...p} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} error={err} />} />
    </Sheet>
  );
}

function SendSheet({ q, onClose, onDone, onApproval }) {
  const defaults = useQuoteDefaults();
  const [sentAt, setSentAt] = useState(todayIso());
  const [days, setDays] = useState('');
  const [next, setNext] = useState('');
  const [dateErr, setDateErr] = useState({});
  const onDateError = useCallback((name, e) => setDateErr((s) => (s[name] === e || (!s[name] && !e) ? s : { ...s, [name]: e })), []);
  const m = useMutation({
    mutationFn: () => post(`/quotes/${q.id}/send`, { sentAt, validityDays: days ? Number(days) : defaults.data?.defaultValidityDays, nextFollowUpDate: next || undefined }),
    onSuccess: onDone,
  });
  const needsApproval = m.error?.code === 'PRICE_APPROVAL_REQUIRED';
  return (
    <Sheet title={t.detail.sendSheetTitle} onClose={onClose} footer={<SheetFooter onCancel={onClose} busy={m.isPending} onSubmit={() => { if (!Object.values(dateErr).some(Boolean)) m.mutate(); }} />}>
      <ErrorBanner error={m.error} />
      {needsApproval && <Button onClick={onApproval}>{t.form.approvalSheetTitle}</Button>}
      {/* Same sentAt bounds as the quote form (Q58): back-dating window and the inquiry date. */}
      <DateField label={t.form.sentAt} name="sentAt" value={sentAt} onChange={setSentAt} bounds={boundsFor('sentAt', { backdateDays: backdateDaysFrom(defaults.data), inquiryReceivedAt: q.inquiryReceivedAt })} onErrorChange={onDateError} />
      <Field label={t.form.validityDays} render={(p) => <TextInput {...p} inputMode="numeric" placeholder={defaults.data ? String(defaults.data.defaultValidityDays) : ''} value={days} onChange={(e) => setDays(e.target.value)} />} />
      <DateField label={t.form.nextFollowUp} name="nextFollowUpDate" optional hint={defaults.data ? t.form.nextFollowUpHint(defaults.data.followUpBusinessDays) : undefined} value={next} onChange={setNext} bounds={boundsFor('nextFollowUpDate')} onErrorChange={onDateError} />
    </Sheet>
  );
}

function NotQuotedSheet({ q, onClose, onDone }) {
  const [reason, setReason] = useState('');
  const [note, setNote] = useState('');
  const [err, setErr] = useState({});
  const m = useMutation({ mutationFn: () => post(`/quotes/${q.id}/not-quoted`, { reason, note: note.trim() || undefined }), onSuccess: onDone });
  const submit = () => {
    const e = {};
    if (!reason) e.reason = t.followUp.selectReason;
    if (reason === 'OTHER' && !note.trim()) e.note = t.common.fieldCheck;
    setErr(e);
    if (!Object.keys(e).length) m.mutate();
  };
  return (
    <Sheet title={t.detail.notQuotedAction} onClose={onClose} dirty={!!(reason || note)} footer={<SheetFooter onCancel={onClose} busy={m.isPending} onSubmit={submit} />}>
      <ErrorBanner error={m.error} />
      <Field label={t.detail.notQuotedReasonLabel} error={err.reason} render={(p) => <Select {...p} options={opts('notQuotedReason')} value={reason} onChange={setReason} placeholder={t.followUp.pick} />} />
      <Field label={t.followUp.lostNote} error={err.note} render={(p) => <TextInput {...p} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />} />
    </Sheet>
  );
}

function CancelOrderSheet({ q, onClose, onDone }) {
  const [reason, setReason] = useState('');
  const [note, setNote] = useState('');
  const [err, setErr] = useState({});
  const m = useMutation({ mutationFn: () => post(`/quotes/${q.id}/order/cancel`, { reason, note: note.trim() || undefined }), onSuccess: onDone });
  const submit = () => {
    const e = {};
    if (!reason) e.reason = t.followUp.selectReason;
    if (reason === 'OTHER' && !note.trim()) e.note = t.common.fieldCheck;
    setErr(e);
    if (!Object.keys(e).length) m.mutate();
  };
  return (
    <Sheet title={t.detail.cancelOrder} onClose={onClose} dirty={!!(reason || note)} footer={<SheetFooter onCancel={onClose} busy={m.isPending} onSubmit={submit} />}>
      <ErrorBanner error={m.error} />
      <Field label={t.detail.cancelReason} error={err.reason} render={(p) => <Select {...p} options={opts('cancelReason').filter((o) => o.value !== 'AUTO_CLOSED')} value={reason} onChange={setReason} placeholder={t.followUp.pick} />} />
      <Field label={t.detail.cancelNote} error={err.note} render={(p) => <TextInput {...p} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />} />
    </Sheet>
  );
}

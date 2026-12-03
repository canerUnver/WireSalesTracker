import { useCallback, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { get, post } from '../lib/api.js';
import { enums, label, t } from '../i18n/tr.js';
import { formatMoney, formatTons, shiftDate, todayIso, formatDate } from '../lib/format.js';
import { boundsFor } from '../lib/dateRules.js';
import { DateField } from './DateField.jsx';
import { Sheet, SheetFooter } from './Sheet.jsx';
import { Button, ChipGroup, ErrorBanner, ErrorState, Field, Loading, Select, TextInput } from './ui.jsx';

const LAST_CHANNEL_KEY = 'app.lastChannel';
const NEXT_DATE_OUTCOMES = ['NO_RESPONSE', 'CUSTOMER_CONSIDERING', 'COUNTER_OFFER', 'QUESTIONS'];
const COMPETITOR_REASONS = ['PRICE', 'COMPETITOR'];
const opts = (group) => Object.entries(enums[group]).map(([value, text]) => ({ value, label: text }));

/** Invalidate everything a quote change can touch. */
export function invalidateQuoteData(qc, id) {
  ['follow-ups', 'focus', 'quotes', 'badges', 'awaiting', 'approvals'].forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  if (id) qc.invalidateQueries({ queryKey: ['quote', id] });
}

/**
 * S7. Log a follow-up, or close an EXPIRED quote as lost (mode "closeLost"), in one sheet.
 * Fetches the quote detail for its lines (target prices, won quantities).
 * `queue` (Bugün, spec 4.3): { k, total, savedName, onSkip, onFinish } turns the sheet into one step of a work-through queue.
 * @param {{quoteId: string, mode?: 'followUp'|'closeLost', queue?: object, onClose: () => void, onDone: (detail: object, message: string) => void}} props
 */
export default function FollowUpSheet({ quoteId, mode = 'followUp', initialOutcome = '', queue, onClose, onDone }) {
  const qc = useQueryClient();
  const detail = useQuery({ queryKey: ['quote', quoteId], queryFn: () => get(`/quotes/${quoteId}`) });
  const closeLost = mode === 'closeLost';
  const [channel, setChannel] = useState(() => localStorage.getItem(LAST_CHANNEL_KEY) || '');
  const [outcome, setOutcome] = useState(initialOutcome);
  const [note, setNote] = useState('');
  const [next, setNext] = useState('');
  const [targets, setTargets] = useState({});
  const [wonQty, setWonQty] = useState({});
  const [finals, setFinals] = useState({});
  const [orderReference, setOrderReference] = useState('');
  const [lostReason, setLostReason] = useState(closeLost ? 'NO_RESPONSE' : '');
  const [lostNote, setLostNote] = useState('');
  const [origin, setOrigin] = useState('');
  const [compPrice, setCompPrice] = useState('');
  const [measureId, setMeasureId] = useState('');
  const [errors, setErrors] = useState({});
  const [dateErr, setDateErr] = useState({});
  const onDateError = useCallback((name, e) => setDateErr((s) => (s[name] === e || (!s[name] && !e) ? s : { ...s, [name]: e })), []);
  const measures = useQuery({
    queryKey: ['trade-measures-active'],
    queryFn: () => get('/trade-measures', { active: true }),
    enabled: lostReason === 'TRADE_MEASURE',
  });

  const q = detail.data;
  const accepted = outcome === 'ACCEPTED';
  const rejected = outcome === 'REJECTED';
  const showLost = closeLost || rejected;
  const needsNext = !closeLost && NEXT_DATE_OUTCOMES.includes(outcome);
  const today = todayIso();

  const mutation = useMutation({
    mutationFn: (body) => post(closeLost ? `/quotes/${quoteId}/close-lost` : `/quotes/${quoteId}/follow-ups`, body),
    onSuccess: (res) => {
      invalidateQuoteData(qc, quoteId);
      let msg = t.followUp.saved;
      if (closeLost || rejected) msg = t.followUp.lost;
      else if (accepted) msg = t.followUp.won;
      else if (res?.nextFollowUpDate) msg = t.followUp.savedNext(formatDate(res.nextFollowUpDate));
      onDone(res, msg);
    },
  });

  const chooseReason = (v) => {
    setLostReason(v);
    // Competitor fields only belong to Fiyat / Rakip and are cleared when the reason changes.
    setOrigin('');
    setCompPrice('');
    setMeasureId('');
  };

  const quickDates = () => {
    const base = [
      { label: t.followUp.chipTomorrow, date: shiftDate(today, 1) },
      { label: t.followUp.chip3, date: shiftDate(today, 3) },
      { label: t.followUp.chipWeek, date: shiftDate(today, 7) },
    ];
    const vu = q?.validUntil;
    const out = [];
    for (const c of base) {
      // A chip after the validity end is replaced by "Geçerlilik sonu (date)" (shown once).
      if (vu && c.date > vu) {
        if (!out.some((x) => x.date === vu)) out.push({ label: t.followUp.chipValidity(formatDate(vu)), date: vu });
      } else out.push(c);
    }
    return out.map((c) => ({ value: c.date, label: c.label }));
  };

  const submit = (e) => {
    e?.preventDefault();
    const errs = {};
    if (!closeLost && !channel) errs.channel = t.followUp.selectChannel;
    if (!closeLost && !outcome) errs.outcome = t.followUp.selectOutcome;
    if (needsNext && !next) errs.next = t.followUp.selectDate;
    if (needsNext && dateErr.next) errs.next = dateErr.next.message;
    if (rejected && !lostReason) errs.lostReason = t.followUp.selectReason;
    if (showLost && lostReason === 'OTHER' && !lostNote.trim()) errs.lostNote = t.common.fieldCheck;
    setErrors(errs);
    if (Object.keys(errs).length) return;

    const lostFields = showLost
      ? {
          lostReason: lostReason || undefined,
          lostNote: lostNote.trim() || undefined,
          competitorOrigin: COMPETITOR_REASONS.includes(lostReason) && origin ? origin : undefined,
          competitorPrice: COMPETITOR_REASONS.includes(lostReason) && compPrice ? compPrice : undefined,
          tradeMeasureId: lostReason === 'TRADE_MEASURE' && measureId ? measureId : undefined,
        }
      : {};
    let body;
    if (closeLost) {
      body = { ...lostFields, note: note.trim() || undefined };
    } else {
      localStorage.setItem(LAST_CHANNEL_KEY, channel);
      body = { channel, outcome, note: note.trim() || undefined, ...lostFields };
      if (needsNext) body.nextFollowUpDate = next;
      if (outcome === 'COUNTER_OFFER') {
        const list = (q?.lines || []).filter((l) => targets[l.id]).map((l) => ({ quoteLineId: l.id, targetPrice: targets[l.id] }));
        if (list.length) body.targetPrices = list;
      }
      if (accepted) {
        // Only changed lines are sent (comparison of what the user typed with the quoted quantity).
        const wq = (q?.lines || [])
          .filter((l) => wonQty[l.id] !== undefined && wonQty[l.id] !== '' && Number(wonQty[l.id]) !== Number(l.quantity))
          .map((l) => ({ quoteLineId: l.id, wonQuantity: wonQty[l.id] }));
        if (wq.length) body.wonQuantities = wq;
        const fp = (q?.lines || []).filter((l) => finals[l.id]).map((l) => ({ quoteLineId: l.id, finalUnitPrice: finals[l.id] }));
        if (fp.length) body.finalUnitPrices = fp;
        if (orderReference.trim()) body.orderReference = orderReference.trim();
      }
    }
    mutation.mutate(body);
  };

  const baseTitle = closeLost ? t.followUp.closeLostTitle(q?.customer?.name || '') : t.followUp.title(q?.customer?.name || '');
  const title = queue ? t.queue.title(q?.customer?.name || '', queue.k, queue.total) : baseTitle;
  const dirty = !!(note || outcome || next || lostNote);

  return (
    <Sheet
      title={title}
      onClose={onClose}
      dirty={dirty}
      footer={queue ? (
        <>
          <Button variant="ghost" onClick={queue.onFinish}>{t.queue.finish}</Button>
          <Button onClick={queue.onSkip}>{t.queue.skip}</Button>
          <Button variant="primary" busy={mutation.isPending} disabled={!q} onClick={submit}>{t.common.save}</Button>
        </>
      ) : <SheetFooter onCancel={onClose} busy={mutation.isPending} onSubmit={submit} disabled={!q} />}
    >
      {queue?.savedName && <div className="queue-saved" role="status">{t.queue.saved(queue.savedName)}</div>}
      {detail.isPending && <Loading rows={4} />}
      {detail.isError && <ErrorState error={detail.error} onRetry={() => detail.refetch()} />}
      {q && (
        <form onSubmit={submit} noValidate>
          <p className="small">
            {formatMoney(q.quoteTotal, q.currency)} · {formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}
          </p>
          <ErrorBanner error={mutation.error} onRefresh={() => { detail.refetch(); mutation.reset(); }} />

          {!closeLost && (
            <>
              <Field label={t.followUp.channel} error={errors.channel}>
                <ChipGroup ariaLabel={t.followUp.channel} options={opts('channel')} value={channel} onChange={setChannel} />
              </Field>
              <Field label={t.followUp.outcome} error={errors.outcome}>
                <ChipGroup
                  big
                  ariaLabel={t.followUp.outcome}
                  value={outcome}
                  onChange={setOutcome}
                  options={opts('outcome').map((o) => ({ ...o, tone: o.value === 'ACCEPTED' ? 'won' : o.value === 'REJECTED' ? 'lost' : '' }))}
                />
              </Field>
            </>
          )}

          <Field label={t.followUp.note} render={(p) => (
            <textarea {...p} className="in" maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
          )} />

          {needsNext && (
            <DateField
              label={t.followUp.next}
              name="next"
              required
              error={errors.next}
              quickChips={quickDates()}
              value={next}
              onChange={setNext}
              bounds={boundsFor('nextFollowUpDate', { validUntil: q.validUntil })}
              onErrorChange={onDateError}
            />
          )}

          {outcome === 'COUNTER_OFFER' &&
            q.lines.map((l) => (
              <Field key={l.id} label={`${t.followUp.lineLabel(l.lineNo)} – ${t.followUp.targetPrice(q.currency === 'TRY' ? 'TL' : q.currency, label('unit', l.unit))}`} render={(p) => (
                <TextInput {...p} inputMode="decimal" value={targets[l.id] || ''} onChange={(e) => setTargets({ ...targets, [l.id]: e.target.value })} />
              )} />
            ))}

          {accepted && (
            <>
              {q.lines.map((l) => (
                <div key={l.id} className="grid2">
                  <Field label={`${t.followUp.lineLabel(l.lineNo)} – ${t.followUp.wonQty} (${label('unit', l.unit)})`} hint={t.followUp.wonQtyHint} render={(p) => (
                    <TextInput {...p} inputMode="decimal" value={wonQty[l.id] ?? l.quantity} onChange={(e) => setWonQty({ ...wonQty, [l.id]: e.target.value })} />
                  )} />
                  <Field label={`${t.followUp.lineLabel(l.lineNo)} – ${t.followUp.finalPrice}`} hint={t.followUp.finalPriceHint} render={(p) => (
                    <TextInput {...p} inputMode="decimal" value={finals[l.id] || ''} onChange={(e) => setFinals({ ...finals, [l.id]: e.target.value })} />
                  )} />
                </div>
              ))}
              <Field label={t.followUp.orderReference} render={(p) => (
                <TextInput {...p} maxLength={50} value={orderReference} onChange={(e) => setOrderReference(e.target.value)} />
              )} />
            </>
          )}

          {showLost && (
            <>
              <Field label={t.followUp.lostReason} error={errors.lostReason} render={(p) => (
                <Select {...p} options={opts('lostReason').filter((o) => o.value !== 'NO_REASON_YET')} value={lostReason} onChange={chooseReason} placeholder={t.followUp.pick} />
              )} />
              <Field label={t.followUp.lostNote} error={errors.lostNote} render={(p) => (
                <TextInput {...p} maxLength={500} value={lostNote} onChange={(e) => setLostNote(e.target.value)} error={errors.lostNote} />
              )} />
              {COMPETITOR_REASONS.includes(lostReason) && (
                <div className="grid2">
                  <Field label={t.followUp.competitorOrigin} render={(p) => (
                    <Select {...p} options={opts('competitorOrigin')} value={origin} onChange={setOrigin} placeholder={t.followUp.pick} />
                  )} />
                  <Field label={t.followUp.competitorPrice(q.currency === 'TRY' ? 'TL' : q.currency)} render={(p) => (
                    <TextInput {...p} inputMode="decimal" value={compPrice} onChange={(e) => setCompPrice(e.target.value)} />
                  )} />
                </div>
              )}
              {lostReason === 'TRADE_MEASURE' && (
                <Field label={t.followUp.tradeMeasure} render={(p) => (
                  <Select
                    {...p}
                    options={(measures.data || []).map((m) => ({ value: m.id, label: m.name }))}
                    value={measureId}
                    onChange={setMeasureId}
                    placeholder={t.followUp.pick}
                  />
                )} />
              )}
            </>
          )}
        </form>
      )}
    </Sheet>
  );
}

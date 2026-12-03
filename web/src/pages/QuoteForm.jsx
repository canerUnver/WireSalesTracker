import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { get, post, put } from '../lib/api.js';
import { describeError, parseFieldKey } from '../lib/errors.js';
import { clearDraft, loadDraft, useBeforeUnload, useDraftPersistence, useQuoteDefaults } from '../lib/hooks.js';
import { enums, label, t } from '../i18n/tr.js';
import { formatContainers, formatDate, formatMoney, formatPct, formatPricePerTon, formatTons, instantToIsoDate, todayIso } from '../lib/format.js';
import { backdateDaysFrom, boundsFor } from '../lib/dateRules.js';
import { extractWarnings } from '../lib/warnings.js';
import { quoteDetailSchema, parse } from '../lib/schemas.js';
import { Badge, Banner, Button, Card, Checkbox, ChipGroup, ErrorBanner, ErrorState, Field, Loading, PageHeader, Select, TextInput, WarningsNote, useToast } from '../components/ui.jsx';
import { DateField } from '../components/DateField.jsx';
import CustomerPicker from '../components/CustomerPicker.jsx';
import PriceHistory from '../components/PriceHistory.jsx';
import ApprovalRequestSheet from '../components/ApprovalRequestSheet.jsx';
import { invalidateQuoteData } from '../components/FollowUpSheet.jsx';

const INCOTERMS = ['EXW', 'FCA', 'FOB', 'CFR', 'CIF', 'CPT', 'CIP', 'DAP', 'DPU', 'DDP'];
// Terms where the seller pays freight. The backend decides `freightIncluded` after save; this list only decides which
// field is shown while typing (spec S5: CIF shows the freight validity date, FOB hides it).
const FREIGHT_TERMS = ['CFR', 'CIF', 'CPT', 'CIP', 'DAP', 'DPU', 'DDP'];
const MESH = ['WELDED_MESH_PANEL', 'WELDED_FENCE_ROLL'];
const WEIGHT_UNITS = ['ROLL', 'PIECE', 'M2'];
const opts = (group) => Object.entries(enums[group]).map(([value, text]) => ({ value, label: text }));

let keySeq = 0;
const newLine = (from) => ({
  key: `l${++keySeq}`,
  productCategory: from?.productCategory || 'GALVANIZED_WIRE',
  coating: from?.coating || '',
  diameterMm: '',
  zincGsm: '',
  aperture: '',
  panelOrRollSize: '',
  specification: '',
  unit: from?.unit || 'TON',
  quantity: '',
  unitPrice: '',
  unitWeightKg: '',
  meltCountry: '',
  showOther: false,
});

const dec = (s) => {
  const v = String(s ?? '').trim().replace(',', '.');
  return v === '' ? undefined : v;
};
const int = (s) => {
  const v = String(s ?? '').trim();
  return v === '' ? undefined : Number(v);
};
const str = (s) => {
  const v = String(s ?? '').trim();
  return v === '' ? undefined : v;
};

function lineFromDetail(l) {
  return {
    key: `l${++keySeq}`,
    productCategory: l.productCategory,
    coating: l.coating || '',
    diameterMm: l.diameterMm ?? '',
    zincGsm: l.zincGsm ?? '',
    aperture: l.aperture ?? '',
    panelOrRollSize: l.panelOrRollSize ?? '',
    specification: l.specification ?? '',
    unit: l.unit,
    quantity: l.quantity ?? '',
    unitPrice: l.unitPrice ?? '',
    unitWeightKg: l.unitWeightKg ?? '',
    meltCountry: l.meltCountry ?? '',
    showOther: !!l.meltCountry,
  };
}

function formFromDetail(q, mode) {
  return {
    customer: q.customer,
    currency: q.currency || '',
    incoterm: q.incoterm || '',
    namedPlace: q.namedPlace || '',
    freightValidUntil: q.freightValidUntil || '',
    advancePercent: q.advancePercent ?? '',
    balanceMethod: q.balanceMethod || '',
    paymentNote: q.paymentNote || '',
    leadMin: q.leadTimeWeeksMin ?? '',
    leadMax: q.leadTimeWeeksMax ?? '',
    note: q.note || '',
    inquiryReceivedAt: q.inquiryReceivedAt || todayIso(),
    source: q.source || '',
    sourceDetail: q.sourceDetail || '',
    relatedQuoteNo: q.relatedQuoteNo || '',
    lines: q.lines.map(lineFromDetail),
    sentAt: mode === 'revise' ? todayIso() : q.sentAt || todayIso(),
    validityDays: '',
    nextFollowUpDate: '',
  };
}

const emptyForm = () => ({
  customer: null,
  currency: '',
  incoterm: '',
  namedPlace: '',
  freightValidUntil: '',
  advancePercent: '',
  balanceMethod: '',
  paymentNote: '',
  leadMin: '',
  leadMax: '',
  note: '',
  inquiryReceivedAt: todayIso(),
  source: '',
  sourceDetail: '',
  relatedQuoteNo: '',
  lines: [newLine()],
  sentAt: todayIso(),
  validityDays: '',
  nextFollowUpDate: '',
});

function lineBody(l) {
  const mesh = MESH.includes(l.productCategory);
  return {
    productCategory: l.productCategory,
    coating: l.coating || undefined,
    diameterMm: dec(l.diameterMm),
    zincGsm: ['GALVANIZED', 'PVC'].includes(l.coating) ? int(l.zincGsm) : undefined,
    aperture: mesh ? str(l.aperture) : undefined,
    panelOrRollSize: mesh ? str(l.panelOrRollSize) : undefined,
    specification: str(l.specification),
    unit: l.unit,
    quantity: dec(l.quantity),
    unitPrice: dec(l.unitPrice),
    unitWeightKg: WEIGHT_UNITS.includes(l.unit) ? dec(l.unitWeightKg) : undefined,
    meltCountry: str(l.meltCountry)?.toUpperCase(),
  };
}

/** Request body for create / update / revise. Nothing is calculated here; numbers are only normalised (comma -> dot). */
export function buildQuoteBody(f, { version, mode } = {}) {
  const freight = FREIGHT_TERMS.includes(f.incoterm);
  const full = Number(f.advancePercent) === 100;
  const common = {
    currency: f.currency || undefined,
    incoterm: f.incoterm || undefined,
    namedPlace: str(f.namedPlace),
    freightValidUntil: freight ? str(f.freightValidUntil) : undefined,
    advancePercent: int(f.advancePercent),
    balanceMethod: full ? undefined : f.balanceMethod || undefined,
    paymentNote: str(f.paymentNote),
    leadTimeWeeksMin: int(f.leadMin),
    leadTimeWeeksMax: int(f.leadMax),
    note: str(f.note),
    relatedQuoteNo: str(f.relatedQuoteNo),
    lines: f.lines.map(lineBody),
  };
  if (mode === 'revise') {
    return { ...common, sentAt: f.sentAt || undefined, validityDays: int(f.validityDays), nextFollowUpDate: str(f.nextFollowUpDate) };
  }
  return {
    ...common,
    customerId: f.customer?.id,
    inquiryReceivedAt: str(f.inquiryReceivedAt),
    source: f.source || undefined,
    sourceDetail: f.source ? str(f.sourceDetail) : undefined,
    version,
  };
}

/** S5 / S8 loader: /quotes/new, /quotes/:id/edit, /quotes/:id/revise. */
export default function QuoteFormPage({ mode }) {
  const { id } = useParams();
  const navigate = useNavigate();
  const quote = useQuery({
    queryKey: ['quote', id],
    queryFn: async () => parse(quoteDetailSchema, await get(`/quotes/${id}`)),
    enabled: mode !== 'new',
  });
  if (mode !== 'new') {
    if (quote.isPending) return <Loading rows={6} />;
    if (quote.isError) return <ErrorState error={quote.error} onRetry={() => quote.refetch()} onBack={() => navigate('/quotes')} />;
  }
  return <QuoteFormInner mode={mode} source={quote.data} />;
}

function QuoteFormInner({ mode, source }) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const [search] = useSearchParams();
  const routeKey = mode === 'new' ? 'new' : `${mode}:${source.id}`;
  const defaults = useQuoteDefaults();
  const draft = useMemo(() => loadDraft(routeKey), [routeKey]);
  const [f, setF] = useState(() => draft?.f || (source ? formFromDetail(source, mode) : emptyForm()));
  // Draft saved on the server during this session (create -> later updates use PUT with version).
  const [saved, setSaved] = useState(() => draft?.saved || (mode === 'edit' ? source : null));
  const [dirty, setDirty] = useState(!!draft);
  const [errors, setErrors] = useState({ top: {}, lines: {} });
  const [prefillNo, setPrefillNo] = useState(null);
  const [approval, setApproval] = useState(null);
  // Date fields report their own problems (unreadable text, outside the rule bounds) so a save can be blocked.
  const [dateErr, setDateErr] = useState({});
  const [tried, setTried] = useState(false);
  const [savedWarnings, setSavedWarnings] = useState([]);
  const onDateError = useCallback((name, e) => setDateErr((s) => (s[name] === e || (!s[name] && !e) ? s : { ...s, [name]: e })), []);
  const restored = useRef(!!draft);

  useDraftPersistence(routeKey, { f, saved: saved ? { id: saved.id, version: saved.version, lines: saved.lines, quoteTotal: saved.quoteTotal, totalTons: saved.totalTons, tonsIncomplete: saved.tonsIncomplete, containerEstimate: saved.containerEstimate, currency: saved.currency } : null }, dirty);
  useBeforeUnload(dirty);

  const set = (patch) => {
    setF((s) => ({ ...s, ...patch }));
    setDirty(true);
  };
  const setLine = (i, patch) => {
    setF((s) => ({ ...s, lines: s.lines.map((l, idx) => (idx === i ? { ...l, ...patch } : l)) }));
    setDirty(true);
  };

  // Customer from /quotes/new?customerId= (the customer detail "Yeni teklif" button).
  const presetCustomerId = search.get('customerId');
  const preset = useQuery({
    queryKey: ['customer', presetCustomerId],
    queryFn: () => get(`/customers/${presetCustomerId}`),
    enabled: mode === 'new' && !!presetCustomerId && !f.customer,
  });

  const pickCustomer = async (c) => {
    if (!c) {
      set({ customer: null });
      setPrefillNo(null);
      return;
    }
    // Pick first; the prefill only fills fields that are still empty (nothing typed is overwritten).
    setF((s) => ({ ...s, customer: c }));
    setDirty(true);
    try {
      const p = await get('/quotes/prefill', { customerId: c.id });
      setF((s) => ({
        ...s,
        currency: s.currency || p.currency || (c.countryCode === 'TR' ? 'TRY' : 'USD'),
        incoterm: s.incoterm || p.incoterm || '',
        namedPlace: s.namedPlace || p.namedPlace || '',
        advancePercent: s.advancePercent !== '' ? s.advancePercent : p.advancePercent ?? '',
        balanceMethod: s.balanceMethod || p.balanceMethod || '',
        paymentNote: s.paymentNote || p.paymentNote || '',
      }));
      setPrefillNo(p.basedOnQuoteNo || null);
    } catch {
      // Prefill is a convenience; the form still works without it.
      setF((s) => ({ ...s, currency: s.currency || (c.countryCode === 'TR' ? 'TRY' : 'USD') }));
    }
  };

  useEffect(() => {
    if (preset.data && !f.customer && !restored.current) pickCustomer(preset.data);
  }, [preset.data]);

  const isTr = f.customer?.countryCode === 'TR';
  const freight = FREIGHT_TERMS.includes(f.incoterm);
  const fullAdvance = Number(f.advancePercent) === 100 && f.advancePercent !== '';
  const cur = f.currency || saved?.currency || '';
  const curLabel = cur === 'TRY' ? 'TL' : cur;

  const changeIncoterm = (v) => {
    const places = defaults.data?.defaultPlaces || {};
    const prevDefault = places[f.incoterm];
    const patch = { incoterm: v };
    if (!FREIGHT_TERMS.includes(v)) patch.freightValidUntil = '';
    // The default place is only put in when the field is empty or still holds the previous default.
    if (!f.namedPlace || f.namedPlace === prevDefault) patch.namedPlace = places[v] || '';
    set(patch);
  };
  const changeAdvance = (v) => {
    const patch = { advancePercent: v };
    if (Number(v) === 100 && v !== '') patch.balanceMethod = '';
    set(patch);
  };

  // ------------------------------------------------------------- saving
  const mapErrors = (err) => {
    const d = describeError(err);
    const top = {};
    const lines = {};
    for (const [k, msg] of Object.entries(d.fields)) {
      const p = parseFieldKey(k);
      if (p.lineIndex !== undefined) {
        lines[p.lineIndex] = { ...(lines[p.lineIndex] || {}), [p.field]: msg };
      } else top[p.field] = msg;
    }
    setErrors({ top, lines });
  };

  const clientCheck = () => {
    if (mode !== 'revise' && !f.customer) return t.form.customerRequired;
    if (f.lines.length === 0) return t.form.lineRequired;
    return null;
  };

  const saveDraft = async () => {
    const body = buildQuoteBody(f, { version: saved?.version });
    const res = saved
      ? await put(`/quotes/${saved.id}`, body)
      : await post('/quotes', body);
    setSaved(res);
    setDirty(true);
    return res;
  };

  const finish = (id, message, res) => {
    clearDraft(routeKey);
    setDirty(false);
    invalidateQuoteData(qc, id);
    toast(message);
    // Soft warnings of the save travel to the detail page, which shows them in an amber note.
    navigate(`/quotes/${id}`, { state: { warnings: extractWarnings(res) } });
  };

  const mutation = useMutation({
    mutationFn: async ({ send }) => {
      setErrors({ top: {}, lines: {} });
      const block = clientCheck();
      if (block) {
        setErrors({ top: { customer: block }, lines: {} });
        throw Object.assign(new Error(block), { handled: true });
      }
      // Unreadable date text blocks every save; a date outside its rule bounds blocks the send (a draft may still be
      // incomplete). The field itself shows the Turkish reason.
      setTried(true);
      if (Object.values(dateErr).some((e) => e && (send || mode === 'revise' || e.kind === 'parse'))) {
        throw Object.assign(new Error(t.dates.checkFields), { handled: true });
      }
      setSavedWarnings([]);
      if (mode === 'revise') {
        const res = await post(`/quotes/${source.id}/revise`, buildQuoteBody(f, { mode }));
        return { res, revised: true };
      }
      const draftRes = await saveDraft();
      if (!send) return { res: draftRes, draftOnly: true };
      const sent = await post(`/quotes/${draftRes.id}/send`, {
        sentAt: f.sentAt || undefined,
        validityDays: int(f.validityDays) ?? defaults.data?.defaultValidityDays,
        nextFollowUpDate: str(f.nextFollowUpDate),
      });
      return { res: sent, sent: true };
    },
    onSuccess: ({ res, draftOnly, revised }) => {
      if (draftOnly) {
        toast(t.form.savedDraft);
        invalidateQuoteData(qc, res.id);
        setSaved(res);
        setSavedWarnings(extractWarnings(res));
        if (mode === 'new') clearDraft(routeKey);
        if (mode === 'new') navigate(`/quotes/${res.id}/edit`, { replace: true });
        return;
      }
      if (revised) return finish(res.id, t.form.revised(res.revisionNo), res);
      finish(res.id, res.nextFollowUpDate ? t.form.savedSent(formatDate(res.nextFollowUpDate)) : t.form.savedSentNoDate, res);
    },
    onError: (err) => {
      if (err.handled) return;
      mapErrors(err);
      if (err.code === 'PRICE_APPROVAL_REQUIRED') setApproval({ lineNos: err.details?.lineNos || [] });
    },
  });
  const error = mutation.error && !mutation.error.handled ? mutation.error : null;
  const approvalNeeded = error?.code === 'PRICE_APPROVAL_REQUIRED';

  // Bounds from lib/dateRules.js (rule IDs in the comments there).
  const backdateDays = backdateDaysFrom(defaults.data);
  const revise = mode === 'revise';
  const inquiryForRules = revise ? source.inquiryReceivedAt : f.inquiryReceivedAt;
  const createdOn = instantToIsoDate((saved || source)?.createdAt);
  const anyDateError = tried && Object.values(dateErr).some(Boolean);

  const lastPriceCategory = f.lines[0]?.productCategory;
  const title = mode === 'new' ? t.form.newTitle : mode === 'edit' ? t.form.editTitle : t.form.reviseTitle(source.quoteNo, source.revisionNo + 1);
  const cancel = () => {
    if (dirty && !window.confirm(t.common.leaveConfirm)) return;
    clearDraft(routeKey);
    navigate(-1);
  };

  const proposedPrices =
    mode === 'revise'
      ? f.lines.map((l, i) => (source.lines[i] && dec(l.unitPrice) ? { quoteLineId: source.lines[i].id, unitPrice: dec(l.unitPrice) } : null)).filter(Boolean)
      : undefined;

  return (
    <div>
      <PageHeader title={title}>
        <Button variant="ghost" onClick={cancel}>{t.form.cancel}</Button>
      </PageHeader>
      {restored.current && <Banner tone="info">{t.form.restored}</Banner>}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          mutation.mutate({ send: true });
        }}
        noValidate
      >
        <div className="form-layout">
          <div>
            <ErrorBanner
              error={error}
              onRefresh={() => window.location.reload()}
              extra={
                <Button small onClick={() => mutation.mutate({ send: true })}>
                  {t.common.retry}
                </Button>
              }
            />
            {anyDateError && <Banner tone="error">{t.dates.checkFields}</Banner>}
            <WarningsNote warnings={savedWarnings} />
            {approvalNeeded && (
              <Banner tone="warning" action={<Button small onClick={() => setApproval({ lineNos: error.details?.lineNos || [] })}>{t.form.approvalSheetTitle}</Button>}>
                {t.common.sendFailedKept}
              </Banner>
            )}

            <Card title={t.form.customerCard}>
              <CustomerPicker value={f.customer} onPick={pickCustomer} readOnly={mode === 'revise'} />
              {errors.top.customer && <p className="err-line" role="alert">! {errors.top.customer}</p>}
              {prefillNo && <Banner tone="info">{t.form.prefillBanner(prefillNo)}</Banner>}
            </Card>

            {mode !== 'revise' ? (
              <Card title={t.form.inquiryCard}>
                <div className="grid2">
                  <DateField
                    label={t.form.inquiryReceivedAt}
                    name="inquiryReceivedAt"
                    hint={t.form.inquiryHint}
                    error={errors.top.inquiryReceivedAt}
                    value={f.inquiryReceivedAt}
                    onChange={(v) => set({ inquiryReceivedAt: v })}
                    bounds={boundsFor('inquiryReceivedAt', { createdOn })}
                    onErrorChange={onDateError}
                  />
                  <Field label={t.form.source} render={(p) => (
                    <Select {...p} options={opts('source')} value={f.source} onChange={(v) => set({ source: v, sourceDetail: v ? f.sourceDetail : '' })} placeholder={t.form.sourceNone} />
                  )} />
                </div>
                {f.source && (
                  <Field label={t.form.sourceDetail} render={(p) => (
                    <TextInput {...p} maxLength={100} value={f.sourceDetail} onChange={(e) => set({ sourceDetail: e.target.value })} />
                  )} />
                )}
                <Field label={t.form.relatedQuoteNo} render={(p) => (
                  <TextInput {...p} maxLength={20} placeholder="Q-2026-00031" value={f.relatedQuoteNo} onChange={(e) => set({ relatedQuoteNo: e.target.value })} />
                )} />
              </Card>
            ) : (
              <Card title={t.form.inquiryCard}>
                <Field label={t.form.relatedQuoteNo} render={(p) => (
                  <TextInput {...p} maxLength={20} value={f.relatedQuoteNo} onChange={(e) => set({ relatedQuoteNo: e.target.value })} />
                )} />
              </Card>
            )}

            <Card title={t.form.linesCard}>
              {f.lines.map((l, i) => (
                <LineEditor
                  key={l.key}
                  index={i}
                  line={l}
                  result={saved?.lines?.[i]}
                  currency={curLabel}
                  errors={errors.lines[i] || {}}
                  onChange={(patch) => setLine(i, patch)}
                  onRemove={f.lines.length > 1 ? () => { set({ lines: f.lines.filter((_, idx) => idx !== i) }); } : null}
                />
              ))}
              {f.lines.length < 100 && (
                <Button onClick={() => set({ lines: [...f.lines, newLine(f.lines[f.lines.length - 1])] })}>{t.form.addLine}</Button>
              )}
              {saved && saved.quoteTotal != null && (
                <div className="computed mt" aria-live="polite">
                  <span>{t.form.totalsLine}: <b>{formatMoney(saved.quoteTotal, saved.currency, 2)}{saved.currency === 'TRY' ? ` ${t.common.kdvExcluded}` : ''}</b></span>
                  <span><b>{formatTons(saved.totalTons, { incomplete: saved.tonsIncomplete, decimals: 3 })}</b></span>
                  {saved.containerEstimate != null && <span><b>{formatContainers(saved.containerEstimate, saved.tonsIncomplete)}</b></span>}
                  {saved.tonsIncomplete && <span>{t.common.tonsIncomplete}</span>}
                </div>
              )}
            </Card>

            <Card title={t.form.termsCard}>
              <Field label={t.form.currency} error={errors.top.currency}>
                <ChipGroup
                  ariaLabel={t.form.currency}
                  value={f.currency}
                  onChange={(v) => set({ currency: v })}
                  options={['USD', 'EUR', ...(isTr || !f.customer ? ['TRY'] : [])].map((c) => ({ value: c, label: enums.currency[c] }))}
                />
                {f.customer && !isTr && <span className="hint small">{t.form.currencyTryHint}</span>}
              </Field>
              <div className="grid2">
                <Field label={t.form.incoterm} error={errors.top.incoterm} render={(p) => (
                  <Select {...p} options={INCOTERMS.map((x) => ({ value: x, label: x }))} value={f.incoterm} onChange={changeIncoterm} placeholder="—" />
                )} />
                <Field label={t.form.namedPlace} error={errors.top.namedPlace} render={(p) => (
                  <TextInput {...p} maxLength={100} value={f.namedPlace} onChange={(e) => set({ namedPlace: e.target.value })} error={errors.top.namedPlace} />
                )} />
              </div>
              {freight && (
                <DateField
                  label={t.form.freightValidUntil}
                  name="freightValidUntil"
                  optional
                  error={errors.top.freightValidUntil}
                  value={f.freightValidUntil}
                  onChange={(v) => set({ freightValidUntil: v })}
                  bounds={boundsFor('freightValidUntil', { sentAt: f.sentAt })}
                  onErrorChange={onDateError}
                />
              )}
              <div className="grid2">
                <Field label={t.form.advancePercent} error={errors.top.advancePercent} render={(p) => (
                  <TextInput {...p} inputMode="numeric" value={f.advancePercent} onChange={(e) => changeAdvance(e.target.value)} />
                )} />
                {!fullAdvance && (
                  <Field label={t.form.balanceMethod} error={errors.top.balanceMethod} render={(p) => (
                    <Select {...p} options={opts('balanceMethod')} value={f.balanceMethod} onChange={(v) => set({ balanceMethod: v })} placeholder="—" />
                  )} />
                )}
              </div>
              <Field label={t.form.paymentNote} render={(p) => (
                <TextInput {...p} maxLength={300} placeholder={t.form.paymentNotePh} value={f.paymentNote} onChange={(e) => set({ paymentNote: e.target.value })} />
              )} />
              <div className="grid2">
                <Field label={`${t.form.leadTime} – ${t.form.leadMin}`} render={(p) => (
                  <TextInput {...p} inputMode="numeric" value={f.leadMin} onChange={(e) => set({ leadMin: e.target.value })} />
                )} />
                <Field label={`${t.form.leadTime} – ${t.form.leadMax}`} render={(p) => (
                  <TextInput {...p} inputMode="numeric" value={f.leadMax} onChange={(e) => set({ leadMax: e.target.value })} />
                )} />
              </div>
              <Field label={t.form.note} render={(p) => (
                <textarea {...p} className="in" value={f.note} onChange={(e) => set({ note: e.target.value })} />
              )} />
            </Card>

            <Card title={t.form.sendCard}>
              <div className="grid2">
                <DateField
                  label={t.form.sentAt}
                  name="sentAt"
                  error={errors.top.sentAt}
                  value={f.sentAt}
                  onChange={(v) => set({ sentAt: v })}
                  bounds={boundsFor('sentAt', { backdateDays, inquiryReceivedAt: inquiryForRules, previousSentAt: revise ? source.sentAt : undefined })}
                  onErrorChange={onDateError}
                />
                <Field label={t.form.validityDays} error={errors.top.validityDays} render={(p) => (
                  <TextInput {...p} inputMode="numeric" placeholder={defaults.data ? String(defaults.data.defaultValidityDays) : ''} value={f.validityDays} onChange={(e) => set({ validityDays: e.target.value })} />
                )} />
              </div>
              <DateField
                label={t.form.nextFollowUp}
                name="nextFollowUpDate"
                optional
                hint={defaults.data ? t.form.nextFollowUpHint(defaults.data.followUpBusinessDays) : undefined}
                error={errors.top.nextFollowUpDate}
                value={f.nextFollowUpDate}
                onChange={(v) => set({ nextFollowUpDate: v })}
                bounds={boundsFor('nextFollowUpDate')}
                onErrorChange={onDateError}
              />
              <p className="small">{t.common.timezoneNote}</p>
            </Card>

            <div className="bottom-bar">
              <Button type="submit" variant="primary" busy={mutation.isPending && mutation.variables?.send} disabled={mutation.isPending}>
                {t.form.saveSend}
              </Button>
              {mode !== 'revise' && (
                <Button variant="ghost" aria-label={t.form.saveDraft} busy={mutation.isPending && mutation.variables?.send === false} disabled={mutation.isPending} onClick={() => mutation.mutate({ send: false })}>
                  {t.form.saveDraftShort}
                </Button>
              )}
            </div>
          </div>

          <aside className="sticky" aria-label={t.form.priceHistoryTitle}>
            <Card title={t.form.priceHistoryTitle}>
              <PriceHistory customerId={f.customer?.id} category={lastPriceCategory} />
              {!f.customer && <p className="small">{t.form.pickCustomerFirst}</p>}
            </Card>
          </aside>
        </div>
      </form>

      {approval && (
        <ApprovalRequestSheet
          quoteId={mode === 'revise' ? source.id : saved?.id}
          currency={mode === 'revise' ? source.currency : saved?.currency}
          lines={mode === 'revise' ? source.lines : saved?.lines || []}
          lineNos={approval.lineNos}
          proposedPrices={proposedPrices}
          hint={mode === 'revise' ? t.form.reviseApprovalHint : undefined}
          onClose={() => setApproval(null)}
          onDone={() => {
            setApproval(null);
            clearDraft(routeKey);
            setDirty(false);
            toast(t.form.approvalSent);
            navigate(`/quotes/${mode === 'revise' ? source.id : saved.id}`);
          }}
        />
      )}
    </div>
  );
}

/** One quote line. Computed values (tons, line total, price check) are shown only from the saved response. */
function LineEditor({ index, line: l, result, currency, errors, onChange, onRemove }) {
  const mesh = MESH.includes(l.productCategory);
  const zinc = ['GALVANIZED', 'PVC'].includes(l.coating);
  const weight = WEIGHT_UNITS.includes(l.unit);
  const unitText = label('unit', l.unit);
  const e = errors;
  return (
    <div className="line" role="group" aria-label={t.form.lineTitle(index + 1)}>
      <div className="line-h">
        <h3>{t.form.lineTitle(index + 1)}</h3>
        {onRemove && <Button small variant="ghost" onClick={onRemove}>{t.form.removeLine}</Button>}
      </div>
      <div className="grid2">
        <Field label={t.form.product} error={e.productCategory} render={(p) => (
          <Select {...p} options={opts('productCategory')} value={l.productCategory} onChange={(v) => onChange({ productCategory: v })} />
        )} />
        <Field label={t.form.coating} error={e.coating} render={(p) => (
          <Select {...p} options={opts('coating')} value={l.coating} onChange={(v) => onChange({ coating: v })} placeholder="—" />
        )} />
      </div>
      <div className="grid3">
        <Field label={t.form.diameter} error={e.diameterMm} render={(p) => (
          <TextInput {...p} inputMode="decimal" value={l.diameterMm} onChange={(ev) => onChange({ diameterMm: ev.target.value })} />
        )} />
        {zinc && (
          <Field label={t.form.zinc} error={e.zincGsm} render={(p) => (
            <TextInput {...p} inputMode="numeric" value={l.zincGsm} onChange={(ev) => onChange({ zincGsm: ev.target.value })} />
          )} />
        )}
        {mesh && (
          <>
            <Field label={t.form.aperture} error={e.aperture} render={(p) => (
              <TextInput {...p} maxLength={30} placeholder={t.form.aperturePh} value={l.aperture} onChange={(ev) => onChange({ aperture: ev.target.value })} />
            )} />
            <Field label={t.form.size} error={e.panelOrRollSize} render={(p) => (
              <TextInput {...p} maxLength={50} placeholder={t.form.sizePh} value={l.panelOrRollSize} onChange={(ev) => onChange({ panelOrRollSize: ev.target.value })} />
            )} />
          </>
        )}
      </div>
      <Field label={t.form.specification} hint={t.form.specHint} error={e.specification} render={(p) => (
        <TextInput {...p} maxLength={300} placeholder={t.form.specPh} value={l.specification} onChange={(ev) => onChange({ specification: ev.target.value })} />
      )} />
      <Field label={t.form.unit}>
        <ChipGroup ariaLabel={t.form.unit} value={l.unit} onChange={(v) => onChange({ unit: v, unitWeightKg: WEIGHT_UNITS.includes(v) ? l.unitWeightKg : '' })} options={opts('unit')} />
      </Field>
      <div className="grid2">
        <Field label={`${t.form.quantity} (${unitText})`} error={e.quantity} render={(p) => (
          <TextInput {...p} inputMode="decimal" value={l.quantity} onChange={(ev) => onChange({ quantity: ev.target.value })} />
        )} />
        <Field label={t.form.unitPrice(currency, unitText)} error={e.unitPrice} render={(p) => (
          <TextInput {...p} inputMode="decimal" value={l.unitPrice} onChange={(ev) => onChange({ unitPrice: ev.target.value })} />
        )} />
      </div>
      {weight && (
        <Field label={t.form.unitWeight(unitText)} hint={t.form.unitWeightHint} error={e.unitWeightKg} render={(p) => (
          <TextInput {...p} inputMode="decimal" value={l.unitWeightKg} onChange={(ev) => onChange({ unitWeightKg: ev.target.value })} />
        )} />
      )}
      <Checkbox label={t.form.otherInfo} checked={l.showOther} onChange={(v) => onChange({ showOther: v })} />
      {l.showOther && (
        <Field label={t.form.meltCountry} hint={t.form.meltHint} error={e.meltCountry} render={(p) => (
          <TextInput {...p} maxLength={2} placeholder={t.form.meltPh} value={l.meltCountry} onChange={(ev) => onChange({ meltCountry: ev.target.value })} />
        )} />
      )}
      {result && <LineResult line={result} currency={currency} />}
    </div>
  );
}

/** Price check from the saved response: list price, discount, below-floor badge. */
export function PriceCheck({ line: r, currency }) {
  return (
    <>
      {r.pricePerTon && <span>{t.form.pricePerTon(formatPricePerTon(r.pricePerTon, currency))}</span>}
      {r.listPricePerTon && <span>{t.form.listPrice(formatPricePerTon(r.listPricePerTon, currency))}</span>}
      {r.discountPct != null && <span>{t.form.discount(formatPct(r.discountPct))}</span>}
      {r.belowFloor && <Badge tone="red"><span aria-hidden="true">▲</span> {t.form.belowFloor}</Badge>}
      {r.listCheckSkipped === 'FREIGHT_INCLUDED' && <Badge tone="grey">{t.form.listSkipped}</Badge>}
    </>
  );
}

/** Read-only values from the saved response (the UI never calculates them). */
export function LineResult({ line: r, currency }) {
  return (
    <div className="computed">
      <span>{t.form.estTons}: <b>{r.tonsUnknown ? t.common.tonsUnknown : formatTons(r.estimatedTons, { decimals: 3 })}</b></span>
      <span>{t.form.lineTotal}: <b>{formatMoney(r.lineTotal, currency, 2)}</b></span>
      <PriceCheck line={r} currency={currency} />
    </div>
  );
}

import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { post } from '../lib/api.js';
import { t } from '../i18n/tr.js';
import { formatPricePerTon } from '../lib/format.js';
import { Sheet, SheetFooter } from './Sheet.jsx';
import { ErrorBanner, Field, TextInput } from './ui.jsx';
import { invalidateQuoteData } from './FollowUpSheet.jsx';

/**
 * "Fiyat onayı iste": reason (required) + competitor info for the lines below the floor.
 * `lines` are the saved quote lines (price per ton and floor come from the API); `proposedPrices` is only used when
 * revising (the new prices are not saved yet).
 * @param {{quoteId: string, currency: string, lines: object[], lineNos: number[], proposedPrices?: object[], hint?: string, onClose: () => void, onDone: () => void}} props
 */
export default function ApprovalRequestSheet({ quoteId, currency, lines = [], lineNos = [], proposedPrices, hint, onClose, onDone }) {
  const qc = useQueryClient();
  const [reason, setReason] = useState('');
  const [competitor, setCompetitor] = useState('');
  const [err, setErr] = useState('');
  const m = useMutation({
    mutationFn: () =>
      post(`/quotes/${quoteId}/price-approval`, {
        reason: reason.trim(),
        competitorInfo: competitor.trim() || undefined,
        proposedPrices: proposedPrices?.length ? proposedPrices : undefined,
      }),
    onSuccess: () => {
      invalidateQuoteData(qc, quoteId);
      onDone();
    },
  });
  const shown = lines.filter((l) => lineNos.includes(l.lineNo));
  const submit = (e) => {
    e?.preventDefault();
    if (!reason.trim()) {
      setErr(t.common.fieldCheck);
      return;
    }
    setErr('');
    m.mutate();
  };
  return (
    <Sheet
      title={t.form.approvalSheetTitle}
      onClose={onClose}
      dirty={!!(reason || competitor)}
      footer={<SheetFooter onCancel={onClose} busy={m.isPending} submitLabel={t.form.approvalSend} onSubmit={submit} />}
    >
      <form onSubmit={submit} noValidate>
        <ErrorBanner error={m.error} />
        {hint && <p>{hint}</p>}
        <ul>
          {shown.map((l) => (
            <li key={l.id}>{t.form.approvalLine(l.lineNo, formatPricePerTon(l.pricePerTon, currency), formatPricePerTon(l.floorPricePerTon, currency))}</li>
          ))}
        </ul>
        <Field label={t.form.approvalReason} error={err} render={(p) => (
          <TextInput {...p} maxLength={500} placeholder={t.form.approvalReasonPh} value={reason} onChange={(e) => setReason(e.target.value)} error={err} />
        )} />
        <Field label={t.form.approvalCompetitor} render={(p) => (
          <TextInput {...p} maxLength={500} value={competitor} onChange={(e) => setCompetitor(e.target.value)} />
        )} />
      </form>
    </Sheet>
  );
}

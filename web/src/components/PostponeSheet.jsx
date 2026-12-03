import { useCallback, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { patch } from '../lib/api.js';
import { describeError } from '../lib/errors.js';
import { formatDate, todayIso } from '../lib/format.js';
import { boundsFor } from '../lib/dateRules.js';
import { t } from '../i18n/tr.js';
import { invalidateQuoteData } from './FollowUpSheet.jsx';
import { DateField } from './DateField.jsx';
import { Sheet, SheetFooter } from './Sheet.jsx';
import { ErrorBanner, Field } from './ui.jsx';

/**
 * PATCH /quotes/{id}/next-follow-up (BE-13). Ertele does not log a contact. Q87: from the 2nd postponement in a row
 * (`consecutivePostpones >= 1`) a short reason is required; the API sends the count, the UI only asks for the text.
 * @returns the mutation; `mutate({ date, note })` resolves with the QuoteDetail (+ warnings).
 */
export function usePostpone(quote) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ date, note }) =>
      patch(`/quotes/${quote.id}/next-follow-up`, { nextFollowUpDate: date, version: quote.version, note: note?.trim() || undefined }),
    onSuccess: () => invalidateQuoteData(qc, quote.id),
  });
}

/** True when the next postponement needs a reason (Q87). */
export const needsPostponeNote = (quote) => (quote.consecutivePostpones ?? 0) >= 1;

/** Toast text of a finished postponement. */
export const postponedText = (date) => t.today.postponed(formatDate(date));

/**
 * Small sheet to pick a new follow-up date (rule D8: today .. validUntil) and, when needed, the reason.
 * `quote`: { id, version, validUntil, consecutivePostpones, customer: { name } }. `initialDate` pre-fills a quick choice.
 * @param {{quote: object, initialDate?: string, onClose: () => void, onDone: (detail: object, message: string) => void}} props
 */
export default function PostponeSheet({ quote, initialDate = '', onClose, onDone }) {
  const [date, setDate] = useState(initialDate);
  const [note, setNote] = useState('');
  const [errors, setErrors] = useState({});
  const [dateErr, setDateErr] = useState(null);
  const onDateError = useCallback((_name, e) => setDateErr(e), []);
  const mutation = usePostpone(quote);
  const mustNote = needsPostponeNote(quote);
  const api = mutation.error ? describeError(mutation.error) : null;

  const submit = (e) => {
    e?.preventDefault();
    const errs = {};
    if (!date) errs.date = t.followUp.selectDate;
    else if (dateErr) errs.date = dateErr.message;
    if (mustNote && !note.trim()) errs.note = t.today.postponeNoteHint;
    setErrors(errs);
    if (Object.keys(errs).length) return;
    mutation.mutate(
      { date, note },
      { onSuccess: (res) => onDone(res, postponedText(date)) },
    );
  };

  return (
    <Sheet
      title={t.today.postponeTitle(quote.customer?.name || '')}
      onClose={onClose}
      dirty={!!note}
      footer={<SheetFooter onCancel={onClose} busy={mutation.isPending} onSubmit={submit} submitLabel={t.today.postpone} />}
    >
      <form onSubmit={submit} noValidate>
        {/* Field-level backend texts go under their field; anything else is the banner. */}
        {mutation.error && !(api?.fields?.nextFollowUpDate || api?.fields?.note) && <ErrorBanner error={mutation.error} />}
        <DateField
          label={t.today.postponeField}
          name="date"
          required
          error={errors.date || api?.fields?.nextFollowUpDate}
          value={date}
          onChange={setDate}
          bounds={boundsFor('followUpReschedule', { validUntil: quote.validUntil, today: todayIso() })}
          onErrorChange={onDateError}
        />
        <Field
          label={mustNote ? t.today.postponeNote : `${t.today.postponeNote} ${t.common.optional}`}
          hint={mustNote ? t.today.postponeNoteHint : undefined}
          error={errors.note || api?.fields?.note}
          render={(p) => <textarea {...p} className="in" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />}
        />
      </form>
    </Sheet>
  );
}

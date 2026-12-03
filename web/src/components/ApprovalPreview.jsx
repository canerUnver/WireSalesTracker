import { Fragment, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { post } from '../lib/api.js';
import { t } from '../i18n/tr.js';
import { formatDate, formatDateTime, formatMoney, formatPct, formatPricePerTon, formatTons } from '../lib/format.js';
import { Button, ErrorBanner, Field, StatusDot, TextInput, useToast } from './ui.jsx';
import { Sheet, SheetFooter } from './Sheet.jsx';
import { DrawerSection } from './Drawer.jsx';
import { invalidateQuoteData } from './FollowUpSheet.jsx';

/**
 * Last won price per ton of this customer for the line's product family (BE-18); undefined fields = older backend.
 * The won price keeps its own currency (`lastWonCurrency`), which may differ from the request's; it is never converted.
 */
function lastWonText(l, cur) {
  if (l.lastWonPricePerTon) return `${formatPricePerTon(l.lastWonPricePerTon, l.lastWonCurrency || cur)} · ${formatDate(l.lastWonAt)}`;
  return l.lastWonPricePerTon === null ? t.approvals.noLastWon : t.common.dash;
}

/**
 * Body of the approval drawer / phone sheet (web-redesign 3.4): reason, competitor, the price lines and the total.
 * The approval item carries `currency`, `quoteTotal`, `totalTons` and `tonsIncomplete` (BE-17), so no extra quote call is needed.
 */
export function ApprovalBody({ a }) {
  const cur = a.currency;
  return (
    <>
      <DrawerSection>
        <StatusDot kind="approval" status={a.status} />
        <p className="mb0 mt">
          <strong>{t.drawer.reason}:</strong> {a.reason}
        </p>
        {a.competitorInfo && <p className="small mb0">{t.approvals.competitor(a.competitorInfo)}</p>}
        {a.status !== 'PENDING' && <p className="small mb0">{t.approvals.decided(a.decidedByName, formatDateTime(a.decidedAt), a.decisionNote)}</p>}
      </DrawerSection>
      <DrawerSection>
        <div className="tbl-wrap">
          <table className="mini">
            <thead>
              <tr>
                <th>{t.approvals.colLine}</th>
                <th>{t.approvals.colOffered}</th>
                <th>{t.approvals.colList}</th>
                <th>{t.approvals.colFloor}</th>
                <th>{t.approvals.colDiscount}</th>
              </tr>
            </thead>
            <tbody>
              {/* The last won price gets its own line under each price row, so the drawer never needs sideways scrolling. */}
              {a.lines.map((l) => (
                <Fragment key={l.lineNo}>
                  <tr>
                    <td>{l.lineNo}</td>
                    <td className="num">{formatPricePerTon(l.pricePerTon, cur)}</td>
                    <td className="num">{formatPricePerTon(l.listPricePerTon, cur)}</td>
                    <td className="num">{formatPricePerTon(l.floorPricePerTon, cur)}</td>
                    <td className="num red">{formatPct(l.discountPct)}</td>
                  </tr>
                  <tr className="sub-row">
                    <td />
                    <td colSpan={4} className="small">{t.approvals.colLastWon}: {lastWonText(l, cur)}</td>
                  </tr>
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
        {a.quoteTotal != null && (
          <p className="small mb0">{t.approvals.total(`${formatMoney(a.quoteTotal, cur)} · ${formatTons(a.totalTons, { incomplete: a.tonsIncomplete })}`)}</p>
        )}
      </DrawerSection>
    </>
  );
}

/** Onayla / Reddet for a pending approval, with the existing decision sheet. `onDecided(kind)` runs after success. */
export function ApprovalActions({ a, onDecided }) {
  const qc = useQueryClient();
  const toast = useToast();
  const [sheet, setSheet] = useState(null); // 'approve' | 'reject'
  const decide = useMutation({
    mutationFn: ({ kind, note }) => post(`/price-approvals/${a.id}/${kind}`, { note: note || undefined }),
    onSuccess: (_r, { kind }) => {
      setSheet(null);
      invalidateQuoteData(qc, a.quoteId);
      toast(kind === 'approve' ? t.approvals.approvedToast : t.approvals.rejectedToast);
      onDecided?.(kind);
    },
  });
  if (a.status !== 'PENDING') return null;
  return (
    <>
      <Button variant="danger" onClick={() => setSheet('reject')}>{t.approvals.reject}</Button>
      <Button variant="primary" onClick={() => setSheet('approve')}>{t.approvals.approve}</Button>
      {sheet && (
        <DecisionSheet
          kind={sheet}
          busy={decide.isPending}
          error={decide.error}
          onClose={() => { setSheet(null); decide.reset(); }}
          onSubmit={(note) => decide.mutate({ kind: sheet, note })}
        />
      )}
    </>
  );
}

function DecisionSheet({ kind, busy, error, onClose, onSubmit }) {
  const [note, setNote] = useState('');
  const [err, setErr] = useState('');
  const reject = kind === 'reject';
  const submit = (e) => {
    e?.preventDefault();
    // Reject cannot be sent without a note.
    if (reject && !note.trim()) {
      setErr(t.common.fieldCheck);
      return;
    }
    setErr('');
    onSubmit(note.trim());
  };
  return (
    <Sheet
      title={reject ? t.approvals.rejectTitle : t.approvals.approveTitle}
      onClose={onClose}
      dirty={!!note}
      footer={<SheetFooter onCancel={onClose} busy={busy} onSubmit={submit} submitLabel={reject ? t.approvals.reject : t.approvals.approve} />}
    >
      <form onSubmit={submit} noValidate>
        <ErrorBanner error={error} />
        <Field label={reject ? t.approvals.rejectReason : t.approvals.approveNote} error={err} render={(p) => (
          <TextInput {...p} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} error={err} />
        )} />
      </form>
    </Sheet>
  );
}

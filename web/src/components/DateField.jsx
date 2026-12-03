// In-house Turkish date inputs (docs/features/web-ux-improvements.md section 4; decision Q57).
// Typed "gg.aa.yyyy" with automatic dots, a Monday-first Turkish calendar (popover on desktop, bottom sheet on a
// phone), min/max with Turkish reasons. The value is always an ISO "yyyy-mm-dd" string or ''.
import { forwardRef, useCallback, useEffect, useImperativeHandle, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { t } from '../i18n/tr.js';
import { formatDate, shiftDate, todayIso } from '../lib/format.js';
import { boundsHint } from '../lib/dateRules.js';
import {
  addMonths,
  addYears,
  dayCount,
  hasFullYear,
  isoToText,
  maskTyping,
  monthWeeks,
  parseDateText,
  weekdayIndex,
} from '../lib/dateText.js';
import { ChipGroup, Field } from './ui.jsx';

const cx = (...a) => a.filter(Boolean).join(' ');
const D = t.dates;

/** Reason text for a day outside [min, max], or '' when the day is allowed. */
function disabledReason(iso, min, max, minReason, maxReason) {
  if (min && iso < min) return minReason || '';
  if (max && iso > max) return maxReason || '';
  return null;
}
const isDisabled = (iso, min, max) => (min && iso < min) || (max && iso > max);

function longLabel(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  const wd = D.weekdaysLong[weekdayIndex(iso)];
  return `${d} ${D.months[m - 1]} ${y}, ${wd}`;
}

const Chevron = ({ dir }) => (
  <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
    <path d={dir === 'left' ? 'M15 5l-7 7 7 7' : 'M9 5l7 7-7 7'} />
  </svg>
);
const CalendarIcon = () => (
  <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <path d="M8 2v4M16 2v4M3 10h18M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z" />
  </svg>
);

/**
 * The calendar itself (days / months views, keyboard support). Rendered inside CalendarPopover.
 * Out-of-range days stay focusable (aria-disabled) so their reason can be read on focus.
 */
function CalendarPanel({ value, min, max, minReason, maxReason, onPick, onClear, rangeFrom, rangeTo, onClose, prompt }) {
  const today = todayIso();
  const start = value || rangeFrom || today;
  const [focus, setFocus] = useState(start);
  const [view, setView] = useState({ y: Number(start.slice(0, 4)), m: Number(start.slice(5, 7)) });
  const [mode, setMode] = useState('days'); // days | months
  const gridRef = useRef(null);
  const wantFocus = useRef(true);

  // Keep the focused day inside the visible month. The day button gets the focus on open and after keyboard moves,
  // not after a click on the month arrows (those keep their own focus).
  const go = (iso, focusDay = true) => {
    wantFocus.current = focusDay;
    setFocus(iso);
    setView({ y: Number(iso.slice(0, 4)), m: Number(iso.slice(5, 7)) });
  };
  useEffect(() => {
    if (mode !== 'days' || !wantFocus.current) return;
    gridRef.current?.querySelector(`[data-iso="${focus}"]`)?.focus();
  }, [focus, view, mode]);

  const shiftMonth = (n) => go(addMonths(focus, n), false);

  const onGridKey = (e) => {
    const k = e.key;
    const steps = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 };
    if (k in steps) {
      e.preventDefault();
      go(shiftDate(focus, steps[k]));
    } else if (k === 'PageUp' || k === 'PageDown') {
      e.preventDefault();
      const dir = k === 'PageUp' ? -1 : 1;
      go(e.shiftKey ? addYears(focus, dir) : addMonths(focus, dir));
    } else if (k === 'Home') {
      e.preventDefault();
      go(shiftDate(focus, -weekdayIndex(focus)));
    } else if (k === 'End') {
      e.preventDefault();
      go(shiftDate(focus, 6 - weekdayIndex(focus)));
    }
  };

  const weeks = monthWeeks(view.y, view.m);
  const canToday = !isDisabled(today, min, max);
  const inRange = (iso) => rangeFrom && rangeTo && iso > rangeFrom && iso < rangeTo;

  return (
    <div className="cal">
      {prompt && <p className="small cal-prompt">{prompt}</p>}
      <div className="cal-h">
        {mode === 'days' ? (
          <button type="button" aria-label={D.prevMonth} onClick={() => shiftMonth(-1)}><Chevron dir="left" /></button>
        ) : (
          <button type="button" aria-label={D.prevYear} onClick={() => setView((v) => ({ ...v, y: v.y - 1 }))}><Chevron dir="left" /></button>
        )}
        <button
          type="button"
          className="cal-title"
          aria-label={`${D.months[view.m - 1]} ${view.y}. ${D.chooseMonth}`}
          aria-expanded={mode === 'months'}
          onClick={() => setMode(mode === 'days' ? 'months' : 'days')}
        >
          {mode === 'days' ? `${D.months[view.m - 1]} ${view.y}` : view.y}
        </button>
        {mode === 'days' ? (
          <button type="button" aria-label={D.nextMonth} onClick={() => shiftMonth(1)}><Chevron dir="right" /></button>
        ) : (
          <button type="button" aria-label={D.nextYear} onClick={() => setView((v) => ({ ...v, y: v.y + 1 }))}><Chevron dir="right" /></button>
        )}
      </div>

      {mode === 'months' ? (
        <div className="cal-months">
          {D.monthsShort.map((name, i) => (
            <button
              key={name}
              type="button"
              className={i + 1 === view.m ? 'sel' : undefined}
              aria-label={`${D.months[i]} ${view.y}`}
              onClick={() => {
                go(addMonths(`${view.y}-01-01`, i));
                setMode('days');
              }}
            >
              {name}
            </button>
          ))}
        </div>
      ) : (
        <table role="grid" aria-label={`${D.months[view.m - 1]} ${view.y}`} ref={gridRef} onKeyDown={onGridKey}>
          <thead>
            <tr>
              {D.weekdaysShort.map((w, i) => (
                <th key={w} scope="col" abbr={D.weekdaysLong[i]}>{w}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {weeks.map((week, wi) => (
              <tr key={wi}>
                {week.map((iso, di) => {
                  if (!iso) return <td key={di} />;
                  const off = isDisabled(iso, min, max);
                  const reason = off ? disabledReason(iso, min, max, minReason, maxReason) : null;
                  const selected = iso === value || iso === rangeFrom || iso === rangeTo;
                  return (
                    <td key={iso}>
                      <button
                        type="button"
                        data-iso={iso}
                        tabIndex={iso === focus ? 0 : -1}
                        className={cx(iso === today && 'today', selected && 'sel', inRange(iso) && 'inr', off && 'off')}
                        aria-label={off ? `${longLabel(iso)}. ${D.disabled(reason)}` : longLabel(iso)}
                        aria-current={iso === today ? 'date' : undefined}
                        aria-pressed={selected}
                        aria-disabled={off ? 'true' : undefined}
                        title={off ? D.disabled(reason) : undefined}
                        onClick={() => {
                          if (!off) onPick(iso);
                        }}
                      >
                        {Number(iso.slice(8))}
                      </button>
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <div className="cal-f">
        {canToday ? <button type="button" onClick={() => onPick(today)}>{D.today}</button> : <span />}
        {onClear ? <button type="button" onClick={onClear}>{D.clear}</button> : <span />}
        <button type="button" className="cal-close" onClick={onClose}>{t.common.close}</button>
      </div>
    </div>
  );
}

/**
 * Popover under the field on desktop, bottom sheet below 768 px (CSS). Rendered in a portal so a modal sheet or
 * a scrolling card never clips it. Esc closes it without closing a surrounding modal.
 */
function CalendarPopover({ anchorRef, onClose, ...panel }) {
  const ref = useRef(null);
  const [pos, setPos] = useState({ top: 0, left: 0 });

  const place = useCallback(() => {
    const a = anchorRef.current?.getBoundingClientRect();
    const h = ref.current?.offsetHeight || 340;
    if (!a) return;
    const spaceBelow = window.innerHeight - a.bottom;
    const top = spaceBelow < h + 8 && a.top > h + 8 ? a.top - h - 4 : a.bottom + 4;
    const left = Math.max(8, Math.min(a.left, window.innerWidth - 328));
    setPos({ top, left });
  }, [anchorRef]);
  useLayoutEffect(() => {
    place();
    window.addEventListener('resize', place);
    window.addEventListener('scroll', place, true);
    return () => {
      window.removeEventListener('resize', place);
      window.removeEventListener('scroll', place, true);
    };
  }, [place]);

  const onKey = (e) => {
    if (e.key === 'Escape') {
      e.stopPropagation();
      e.preventDefault();
      onClose();
    } else if (e.key === 'Tab') {
      const items = [...ref.current.querySelectorAll('button:not([tabindex="-1"])')];
      if (!items.length) return;
      const first = items[0];
      const last = items[items.length - 1];
      if (e.shiftKey && document.activeElement === first) {
        e.preventDefault();
        last.focus();
      } else if (!e.shiftKey && document.activeElement === last) {
        e.preventDefault();
        first.focus();
      }
    }
  };

  return createPortal(
    <>
      <div className="date-backdrop" onMouseDown={onClose} />
      <div
        className="date-pop"
        role="dialog"
        aria-label={D.calendar}
        ref={ref}
        style={{ '--pop-top': `${pos.top}px`, '--pop-left': `${pos.left}px` }}
        onKeyDown={onKey}
      >
        <CalendarPanel {...panel} onClose={onClose} />
      </div>
    </>,
    document.body,
  );
}

/**
 * Single date. `value`/`onChange` use ISO strings. Props: `bounds` (from lib/dateRules.js boundsFor) or `min`/`max`
 * with `minReason`/`maxReason`; `calendarMin`/`calendarMax` only grey out days (no error); `quickChips`
 * [{value, label}]; `optional` shows "Temizle"; `onErrorChange(name, {message, kind} | null)` lets a form block a save
 * (kind "parse" = unreadable text, "range" = outside min/max). The typed text is never lost or clamped.
 * @param {object} props
 */
export const DateField = forwardRef(function DateField(
  {
    label,
    name,
    value,
    onChange,
    bounds,
    min: minProp,
    max: maxProp,
    minReason: minReasonProp,
    maxReason: maxReasonProp,
    calendarMin,
    calendarMax,
    calendarMinReason,
    calendarMaxReason,
    required,
    optional,
    quickChips,
    hint,
    error,
    onErrorChange,
    onPicked,
    rangeFrom,
    rangeTo,
    prompt,
    className,
  },
  ref,
) {
  const min = bounds?.min ?? minProp;
  const max = bounds?.max ?? maxProp;
  const minReason = bounds?.minReason ?? minReasonProp;
  const maxReason = bounds?.maxReason ?? maxReasonProp;
  const [text, setText] = useState(isoToText(value));
  const [parseErr, setParseErr] = useState('');
  const [open, setOpen] = useState(false);
  const inputRef = useRef(null);
  const wrapRef = useRef(null);
  const emitted = useRef(value || '');
  const errCb = useRef(onErrorChange);
  errCb.current = onErrorChange;

  // A value that changed from outside (quick chip, restored draft, parent reset) is shown in the text.
  useEffect(() => {
    if ((value || '') !== emitted.current) {
      emitted.current = value || '';
      setText(isoToText(value));
      setParseErr('');
    }
  }, [value]);

  const emit = (iso) => {
    emitted.current = iso;
    onChange?.(iso);
  };

  useImperativeHandle(ref, () => ({ open: () => setOpen(true), focus: () => inputRef.current?.focus() }));

  const rangeErr = value
    ? min && value < min
      ? D.tooEarly(label, formatDate(min), minReason)
      : max && value > max
        ? D.tooLate(label, formatDate(max), maxReason)
        : ''
    : '';
  const localErr = parseErr || rangeErr;
  const kind = parseErr ? 'parse' : rangeErr ? 'range' : null;
  useEffect(() => {
    errCb.current?.(name, localErr ? { message: localErr, kind } : null);
    return () => errCb.current?.(name, null);
  }, [localErr, kind, name]);

  const handleChange = (e) => {
    const next = maskTyping(e.target.value, text);
    setText(next);
    setParseErr('');
    const r = parseDateText(next);
    if (r.empty) emit('');
    else if (r.iso && hasFullYear(next)) emit(r.iso);
  };

  // Checked on blur and on Enter, never while typing.
  const commit = () => {
    const r = parseDateText(text);
    if (r.empty) {
      if ((value || '') !== '') emit('');
      setParseErr(required ? D.required : '');
      return !required;
    }
    if (r.error === 'format') {
      setParseErr(D.formatError);
      return false;
    }
    if (r.error === 'impossible') {
      setParseErr(D.impossible(r.text));
      return false;
    }
    setText(isoToText(r.iso));
    setParseErr('');
    if (r.iso !== emitted.current) emit(r.iso);
    return true;
  };

  const pick = (iso) => {
    setText(isoToText(iso));
    setParseErr('');
    emit(iso);
    setOpen(false);
    inputRef.current?.focus();
    onPicked?.(iso);
  };
  const close = () => {
    setOpen(false);
    inputRef.current?.focus();
  };

  const onKeyDown = (e) => {
    if (e.key === 'Enter') {
      if (!commit()) e.preventDefault();
    } else if (e.key === 'ArrowDown' && e.altKey) {
      e.preventDefault();
      setOpen(true);
    } else if (e.key === 'Escape' && open) {
      e.stopPropagation();
      close();
    }
  };

  const autoHint = bounds ? boundsHint(bounds) : '';
  const fullHint = [hint, autoHint].filter(Boolean).join(' ') || undefined;
  const shown = parseErr || rangeErr || error;

  return (
    <Field
      label={label}
      hint={fullHint}
      error={shown}
      className={className}
      render={(p) => (
        <>
          {quickChips && (
            <ChipGroup
              ariaLabel={label}
              options={quickChips}
              value={value || ''}
              onChange={(v) => {
                setText(isoToText(v));
                setParseErr('');
                emit(v);
              }}
            />
          )}
          <div className="df" ref={wrapRef}>
            <input
              {...p}
              ref={inputRef}
              className={cx('in', shown && 'bad')}
              type="text"
              inputMode="numeric"
              autoComplete="off"
              placeholder={D.placeholder}
              maxLength={10}
              value={text}
              onChange={handleChange}
              onBlur={commit}
              onKeyDown={onKeyDown}
            />
            <button
              type="button"
              className="cal-btn"
              aria-label={D.openCalendar}
              aria-haspopup="dialog"
              aria-expanded={open}
              onClick={() => setOpen((o) => !o)}
            >
              <CalendarIcon />
            </button>
          </div>
          {open && (
            <CalendarPopover
              anchorRef={wrapRef}
              onClose={close}
              value={value || ''}
              min={calendarMin ?? min}
              max={calendarMax ?? max}
              minReason={calendarMin !== undefined ? calendarMinReason : minReason}
              maxReason={calendarMax !== undefined ? calendarMaxReason : maxReason}
              rangeFrom={rangeFrom}
              rangeTo={rangeTo}
              prompt={prompt}
              onPick={pick}
              onClear={optional ? () => { setText(''); setParseErr(''); emit(''); close(); } : undefined}
            />
          )}
        </>
      )}
    />
  );
});

/**
 * From-to range. Typing or picking keeps the text locally; `onChange(from, to)` is only called while the range is
 * valid, so a report or list is not reloaded for "Bitiş before Başlangıç" (the previous result stays on screen).
 * After Başlangıç is picked in the calendar, the Bitiş calendar opens.
 * @param {{from: string, to: string, onChange: (from: string, to: string) => void, legend?: string, max?: string, maxReason?: string, maxYears?: number, requireBoth?: boolean, className?: string}} props
 */
export function DateRangeField({ from = '', to = '', onChange, legend, max, maxReason, maxYears, requireBoth, className }) {
  const [lf, setLf] = useState(from);
  const [lt, setLt] = useState(to);
  const sent = useRef({ from, to });
  const toRef = useRef(null);

  useEffect(() => {
    if (from !== sent.current.from || to !== sent.current.to) {
      sent.current = { from, to };
      setLf(from);
      setLt(to);
    }
  }, [from, to]);

  const problem = (f, e) => {
    if (f && e && e < f) return 'order';
    if (maxYears && f && e && e > addYears(f, maxYears)) return 'long';
    return null;
  };
  const propagate = (f, e) => {
    if (problem(f, e)) return;
    // A report needs both ends; a list filter may have only one.
    if (requireBoth && (!f || !e)) return;
    sent.current = { from: f, to: e };
    onChange(f, e);
  };
  const err = problem(lf, lt);
  // Başlangıç's calendar stops at Bitiş, unless the overall maximum (e.g. today) is earlier.
  const endLimitsFrom = !!lt && (!max || lt <= max);
  const swap = () => {
    setLf(lt);
    setLt(lf);
    propagate(lt, lf);
  };

  return (
    <fieldset className={cx('range-f', className)}>
      {legend && <legend>{legend}</legend>}
      <div className="range-grid">
        <DateField
          label={D.from}
          name="from"
          value={lf}
          optional
          max={max}
          maxReason={maxReason}
          calendarMax={endLimitsFrom ? lt : undefined}
          calendarMaxReason={D.reasons.afterEnd}
          rangeFrom={lf}
          rangeTo={lt}
          prompt={D.pickFrom}
          onChange={(v) => {
            setLf(v);
            propagate(v, lt);
          }}
          onPicked={() => toRef.current?.open()}
        />
        <DateField
          ref={toRef}
          label={D.to}
          name="to"
          value={lt}
          optional
          max={max}
          maxReason={maxReason}
          calendarMin={lf || undefined}
          calendarMinReason={D.reasons.beforeStart}
          rangeFrom={lf}
          rangeTo={lt}
          prompt={D.pickTo}
          onChange={(v) => {
            setLt(v);
            propagate(lf, v);
          }}
        />
      </div>
      {err && (
        <p className="err-line" role="alert">
          ! {err === 'order' ? D.rangeOrder : D.maxRange(maxYears)}{' '}
          {err === 'order' && <button type="button" className="link-btn" onClick={swap}>{D.swap}</button>}
        </p>
      )}
      {!err && lf && lt && <p className="small">{D.rangeSummary(formatDate(lf), formatDate(lt), dayCount(lf, lt))}</p>}
    </fieldset>
  );
}

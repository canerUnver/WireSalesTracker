import { useEffect, useId, useRef } from 'react';
import { t } from '../i18n/tr.js';
import { Button } from './ui.jsx';

/**
 * Modal dialog: full screen on a phone, centred 560 px on desktop. Esc and "Vazgeç" close it and ask
 * "Girdiğiniz bilgiler silinsin mi?" when `dirty`.
 * @param {{title: string, onClose: () => void, dirty?: boolean, footer?: import('react').ReactNode, children: import('react').ReactNode}} props
 */
export function Sheet({ title, onClose, dirty, footer, children }) {
  const id = useId();
  const ref = useRef(null);
  const requestClose = () => {
    if (dirty && !window.confirm(t.common.discardConfirm)) return;
    onClose();
  };
  const closeRef = useRef(requestClose);
  closeRef.current = requestClose;

  useEffect(() => {
    const previous = document.activeElement;
    const first = ref.current?.querySelector('input,select,textarea,button:not([data-close])');
    first?.focus();
    const onKey = (e) => {
      if (e.key === 'Escape') closeRef.current();
      if (e.key === 'Tab' && ref.current) {
        const items = [...ref.current.querySelectorAll('a[href],button:not([disabled]),input:not([disabled]),select,textarea')];
        if (items.length === 0) return;
        const firstEl = items[0];
        const last = items[items.length - 1];
        if (e.shiftKey && document.activeElement === firstEl) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          firstEl.focus();
        }
      }
    };
    document.addEventListener('keydown', onKey);
    document.body.style.overflow = 'hidden';
    return () => {
      document.removeEventListener('keydown', onKey);
      document.body.style.overflow = '';
      previous?.focus?.();
    };
  }, []);

  return (
    <div className="overlay open">
      <div className="sheet" role="dialog" aria-modal="true" aria-labelledby={id} ref={ref}>
        <div className="sheet-h">
          <h2 id={id}>{title}</h2>
          <button type="button" className="icon-btn" data-close aria-label={t.sheet.close} onClick={requestClose}>
            ✕
          </button>
        </div>
        <div className="sheet-b">{children}</div>
        {footer !== undefined && (
          <div className="sheet-f">
            {footer}
          </div>
        )}
      </div>
    </div>
  );
}

/** Standard footer: primary submit + cancel. */
export function SheetFooter({ onCancel, busy, submitLabel = t.common.save, onSubmit, disabled, form }) {
  return (
    <>
      <Button variant="ghost" onClick={onCancel}>
        {t.common.cancel}
      </Button>
      <Button variant="primary" busy={busy} disabled={disabled} onClick={onSubmit} type={form ? 'submit' : 'button'} form={form}>
        {submitLabel}
      </Button>
    </>
  );
}

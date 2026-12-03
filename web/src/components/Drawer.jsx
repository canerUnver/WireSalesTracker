import { useEffect, useId, useRef } from 'react';
import { Link } from 'react-router-dom';
import { t } from '../i18n/tr.js';
import { Button } from './ui.jsx';

/**
 * Side panel of the list pattern (docs/features/web-redesign.md 3.4): fixed right, no backdrop, not modal, so the list
 * stays usable. Focus moves to the title when it opens; Esc closes (unless a sheet is open); Up/Down on the header
 * move to the previous/next row. Content is passed as children; `footer` holds the record's actions.
 * @param {{title: string, sub?: string, fullHref?: string, onClose: () => void, onPrev?: () => void, onNext?: () => void,
 *   footer?: import('react').ReactNode, children: import('react').ReactNode}} props
 */
export default function Drawer({ title, sub, fullHref, onClose, onPrev, onNext, footer, children }) {
  const id = useId();
  const titleRef = useRef(null);
  const closeRef = useRef(onClose);
  closeRef.current = onClose;

  useEffect(() => {
    titleRef.current?.focus({ preventScroll: true });
  }, []);

  useEffect(() => {
    const onKey = (e) => {
      if (e.key !== 'Escape') return;
      // A modal sheet or a popover handles its own Esc.
      if (document.querySelector('.overlay.open, .pop, .date-pop')) return;
      closeRef.current();
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, []);

  const onHeaderKey = (e) => {
    if (e.target.closest('a,button') && e.target !== titleRef.current) return;
    if (e.key === 'ArrowDown' && onNext) {
      e.preventDefault();
      onNext();
    } else if (e.key === 'ArrowUp' && onPrev) {
      e.preventDefault();
      onPrev();
    }
  };

  return (
    <aside className="drawer" role="dialog" aria-modal="false" aria-labelledby={id}>
      <header className="drawer-h" onKeyDown={onHeaderKey}>
        <div className="drawer-title">
          <h2 id={id} ref={titleRef} tabIndex={-1}>
            {title}
          </h2>
          {sub && <p className="small">{sub}</p>}
        </div>
        <div className="drawer-h-act">
          {fullHref && (
            <Link className="btn ghost sm" to={fullHref}>
              {t.drawer.full}
            </Link>
          )}
          <Button variant="ghost" small onClick={onClose}>
            {t.drawer.close} <span aria-hidden="true">✕</span>
          </Button>
        </div>
      </header>
      <div className="drawer-b">{children}</div>
      {footer && <footer className="drawer-f">{footer}</footer>}
    </aside>
  );
}

/** Section inside a drawer body: heading + content, separated by a line. */
export function DrawerSection({ title, children }) {
  return (
    <section className="drawer-sec">
      {title && <h3>{title}</h3>}
      {children}
    </section>
  );
}

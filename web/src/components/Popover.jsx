import { useEffect, useId, useRef, useState } from 'react';
import { Button } from './ui.jsx';

/**
 * Small popover anchored under its trigger (filters, menus). Closes on Esc and on a click outside, and returns focus
 * to the trigger. Render-prop `children({ close })`. `trigger({ ref, onClick, open, id })` renders the trigger.
 */
export function Popover({ trigger, children, label, role = 'dialog', width, align = 'left', className }) {
  const [open, setOpen] = useState(false);
  const wrap = useRef(null);
  const trig = useRef(null);
  const id = useId();
  const close = (refocus = true) => {
    setOpen(false);
    if (refocus) trig.current?.focus?.();
  };
  useEffect(() => {
    if (!open) return undefined;
    const onDown = (e) => {
      if (wrap.current && !wrap.current.contains(e.target)) setOpen(false);
    };
    const onKey = (e) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        close();
      }
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);
  return (
    <div className="pop-wrap" ref={wrap}>
      {trigger({ ref: trig, onClick: () => setOpen((o) => !o), open, id })}
      {open && (
        <div id={id} className={['pop', align === 'right' ? 'right' : '', className].filter(Boolean).join(' ')} role={role} aria-label={label} style={width ? { width } : undefined}>
          {children({ close })}
        </div>
      )}
    </div>
  );
}

/**
 * Button + popup menu of words (role="menu"): arrow keys move, Enter picks, Esc closes.
 * items: [{ key, label, onClick, hidden? }]
 */
export function MenuButton({ label, items, variant = 'menu', small = true, className }) {
  const visible = items.filter((i) => !i.hidden);
  if (visible.length === 0) return null;
  return (
    <Popover
      role="menu"
      label={label}
      trigger={({ ref, onClick, open, id }) => (
        <Button ref={ref} variant={variant} small={small} className={className} aria-haspopup="menu" aria-expanded={open} aria-controls={open ? id : undefined} onClick={onClick}>
          {label}
        </Button>
      )}
    >
      {({ close }) => <MenuItems items={visible} close={close} />}
    </Popover>
  );
}

function MenuItems({ items, close }) {
  const ref = useRef(null);
  useEffect(() => {
    ref.current?.querySelector('button')?.focus();
  }, []);
  const onKey = (e) => {
    if (!['ArrowDown', 'ArrowUp'].includes(e.key)) return;
    e.preventDefault();
    const btns = [...ref.current.querySelectorAll('button')];
    const i = btns.indexOf(document.activeElement);
    btns[(i + (e.key === 'ArrowDown' ? 1 : -1) + btns.length) % btns.length]?.focus();
  };
  return (
    <div ref={ref} onKeyDown={onKey}>
      {items.map((it) => (
        <button
          key={it.key}
          type="button"
          role="menuitem"
          className="menu-item"
          onClick={() => {
            close(false);
            it.onClick();
          }}
        >
          {it.label}
        </button>
      ))}
    </div>
  );
}

import { Link } from 'react-router-dom';
import { label, t } from '../i18n/tr.js';

/**
 * Where a quote is in its life (docs/features/web-redesign.md 5.1). Four steps: Taslak, Gönderildi, Pazarlık and a final step.
 * It shows stages, not history: a quote that went from SENT to WON still shows step 3 as done. Not clickable.
 * `compact`: one line "Adım 2 / 4 · Gönderildi" and a thin 4-segment bar (phone, drawer).
 * Returns the step model too (see `stageModel`) so tests can check the mapping.
 */
export function stageModel(status) {
  // state per step: 'done' | 'current' | 'future' | 'skipped'; final: { tone, text } | null
  const s = ['future', 'future', 'future'];
  let fin = null;
  switch (status) {
    case 'DRAFT':
      s[0] = 'current';
      break;
    case 'SENT':
      s[0] = 'done';
      s[1] = 'current';
      break;
    case 'NEGOTIATING':
      s[0] = 'done';
      s[1] = 'done';
      s[2] = 'current';
      break;
    case 'WON':
      s.fill('done');
      fin = { tone: 'won', text: `✓ ${label('quoteStatus', 'WON')}`, plain: label('quoteStatus', 'WON') };
      break;
    case 'LOST':
      s.fill('done');
      fin = { tone: 'lost', text: label('quoteStatus', 'LOST') };
      break;
    case 'EXPIRED':
      s.fill('done');
      fin = { tone: 'lost', text: label('quoteStatus', 'EXPIRED') };
      break;
    case 'NOT_QUOTED':
      s[0] = 'done';
      s[1] = 'skipped';
      s[2] = 'skipped';
      fin = { tone: 'grey', text: label('quoteStatus', 'NOT_QUOTED') };
      break;
    case 'SUPERSEDED':
      s.fill('done');
      fin = { tone: 'grey', text: label('quoteStatus', 'SUPERSEDED') };
      break;
    default:
      break;
  }
  const current = fin ? 4 : s.indexOf('current') + 1;
  return { steps: s, final: fin, current };
}

export function StageBar({ status, compact, revisions }) {
  const m = stageModel(status);
  const names = t.stage.steps;
  const latest = status === 'SUPERSEDED' && revisions?.length ? [...revisions].sort((a, b) => b.revisionNo - a.revisionNo)[0] : null;
  const currentName = m.final ? m.final.text.replace('✓ ', '') : names[m.current - 1];
  if (compact) {
    return (
      <div className="stage-compact">
        <p className="stage-step">{t.stage.stepOf(m.current, currentName)}</p>
        <div className="seg4" aria-hidden="true">
          {[0, 1, 2].map((i) => (
            <span key={i} className={`seg ${m.steps[i]}`} />
          ))}
          <span className={`seg fin ${m.final ? m.final.tone : 'future'}`} />
        </div>
        {latest && <Link to={`/quotes/${latest.id}`}>{t.stage.toCurrent}</Link>}
      </div>
    );
  }
  return (
    <div className="stage-wrap">
      <ol className="stage" role="list">
        {names.map((n, i) => (
          <li key={n} className={`st ${m.steps[i]}`} aria-current={m.steps[i] === 'current' ? 'step' : undefined}>
            {m.steps[i] === 'done' ? `✓ ${n}` : n}
          </li>
        ))}
        <li className={`st fin ${m.final ? m.final.tone : 'future'}`} aria-current={undefined}>
          {m.final ? m.final.text : t.stage.final}
        </li>
      </ol>
      {latest && <Link to={`/quotes/${latest.id}`}>{t.stage.toCurrent}</Link>}
    </div>
  );
}

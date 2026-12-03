import { Link } from 'react-router-dom';
import { useAuth } from '../../lib/auth.jsx';
import { t } from '../../i18n/tr.js';
import { PageHeader } from '../../components/ui.jsx';

const CARDS = [
  { key: 'weekly', to: '/reports/weekly' },
  { key: 'missed', to: '/reports/missed' },
  { key: 'won', to: '/reports/won' },
  { key: 'targets', to: '/reports/targets' },
  { key: 'reps', to: '/reports/reps' },
  { key: 'pipeline', to: '/reports/pipeline' },
  { key: 'followUp', to: '/reports/follow-up' },
  { key: 'reorder', to: '/reports/reorder' },
  { key: 'orders', to: '/reports/orders' },
];

/** S11-S18 hub: eight big cards, each with the plain question it answers. No numbers (one screen, one job). */
export default function ReportsHub() {
  const { user } = useAuth();
  return (
    <div>
      <PageHeader title={t.reports.title} />
      <div className="hub">
        {CARDS.map((c, i) => {
          const card = t.reports.cards[c.key];
          const question = c.key === 'reps' && user.role === 'REP' ? card.qRep : card.q;
          return (
            <Link key={c.key} to={c.to}>
              <span className="no" aria-hidden="true">{i + 1}</span>
              <span className="grow">
                <strong>{card.title}</strong>
                <br />
                <span className="q">{question}</span>
              </span>
              <span className="arrow" aria-hidden="true">›</span>
            </Link>
          );
        })}
      </div>
    </div>
  );
}

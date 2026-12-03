import { Link } from 'react-router-dom';
import { useAuth } from '../lib/auth.jsx';
import { label, t } from '../i18n/tr.js';
import { Button, Card, PageHeader } from '../components/ui.jsx';

/** S20. Hesabım. Phase 2 admin links ("Yönetim") are hidden until those screens exist. */
export default function Account() {
  const { user, logout } = useAuth();
  return (
    <div className="page-narrow">
      <PageHeader title={t.titles.account} />
      <Card as="div">
        <dl className="kv">
          <dt>{t.account.name}</dt>
          <dd>{user.fullName}</dd>
          <dt>{t.account.email}</dt>
          <dd>{user.email}</dd>
          <dt>{t.account.role}</dt>
          <dd>{label('role', user.role)}</dd>
        </dl>
        <div className="row-btns mt">
          <Link className="btn secondary" to="/change-password">
            {t.account.changePassword}
          </Link>
          <Button variant="danger" onClick={logout}>
            {t.auth.logout}
          </Button>
        </div>
      </Card>
    </div>
  );
}

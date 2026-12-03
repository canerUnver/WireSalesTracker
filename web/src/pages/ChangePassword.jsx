import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../lib/auth.jsx';
import { getRefreshToken, post } from '../lib/api.js';
import { describeError } from '../lib/errors.js';
import { t } from '../i18n/tr.js';
import { Button, Card, ErrorBanner, Field, PageHeader, TextInput, useToast } from '../components/ui.jsx';

/** S2. Change password: forced after the first login / reset (no navigation), or opened from Hesabım. */
export default function ChangePassword() {
  const { user, reloadUser, logout } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const forced = user.mustChangePassword;
  const [cur, setCur] = useState('');
  const [pw1, setPw1] = useState('');
  const [pw2, setPw2] = useState('');
  const [errors, setErrors] = useState({});
  const [apiError, setApiError] = useState(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    const errs = {};
    if (!cur) errs.cur = t.auth.required;
    if (pw1.length < 10) errs.pw1 = t.auth.min10;
    if (pw1 !== pw2) errs.pw2 = t.auth.mismatch;
    setErrors(errs);
    if (Object.keys(errs).length) return;
    setBusy(true);
    setApiError(null);
    try {
      await post('/me/password', { currentPassword: cur, newPassword: pw1, refreshToken: getRefreshToken() });
      await reloadUser();
      toast(t.auth.passwordChanged);
      navigate('/today', { replace: true });
    } catch (err) {
      setApiError(err);
      const d = describeError(err);
      if (err.code === 'INVALID_CURRENT_PASSWORD') setErrors({ cur: d.message });
      setBusy(false);
    }
  };

  const form = (
    <form onSubmit={submit} noValidate>
      {forced && <p>{t.auth.changeIntro}</p>}
      <Field label={forced ? t.auth.currentPassword : t.auth.currentPasswordPlain} error={errors.cur} render={(p) => (
        <TextInput {...p} type="password" autoComplete="current-password" value={cur} onChange={(e) => setCur(e.target.value)} error={errors.cur} />
      )} />
      <Field label={t.auth.newPassword} error={errors.pw1} render={(p) => (
        <TextInput {...p} type="password" autoComplete="new-password" value={pw1} onChange={(e) => setPw1(e.target.value)} error={errors.pw1} />
      )} />
      <Field label={t.auth.newPasswordAgain} error={errors.pw2} render={(p) => (
        <TextInput {...p} type="password" autoComplete="new-password" value={pw2} onChange={(e) => setPw2(e.target.value)} error={errors.pw2} />
      )} />
      {apiError && apiError.code !== 'INVALID_CURRENT_PASSWORD' && <ErrorBanner error={apiError} />}
      <div className="row-btns">
        <Button type="submit" variant="primary" busy={busy}>
          {t.auth.savePassword}
        </Button>
        {forced && (
          <Button variant="ghost" onClick={logout}>
            {t.auth.logout}
          </Button>
        )}
      </div>
    </form>
  );

  if (forced) {
    return (
      <div className="login-wrap">
        <main className="login" style={{ maxWidth: 440 }}>
          <div className="brand"><span className="wordmark">{t.appName}</span></div>
          <Card as="div">
            <h1 style={{ fontSize: 22, marginTop: 0 }}>{t.auth.changeTitle}</h1>
            {form}
          </Card>
        </main>
      </div>
    );
  }
  return (
    <div className="page-narrow">
      <PageHeader title={t.titles.changePassword} />
      <Card as="div">{form}</Card>
    </div>
  );
}

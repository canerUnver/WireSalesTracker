import { useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../lib/auth.jsx';
import { describeError } from '../lib/errors.js';
import { t } from '../i18n/tr.js';
import { Banner, Button, Card, Field, Loading, TextInput } from '../components/ui.jsx';

/** S1. Login. After login: forced password change, else the wanted route, else /today. */
export default function Login() {
  const { status, login, sessionMessage, retryStartup } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPw, setShowPw] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [missing, setMissing] = useState({});

  if (status === 'loading') {
    return (
      <div className="login-wrap">
        <div className="login">
          <Loading rows={3} />
        </div>
      </div>
    );
  }
  if (status === 'error') {
    return (
      <div className="login-wrap">
        <div className="login">
          <Card>
            <div className="state" role="alert">
              <p>{t.auth.startupError}</p>
              <Button variant="primary" onClick={retryStartup}>
                {t.common.retry}
              </Button>
            </div>
          </Card>
        </div>
      </div>
    );
  }
  if (status === 'authed') return <Navigate to="/today" replace />;

  const submit = async (e) => {
    e.preventDefault();
    if (busy) return;
    // F24: the button is always enabled; an empty field says what is missing.
    const miss = {};
    if (!email.trim()) miss.email = t.auth.emailRequired;
    if (!password) miss.password = t.auth.passwordRequired;
    setMissing(miss);
    if (Object.keys(miss).length) return;
    setBusy(true);
    setError(null);
    try {
      const user = await login(email.trim(), password);
      const wanted = location.state?.from;
      navigate(user.mustChangePassword ? '/change-password' : wanted || '/today', { replace: true });
    } catch (err) {
      setError(describeError(err));
      // The email keeps its value; the password is cleared when it was wrong.
      if (err?.code === 'INVALID_CREDENTIALS') setPassword('');
      setBusy(false);
    }
  };

  return (
    <div className="login-wrap">
      <main className="login">
        <div className="brand"><span className="wordmark">{t.appName}</span></div>
        <Card as="div">
          <h1 style={{ fontSize: 22, marginTop: 0 }}>{t.auth.loginTitle}</h1>
          {sessionMessage && !error && <Banner tone="info">{sessionMessage}</Banner>}
          <form onSubmit={submit} noValidate>
            <Field label={t.auth.email} error={missing.email} render={(p) => (
              <TextInput {...p} type="email" autoComplete="username" autoCapitalize="none" value={email} onChange={(e) => { setEmail(e.target.value); setMissing((m) => ({ ...m, email: undefined })); }} />
            )} />
            <Field label={t.auth.password} error={missing.password} render={(p) => (
              <div style={{ display: 'flex', gap: 8 }}>
                <TextInput {...p} type={showPw ? 'text' : 'password'} autoComplete="current-password" value={password} onChange={(e) => { setPassword(e.target.value); setMissing((m) => ({ ...m, password: undefined })); }} />
                <Button variant="ghost" onClick={() => setShowPw((v) => !v)} aria-pressed={showPw}>
                  {showPw ? t.auth.hidePassword : t.auth.showPassword}
                </Button>
              </div>
            )} />
            {error && (
              <Banner tone="error">{error.message}</Banner>
            )}
            <Button type="submit" variant="primary" block busy={busy} busyText={t.auth.submitting}>
              {t.auth.submit}
            </Button>
          </form>
          <p className="small mt">{t.auth.forgot}</p>
        </Card>
      </main>
    </div>
  );
}

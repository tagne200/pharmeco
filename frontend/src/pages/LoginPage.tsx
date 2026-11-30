import { useState, type FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router';
import { useTranslation } from 'react-i18next';
import { LogIn } from 'lucide-react';
import { useAuth } from '../auth/AuthContext';
import { Button, Field, Notice, errorText } from '../components/ui';
import { DemoBanner } from '../components/Layout';
import { LanguageSwitch } from '../components/LanguageSwitch';

const DEMO_ACCOUNTS = [
  { username: 'stock.alpha', role: 'CENTER_MANAGER' },
  { username: 'stock.gamma', role: 'CENTER_MANAGER' },
  { username: 'district.a', role: 'DISTRICT_MANAGER' },
  { username: 'admin.demo', role: 'ADMIN' },
] as const;

export function LoginPage() {
  const { t } = useTranslation();
  const { user, login, expired } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<unknown>(null);
  const [submitting, setSubmitting] = useState(false);

  const from = (location.state as { from?: string } | null)?.from ?? '/';
  if (user) return <Navigate to={from} replace />;

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    try {
      await login(username.trim(), password);
      navigate(from, { replace: true });
    } catch (err) {
      setError(err);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="login-shell">
      <DemoBanner />
      <main id="main" className="login-main">
        <div className="login-card card">
          <div className="login-top">
            <div className="brand brand-lg">
              <img src="/favicon.svg" alt="" width={36} height={36} />
              <span>{t('app.name')}</span>
            </div>
            <LanguageSwitch compact />
          </div>
          <p className="muted">{t('app.tagline')}</p>
          <h1>{t('login.title')}</h1>
          <p className="muted">{t('login.subtitle')}</p>
          {expired && <Notice tone="warn">{t('login.expired')}</Notice>}
          {error != null && <Notice tone="danger">{errorText(t, error)}</Notice>}
          <form className="stack" onSubmit={onSubmit}>
            <Field label={t('login.username')} required>
              <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username"
                autoCapitalize="none" spellCheck={false} />
            </Field>
            <Field label={t('login.password')} required>
              <input type="password" value={password} onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password" />
            </Field>
            <Button type="submit" variant="primary" loading={submitting} icon={<LogIn className="icon" aria-hidden />}>
              {submitting ? t('login.submitting') : t('login.submit')}
            </Button>
          </form>
          <section className="demo-accounts" aria-labelledby="demo-title">
            <h2 id="demo-title">{t('login.demoAccounts')}</h2>
            <ul>
              {DEMO_ACCOUNTS.map((a) => (
                <li key={a.username}>
                  <button type="button" className="link-btn" onClick={() => setUsername(a.username)}
                    aria-label={t('login.useAccount', { username: a.username })}>
                    <code>{a.username}</code>
                  </button>
                  <span className="muted"> — {t(`role.${a.role}`)}</span>
                </li>
              ))}
            </ul>
            <p className="field-hint">{t('login.demoHint')}</p>
          </section>
        </div>
      </main>
    </div>
  );
}

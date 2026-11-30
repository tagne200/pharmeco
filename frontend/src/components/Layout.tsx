import { NavLink, Outlet } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  Building2, ClipboardList, CloudOff, LayoutDashboard, LogOut, Map, RefreshCw, Settings, ShieldAlert, Upload,
} from 'lucide-react';
import { useAuth, useUser } from '../auth/AuthContext';
import { useOffline } from '../offline/OfflineContext';
import { Button } from './ui';
import { LanguageSwitch } from './LanguageSwitch';

export function DemoBanner() {
  const { t } = useTranslation();
  return (
    <div className="demo-banner" role="note">
      <ShieldAlert className="icon" aria-hidden />
      <span>{t('app.demoBanner')}</span>
    </div>
  );
}

function OfflineBanner() {
  const { t } = useTranslation();
  const { online, queue, syncing, lastReport, sync } = useOffline();
  const pending = queue.length;
  if (online && !syncing && pending === 0 && !lastReport) return null;
  return (
    <div className={`offline-banner ${online ? 'offline-banner-online' : ''}`} role="status" aria-live="polite">
      {!online && (<><CloudOff className="icon" aria-hidden /><span>{t('offline.banner')}</span></>)}
      {online && syncing && (<><RefreshCw className="icon spin" aria-hidden /><span>{t('offline.syncing')}</span></>)}
      {online && !syncing && lastReport && (lastReport.synced + lastReport.duplicates + lastReport.conflicts > 0) && (
        <span>{t('offline.report', { ...lastReport })}</span>
      )}
      {pending > 0 && (
        <NavLink to="/pending" className="offline-link">{t('offline.pendingCount', { count: pending })}</NavLink>
      )}
      {online && !syncing && queue.some((q) => q.status === 'PENDING') && (
        <Button variant="ghost" onClick={() => void sync()} icon={<Upload className="icon" aria-hidden />}>
          {t('offline.syncNow')}
        </Button>
      )}
    </div>
  );
}

export function Layout() {
  const { t } = useTranslation();
  const user = useUser();
  const { logout } = useAuth();
  const { queue } = useOffline();

  const items = [
    { to: '/', label: t('nav.dashboard'), Icon: LayoutDashboard, end: true },
    { to: '/centers', label: t('nav.centers'), Icon: Building2 },
    { to: '/requests', label: t('nav.requests'), Icon: ClipboardList },
    ...(user.role !== 'CENTER_MANAGER' ? [{ to: '/district', label: t('nav.district'), Icon: Map }] : []),
    ...(user.role === 'ADMIN' ? [{ to: '/admin', label: t('nav.admin'), Icon: Settings }] : []),
    ...(user.role === 'CENTER_MANAGER' ? [{ to: '/pending', label: t('nav.pending'), Icon: CloudOff, badge: queue.length }] : []),
  ];

  return (
    <div className="app-shell">
      <a href="#main" className="skip-link">{t('app.skip')}</a>
      <DemoBanner />
      <OfflineBanner />
      <div className="app-body">
        <nav className="sidebar" aria-label={t('nav.main')}>
          <div className="brand">
            <img src="/favicon.svg" alt="" width={28} height={28} />
            <span>{t('app.name')}</span>
          </div>
          <ul>
            {items.map(({ to, label, Icon, end, badge }) => (
              <li key={to}>
                <NavLink to={to} end={end} className={({ isActive }) => `nav-link ${isActive ? 'nav-active' : ''}`}>
                  <Icon className="icon" aria-hidden />
                  <span>{label}</span>
                  {badge ? <span className="nav-count" aria-label={t('offline.pendingCount', { count: badge })}>{badge}</span> : null}
                </NavLink>
              </li>
            ))}
          </ul>
          <div className="sidebar-footer">
            <p className="user-chip">
              <strong>{user.displayName}</strong>
              <span>{t(`role.${user.role}`)}</span>
            </p>
            <LanguageSwitch />
            <Button variant="ghost" onClick={logout} icon={<LogOut className="icon" aria-hidden />}>{t('nav.logout')}</Button>
          </div>
        </nav>
        <header className="topbar">
          <div className="brand">
            <img src="/favicon.svg" alt="" width={24} height={24} />
            <span>{t('app.name')}</span>
          </div>
          <div className="topbar-actions">
            <LanguageSwitch compact />
            <button type="button" className="icon-btn" onClick={logout} aria-label={t('nav.logout')}>
              <LogOut className="icon" aria-hidden />
            </button>
          </div>
        </header>
        <main id="main" className="content" tabIndex={-1}>
          <Outlet />
        </main>
        <nav className="bottom-nav" aria-label={t('nav.main')}>
          {items.map(({ to, label, Icon, end, badge }) => (
            <NavLink key={to} to={to} end={end} className={({ isActive }) => `bottom-link ${isActive ? 'nav-active' : ''}`}>
              <Icon className="icon" aria-hidden />
              <span>{label}</span>
              {badge ? <span className="nav-count">{badge}</span> : null}
            </NavLink>
          ))}
        </nav>
      </div>
    </div>
  );
}

import type { ReactNode } from 'react';
import { Navigate, Route, Routes, useLocation } from 'react-router';
import { useTranslation } from 'react-i18next';
import { useAuth } from './auth/AuthContext';
import type { Role } from './api/types';
import { Layout } from './components/Layout';
import { AccessDenied } from './components/QueryView';
import { EmptyState, Loading } from './components/ui';
import { AdminPage } from './pages/AdminPage';
import { CenterStockPage } from './pages/CenterStockPage';
import { CentersPage } from './pages/CentersPage';
import { DashboardPage } from './pages/DashboardPage';
import { DistrictPage } from './pages/DistrictPage';
import { LoginPage } from './pages/LoginPage';
import { PendingPage } from './pages/PendingPage';
import { ProductPage } from './pages/ProductPage';
import { RequestDetailPage } from './pages/RequestDetailPage';
import { RequestsPage } from './pages/RequestsPage';

function RequireAuth({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth();
  const location = useLocation();
  if (loading) return <div className="content"><Loading /></div>;
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  return <>{children}</>;
}

/** Masquage côté interface uniquement : le backend applique les mêmes règles (403). */
function RequireRole({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { user } = useAuth();
  return user && roles.includes(user.role) ? <>{children}</> : <AccessDenied />;
}

function NotFound() {
  const { t } = useTranslation();
  return <EmptyState title={t('common.notFound')} action={<a className="btn btn-secondary" href="/">{t('common.backHome')}</a>} />;
}

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAuth><Layout /></RequireAuth>}>
        <Route index element={<DashboardPage />} />
        <Route path="centers" element={<CentersPage />} />
        <Route path="centers/:centerId" element={<CenterStockPage />} />
        <Route path="centers/:centerId/products/:productId" element={<ProductPage />} />
        <Route path="requests" element={<RequestsPage />} />
        <Route path="requests/:requestId" element={<RequestDetailPage />} />
        <Route path="district" element={<RequireRole roles={['DISTRICT_MANAGER', 'ADMIN']}><DistrictPage /></RequireRole>} />
        <Route path="admin" element={<RequireRole roles={['ADMIN']}><AdminPage /></RequireRole>} />
        <Route path="pending" element={<RequireRole roles={['CENTER_MANAGER']}><PendingPage /></RequireRole>} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}

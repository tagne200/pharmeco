import type { ReactNode } from 'react';
import type { UseQueryResult } from '@tanstack/react-query';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import { Lock } from 'lucide-react';
import { ApiError } from '../api/client';
import { EmptyState, ErrorState, Loading } from './ui';

export function AccessDenied() {
  const { t } = useTranslation();
  return (
    <EmptyState icon={<Lock className="icon empty-icon" aria-hidden />} title={t('common.accessDenied')}
      hint={t('common.accessDeniedHint')} action={<Link className="btn btn-secondary" to="/">{t('common.backHome')}</Link>} />
  );
}

/** Rend les états chargement / erreur / accès refusé d'une requête, puis le contenu. */
export function QueryView<T>({ query, children, rows }:
  { query: UseQueryResult<T>; children: (data: T) => ReactNode; rows?: number }) {
  if (query.isPending) return <Loading rows={rows} />;
  if (query.isError) {
    if (query.error instanceof ApiError && query.error.status === 403) return <AccessDenied />;
    return <ErrorState error={query.error} onRetry={() => void query.refetch()} />;
  }
  return <>{children(query.data)}</>;
}

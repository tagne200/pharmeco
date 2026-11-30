import { useState } from 'react';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import { CircleCheck } from 'lucide-react';
import { api } from '../api/client';
import { useAnomalies, useApiMutation, useDashboard } from '../api/queries';
import type { AlertType, Anomaly } from '../api/types';
import { useUser } from '../auth/AuthContext';
import { QueryView } from '../components/QueryView';
import { Badge, Button, Card, EmptyState, Field, Modal, Notice, PageHeader, Toast, errorText } from '../components/ui';
import { formatDateTime } from '../lib/format';
import { AlertList } from './DashboardPage';

function ResolveModal({ anomaly, onClose, onDone }: { anomaly: Anomaly | null; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const [resolution, setResolution] = useState('');
  const mutation = useApiMutation(() => api(`/api/anomalies/${anomaly?.id}/resolve`, { method: 'POST', body: { resolution } }));
  return (
    <Modal open={anomaly !== null} onClose={onClose} title={t('district.resolve')}>
      <form className="stack" onSubmit={(e) => {
        e.preventDefault();
        mutation.mutate(undefined, { onSuccess: () => { setResolution(''); onDone(t('district.resolved')); } });
      }}>
        {anomaly && <Notice tone="info" title={t(`anomaly.categories.${anomaly.category}`)}>{anomaly.description}</Notice>}
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        <Field label={t('district.resolution')} required>
          <textarea rows={2} maxLength={1000} value={resolution} onChange={(e) => setResolution(e.target.value)} />
        </Field>
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending} disabled={!resolution.trim()}>{t('district.resolve')}</Button>
        </div>
      </form>
    </Modal>
  );
}

export function DistrictPage() {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const dashboard = useDashboard();
  const anomalies = useAnomalies(undefined, 'OPEN');
  const [centerFilter, setCenterFilter] = useState('');
  const [typeFilter, setTypeFilter] = useState<AlertType | ''>('');
  const [resolving, setResolving] = useState<Anomaly | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  return (
    <>
      <PageHeader title={t('district.title')} subtitle={t('district.subtitle')} />
      <QueryView query={dashboard} rows={6}>
        {(d) => (
          <div className="stack-lg">
            <Card title={t('district.table')}>
              <div className="table-wrap">
                <table className="table table-cards">
                  <thead>
                    <tr>
                      <th scope="col">{t('common.center')}</th>
                      <th scope="col" className="num">{t('dashboard.kpiOut')}</th>
                      <th scope="col" className="num">{t('dashboard.kpiLow')}</th>
                      <th scope="col" className="num">{t('dashboard.kpiExpiring')}</th>
                      <th scope="col" className="num">{t('dashboard.kpiExpired')}</th>
                      <th scope="col" className="num">{t('district.submitted')}</th>
                      <th scope="col" className="num">{t('district.anomalies')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {d.centers.map((c) => (
                      <tr key={c.centerId}>
                        <td data-label={t('common.center')}>
                          <Link to={`/centers/${c.centerId}`} className="strong-link">{c.centerName}</Link>
                          <div className="muted small">{c.districtName}</div>
                        </td>
                        <td data-label={t('dashboard.kpiOut')} className={`num ${c.outOfStock ? 'text-danger' : ''}`}>{c.outOfStock}</td>
                        <td data-label={t('dashboard.kpiLow')} className={`num ${c.lowStock ? 'text-warn' : ''}`}>{c.lowStock}</td>
                        <td data-label={t('dashboard.kpiExpiring')} className={`num ${c.expiringLots ? 'text-warn' : ''}`}>{c.expiringLots}</td>
                        <td data-label={t('dashboard.kpiExpired')} className={`num ${c.expiredLots ? 'text-danger' : ''}`}>{c.expiredLots}</td>
                        <td data-label={t('district.submitted')} className="num">
                          {c.submittedRequests > 0
                            ? <Link to={`/requests?status=SUBMITTED`}>{c.submittedRequests}</Link> : 0}
                        </td>
                        <td data-label={t('district.anomalies')} className="num">{c.openAnomalies}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
            <Card title={t('district.consolidated')}>
              <div className="filters">
                <Field label={t('common.center')}>
                  <select value={centerFilter} onChange={(e) => setCenterFilter(e.target.value)}>
                    <option value="">{t('common.all')}</option>
                    {d.centers.map((c) => <option key={c.centerId} value={c.centerId}>{c.centerName}</option>)}
                  </select>
                </Field>
                <Field label={t('common.type')}>
                  <select value={typeFilter} onChange={(e) => setTypeFilter(e.target.value as AlertType | '')}>
                    <option value="">{t('common.all')}</option>
                    {(['OUT_OF_STOCK', 'EXPIRED', 'LOW_STOCK', 'EXPIRING_SOON'] as const).map((x) =>
                      <option key={x} value={x}>{t(`alertType.${x}`)}</option>)}
                  </select>
                </Field>
              </div>
              <AlertList showCenter
                alerts={d.alerts.filter((a) => (!centerFilter || a.centerId === centerFilter) && (!typeFilter || a.type === typeFilter))} />
            </Card>
            <Card title={t('district.openAnomalies')}>
              <QueryView query={anomalies}>
                {(list) => list.length === 0 ? (
                  <EmptyState icon={<CircleCheck className="icon empty-icon ok" aria-hidden />} title={t('district.noAnomalies')} />
                ) : (
                  <ul className="alert-list">
                    {list.map((a) => (
                      <li key={a.id} className="alert-item">
                        <Badge tone="warn">{t(`anomaly.categories.${a.category}`)}</Badge>
                        <div className="alert-main">
                          <strong>{a.centerName}{a.productName ? ` · ${a.productName}` : ''}</strong>
                          <span>{a.description}</span>
                          <span className="muted small">{a.reportedByName} · {formatDateTime(a.reportedAt, i18n.language)}</span>
                        </div>
                        {(user.role === 'DISTRICT_MANAGER' || user.role === 'ADMIN') && (
                          <Button className="btn-sm" onClick={() => setResolving(a)}>{t('district.resolve')}</Button>
                        )}
                      </li>
                    ))}
                  </ul>
                )}
              </QueryView>
            </Card>
          </div>
        )}
      </QueryView>
      <ResolveModal anomaly={resolving} onClose={() => setResolving(null)} onDone={(m) => { setResolving(null); setToast(m); }} />
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import { CircleCheck, CircleSlash, ClipboardList, Clock, Flag, Hourglass, TriangleAlert } from 'lucide-react';
import { useDashboard } from '../api/queries';
import type { Alert, Dashboard } from '../api/types';
import { useUser } from '../auth/AuthContext';
import { AlertTypeBadge, RiskBadge } from '../components/badges';
import { QueryView } from '../components/QueryView';
import { Card, EmptyState, PageHeader } from '../components/ui';
import { formatDate, formatNumber } from '../lib/format';

function Kpis({ data }: { data: Dashboard }) {
  const { t } = useTranslation();
  const k = data.kpis;
  const items = [
    { label: t('dashboard.kpiOut'), value: k.outOfStock, tone: 'danger', Icon: CircleSlash },
    { label: t('dashboard.kpiLow'), value: k.lowStock, tone: 'warn', Icon: TriangleAlert },
    { label: t('dashboard.kpiExpiring'), value: k.expiringLots, tone: 'warn', Icon: Clock },
    { label: t('dashboard.kpiExpired'), value: k.expiredLots, tone: 'danger', Icon: Hourglass },
    { label: t('dashboard.kpiRequests'), value: k.pendingRequests, tone: 'info', Icon: ClipboardList },
    { label: t('dashboard.kpiAnomalies'), value: k.openAnomalies, tone: 'info', Icon: Flag },
  ];
  return (
    <ul className="kpis">
      {items.map(({ label, value, tone, Icon }) => (
        <li key={label} className={`kpi ${value > 0 ? `kpi-${tone}` : ''}`}>
          <Icon className="icon kpi-icon" aria-hidden />
          <span className="kpi-value">{value}</span>
          <span className="kpi-label">{label}</span>
        </li>
      ))}
    </ul>
  );
}

export function AlertList({ alerts, showCenter }: { alerts: Alert[]; showCenter: boolean }) {
  const { t, i18n } = useTranslation();
  const user = useUser();
  if (alerts.length === 0) {
    return <EmptyState icon={<CircleCheck className="icon empty-icon ok" aria-hidden />} title={t('dashboard.noAlerts')} />;
  }
  const lowForCenter = (centerId: string) =>
    alerts.filter((a) => a.centerId === centerId && (a.type === 'LOW_STOCK' || a.type === 'OUT_OF_STOCK'));
  return (
    <ul className="alert-list">
      {alerts.map((a, i) => (
        <li key={`${a.type}-${a.centerId}-${a.productId}-${a.lotId ?? i}`} className="alert-item">
          <AlertTypeBadge type={a.type} />
          <div className="alert-main">
            <Link to={`/centers/${a.centerId}/products/${a.productId}`} className="alert-title">{a.productName}</Link>
            <span className="muted">
              {showCenter && <>{a.centerName} · </>}
              {a.lotNumber
                ? t('dashboard.alertLot', { lot: a.lotNumber, qty: formatNumber(a.quantity, i18n.language), unit: a.unit, date: formatDate(a.expiryDate, i18n.language) })
                : a.threshold != null
                  ? t('dashboard.alertQty', { qty: formatNumber(a.quantity, i18n.language), unit: a.unit, threshold: a.threshold })
                  : t('dashboard.alertQtyNoThreshold', { qty: formatNumber(a.quantity, i18n.language), unit: a.unit })}
            </span>
          </div>
          {user.role === 'CENTER_MANAGER' && (a.type === 'LOW_STOCK' || a.type === 'OUT_OF_STOCK') && (
            <Link className="btn btn-ghost btn-sm"
              to={`/requests?create=1&products=${lowForCenter(a.centerId).map((x) => x.productId).join(',')}`}>
              {t('dashboard.createRequest')}
            </Link>
          )}
        </li>
      ))}
    </ul>
  );
}

export function DashboardPage() {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const query = useDashboard();
  return (
    <>
      <PageHeader title={t('dashboard.title')} subtitle={t('dashboard.subtitle')} />
      <QueryView query={query} rows={6}>
        {(data) => (
          <div className="stack-lg">
            <Kpis data={data} />
            <div className="grid-main">
              <Card title={`${t('dashboard.alerts')} (${data.alerts.length})`}>
                <AlertList alerts={data.alerts} showCenter={user.role !== 'CENTER_MANAGER'} />
              </Card>
              <Card title={t('dashboard.highRisk')}>
                <p className="field-hint">{t('dashboard.highRiskHint', { days: data.riskWindowDays })}</p>
                {data.highRisk.length === 0 ? (
                  <EmptyState icon={<CircleCheck className="icon empty-icon ok" aria-hidden />} title={t('dashboard.noHighRisk')} />
                ) : (
                  <ul className="alert-list">
                    {data.highRisk.slice(0, 8).map((r) => (
                      <li key={`${r.centerId}-${r.productId}`} className="alert-item">
                        <RiskBadge level={r.risk.level} />
                        <div className="alert-main">
                          <Link to={`/centers/${r.centerId}/products/${r.productId}`} className="alert-title">{r.productName}</Link>
                          <span className="muted">
                            {user.role !== 'CENTER_MANAGER' && <>{r.centerName} · </>}
                            {formatNumber(r.quantity, i18n.language)} {r.unit} · {t('risk.cover', { count: r.risk.daysOfCover })}
                          </span>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </Card>
            </div>
          </div>
        )}
      </QueryView>
    </>
  );
}

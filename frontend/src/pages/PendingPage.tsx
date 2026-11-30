import { useTranslation } from 'react-i18next';
import { CircleCheck, Upload } from 'lucide-react';
import { useOffline } from '../offline/OfflineContext';
import { NotSyncedBadge } from '../components/badges';
import { Badge, Button, Card, EmptyState, Notice, PageHeader } from '../components/ui';
import { formatDateTime } from '../lib/format';

export function PendingPage() {
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const { queue, online, syncing, sync, confirmDuplicate, discard, lastReport } = useOffline();

  return (
    <>
      <PageHeader title={t('offline.title')} subtitle={t('offline.subtitle')}
        actions={queue.some((q) => q.status === 'PENDING') && (
          <Button variant="primary" loading={syncing} disabled={!online} icon={<Upload className="icon" aria-hidden />}
            onClick={() => void sync()}>{t('offline.syncNow')}</Button>
        )} />
      {!online && <Notice tone="warn">{t('offline.banner')}</Notice>}
      {lastReport && <Notice tone="info">{t('offline.report', { ...lastReport })}</Notice>}
      {queue.length === 0 ? (
        <EmptyState icon={<CircleCheck className="icon empty-icon ok" aria-hidden />} title={t('offline.empty')} />
      ) : (
        <ul className="stack">
          {queue.map((q) => (
            <li key={q.input.clientRequestId}>
              <Card>
                <div className="pending-item">
                  <div className="stack-sm">
                    <div className="badge-row">
                      <NotSyncedBadge />
                      {q.status === 'DUPLICATE' && <Badge tone="warn">{t('movement.duplicateTitle')}</Badge>}
                      {q.status === 'CONFLICT' && <Badge tone="danger">{t(`errors.${q.errorCode ?? 'UNKNOWN'}`, { available: '?', detail: q.errorDetail })}</Badge>}
                    </div>
                    <strong>{t(`movementType.${q.input.type}`)} · {q.display.productName} · {q.input.quantity} {q.display.unit}</strong>
                    <span className="muted">{q.display.centerName} · {t('common.lot')} {q.display.lotNumber} · {formatDateTime(q.input.occurredAt, lang)}</span>
                    <span className="muted small">{t('offline.queuedAt', { date: formatDateTime(q.queuedAt, lang) })}</span>
                    {q.status === 'DUPLICATE' && <p className="small">{t('offline.duplicateHint')}</p>}
                    {q.status === 'CONFLICT' && <p className="small">{t('offline.conflictHint')} {q.errorDetail}</p>}
                  </div>
                  <div className="pending-actions">
                    {q.status === 'DUPLICATE' && (
                      <Button variant="primary" disabled={!online} onClick={() => void confirmDuplicate(q.input.clientRequestId)}>
                        {t('offline.confirmDuplicate')}
                      </Button>
                    )}
                    {q.status !== 'PENDING' && (
                      <Button variant="danger" onClick={() => discard(q.input.clientRequestId)}>{t('offline.discard')}</Button>
                    )}
                  </div>
                </div>
              </Card>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}

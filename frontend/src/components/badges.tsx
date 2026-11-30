import { useTranslation } from 'react-i18next';
import {
  CircleCheck, CircleSlash, CircleX, Clock, CloudOff, FileCheck, FilePen, Hourglass, PackageCheck, Send,
  TriangleAlert,
} from 'lucide-react';
import type { AlertType, ExpiryStatus, RequestStatus, RiskLevel, StockStatus } from '../api/types';
import { Badge } from './ui';

export function StockStatusBadge({ status }: { status: StockStatus }) {
  const { t } = useTranslation();
  switch (status) {
    case 'OUT_OF_STOCK':
      return <Badge tone="danger" icon={<CircleSlash className="icon" aria-hidden />}>{t('status.OUT_OF_STOCK')}</Badge>;
    case 'LOW':
      return <Badge tone="warn" icon={<TriangleAlert className="icon" aria-hidden />}>{t('status.LOW')}</Badge>;
    default:
      return <Badge tone="ok" icon={<CircleCheck className="icon" aria-hidden />}>{t('status.OK')}</Badge>;
  }
}

export function ExpiryBadge({ status, days }: { status: ExpiryStatus; days?: number }) {
  const { t } = useTranslation();
  if (status === 'EXPIRED') {
    return <Badge tone="danger" icon={<Hourglass className="icon" aria-hidden />}>{t('status.EXPIRED')}</Badge>;
  }
  if (status === 'EXPIRING_SOON') {
    return (
      <Badge tone="warn" icon={<Clock className="icon" aria-hidden />}>
        {days === 0 ? t('status.EXPIRING_TODAY') : t('status.EXPIRING_SOON', { count: days ?? 0 })}
      </Badge>
    );
  }
  return <Badge tone="ok" icon={<CircleCheck className="icon" aria-hidden />}>{t('status.OK')}</Badge>;
}

export function AlertTypeBadge({ type }: { type: AlertType }) {
  const { t } = useTranslation();
  const map = {
    OUT_OF_STOCK: { tone: 'danger', Icon: CircleSlash },
    EXPIRED: { tone: 'danger', Icon: Hourglass },
    LOW_STOCK: { tone: 'warn', Icon: TriangleAlert },
    EXPIRING_SOON: { tone: 'warn', Icon: Clock },
  } as const;
  const { tone, Icon } = map[type];
  return <Badge tone={tone} icon={<Icon className="icon" aria-hidden />}>{t(`alertType.${type}`)}</Badge>;
}

export function RequestStatusBadge({ status }: { status: RequestStatus }) {
  const { t } = useTranslation();
  const map = {
    DRAFT: { tone: 'neutral', Icon: FilePen },
    SUBMITTED: { tone: 'info', Icon: Send },
    APPROVED: { tone: 'ok', Icon: FileCheck },
    REJECTED: { tone: 'danger', Icon: CircleX },
    RECEIVED: { tone: 'ok', Icon: PackageCheck },
  } as const;
  const { tone, Icon } = map[status];
  return <Badge tone={tone} icon={<Icon className="icon" aria-hidden />}>{t(`requestStatus.${status}`)}</Badge>;
}

export function RiskBadge({ level }: { level: RiskLevel }) {
  const { t } = useTranslation();
  const tone = level === 'HIGH' ? 'danger' : level === 'MEDIUM' ? 'warn' : 'ok';
  const Icon = level === 'HIGH' ? TriangleAlert : level === 'MEDIUM' ? Clock : CircleCheck;
  return <Badge tone={tone} icon={<Icon className="icon" aria-hidden />}>{t(`risk.${level}`)}</Badge>;
}

export function NotSyncedBadge() {
  const { t } = useTranslation();
  return <Badge tone="info" icon={<CloudOff className="icon" aria-hidden />}>{t('status.NOT_SYNCED')}</Badge>;
}

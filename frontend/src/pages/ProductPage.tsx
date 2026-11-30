import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { ArrowDownToLine, ArrowLeft, ArrowUpFromLine, Info, Link2, SlidersHorizontal, Undo2 } from 'lucide-react';
import { useMovements, useProductDetail, useProducts, type MovementFilters } from '../api/queries';
import type { Movement, MovementType, RiskEstimate } from '../api/types';
import { useUser } from '../auth/AuthContext';
import { useOffline } from '../offline/OfflineContext';
import { ExpiryBadge, NotSyncedBadge, RiskBadge, StockStatusBadge } from '../components/badges';
import { MovementForm } from '../components/MovementForm';
import { QueryView } from '../components/QueryView';
import { Badge, Button, Card, EmptyState, Field, PageHeader, Pagination, Toast } from '../components/ui';
import { formatDate, formatDateTime, formatNumber } from '../lib/format';

export function RiskPanel({ risk, windowDays, unit }: { risk?: RiskEstimate; windowDays: number; unit: string }) {
  const { t } = useTranslation();
  return (
    <div className="risk-panel">
      <h3><Info className="icon" aria-hidden /> {t('risk.title')}</h3>
      {risk ? (
        <>
          <p><RiskBadge level={risk.level} /> <strong>{t('risk.cover', { count: risk.daysOfCover })}</strong></p>
          <p className="small">{t('risk.basis', {
            count: risk.outMovementCount, qty: risk.consumedQuantity, unit, days: risk.windowDays,
            avg: risk.averageDailyConsumption,
          })}</p>
        </>
      ) : <p className="small">{t('risk.none', { days: windowDays })}</p>}
      <p className="small disclaimer">{t('risk.disclaimer')}</p>
    </div>
  );
}

const TYPE_ICON = { IN: ArrowDownToLine, OUT: ArrowUpFromLine, ADJUSTMENT: SlidersHorizontal } as const;

function MovementTypeLabel({ type }: { type: MovementType }) {
  const { t } = useTranslation();
  const Icon = TYPE_ICON[type];
  return <Badge tone={type === 'IN' ? 'ok' : type === 'OUT' ? 'info' : 'neutral'} icon={<Icon className="icon" aria-hidden />}>{t(`movementType.${type}`)}</Badge>;
}

/** Historique filtrable des mouvements (centre, produit, type, période) + saisies non synchronisées. */
export function MovementHistory({ centerId, productId, title, onCorrect, pageSize = 20 }:
  { centerId: string; productId?: string; title: string; onCorrect?: (m: Movement) => void; pageSize?: number }) {
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const { queue } = useOffline();
  const [filters, setFilters] = useState<MovementFilters>({ centerId, productId, page: 0, size: pageSize });
  const query = useMovements(filters);
  const pending = queue.filter((q) => q.input.centerId === centerId && (!productId || q.input.productId === productId));
  const set = (patch: Partial<MovementFilters>) => setFilters((f) => ({ ...f, ...patch, page: patch.page ?? 0 }));

  return (
    <Card title={title}>
      <div className="filters">
        <Field label={t('common.type')}>
          <select value={filters.type ?? ''} onChange={(e) => set({ type: e.target.value as MovementType | '' })}>
            <option value="">{t('common.all')}</option>
            {(['IN', 'OUT', 'ADJUSTMENT'] as const).map((x) => <option key={x} value={x}>{t(`movementType.${x}`)}</option>)}
          </select>
        </Field>
        <Field label={t('common.from')}>
          <input type="date" value={filters.from ?? ''} onChange={(e) => set({ from: e.target.value })} />
        </Field>
        <Field label={t('common.to')}>
          <input type="date" value={filters.to ?? ''} onChange={(e) => set({ to: e.target.value })} />
        </Field>
      </div>
      {pending.length > 0 && (
        <ul className="pending-inline">
          {pending.map((p) => (
            <li key={p.input.clientRequestId}>
              <NotSyncedBadge /> {t(`movementType.${p.input.type}`)} · {p.display.productName} · {p.input.quantity} {p.display.unit}
              {' '}· {t('common.lot')} {p.display.lotNumber} · {formatDateTime(p.input.occurredAt, lang)}
            </li>
          ))}
        </ul>
      )}
      <QueryView query={query}>
        {(page) => page.items.length === 0 ? (
          <EmptyState title={t('product.noMovements')} />
        ) : (
          <>
            <div className="table-wrap">
              <table className="table table-cards">
                <thead>
                  <tr>
                    <th scope="col">{t('common.date')}</th>
                    <th scope="col">{t('common.type')}</th>
                    {!productId && <th scope="col">{t('common.product')}</th>}
                    <th scope="col">{t('common.lot')}</th>
                    <th scope="col" className="num">{t('common.quantity')}</th>
                    <th scope="col">{t('common.by')}</th>
                    <th scope="col">{t('common.reason')}</th>
                    {onCorrect && <th scope="col"><span className="sr-only">{t('common.actions')}</span></th>}
                  </tr>
                </thead>
                <tbody>
                  {page.items.map((m) => (
                    <tr key={m.id}>
                      <td data-label={t('common.date')}>{formatDateTime(m.occurredAt, lang)}</td>
                      <td data-label={t('common.type')}>
                        <MovementTypeLabel type={m.type} />
                        {m.recordedOffline && <div className="muted small">{t('product.offlineRecorded')}</div>}
                      </td>
                      {!productId && <td data-label={t('common.product')}>{m.productName}</td>}
                      <td data-label={t('common.lot')}>{m.lotNumber}</td>
                      <td data-label={t('common.quantity')} className={`num ${m.quantity < 0 ? 'neg' : 'pos'}`}>
                        {m.quantity > 0 ? '+' : '−'}{formatNumber(Math.abs(m.quantity), lang)} <span className="muted small">{m.unit}</span>
                      </td>
                      <td data-label={t('common.by')}>{m.recordedByName}</td>
                      <td data-label={t('common.reason')}>
                        {m.reason ?? '—'}
                        {m.correctsMovementId && (
                          <div className="muted small"><Link2 className="icon" aria-hidden /> {t('product.corrects')}</div>
                        )}
                      </td>
                      {onCorrect && (
                        <td>
                          <Button variant="ghost" className="btn-sm" icon={<Undo2 className="icon" aria-hidden />}
                            onClick={() => onCorrect(m)}>{t('product.correct')}</Button>
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pagination page={page.page} size={page.size} total={page.total} onPage={(p) => set({ page: p })} />
          </>
        )}
      </QueryView>
    </Card>
  );
}

export function ProductPage() {
  const { centerId = '', productId = '' } = useParams();
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const user = useUser();
  const detail = useProductDetail(centerId, productId);
  const products = useProducts();
  const [form, setForm] = useState<{ type?: MovementType; correction?: Movement } | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const isOperator = user.role === 'CENTER_MANAGER' && user.centerId === centerId;

  return (
    <QueryView query={detail} rows={6}>
      {(d) => (
        <>
          <PageHeader
            back={<Link to={`/centers/${centerId}`} className="back-link"><ArrowLeft className="icon" aria-hidden />{d.centerName}</Link>}
            title={d.stock.productName}
            subtitle={`${d.stock.productCode} · ${d.stock.category}`}
            actions={isOperator && (
              <>
                <Button variant="primary" icon={<ArrowDownToLine className="icon" aria-hidden />} onClick={() => setForm({ type: 'IN' })}>{t('product.entry')}</Button>
                <Button variant="primary" icon={<ArrowUpFromLine className="icon" aria-hidden />} onClick={() => setForm({ type: 'OUT' })}>{t('product.exit')}</Button>
                <Button icon={<SlidersHorizontal className="icon" aria-hidden />} onClick={() => setForm({ type: 'ADJUSTMENT' })}>{t('product.adjust')}</Button>
              </>
            )}
          />
          <div className="stack-lg">
            <div className="grid-main">
              <Card>
                <dl className="stats">
                  <div><dt>{t('common.quantity')}</dt><dd className="big">{formatNumber(d.stock.quantity, lang)} <span className="muted small">{d.stock.unit}</span></dd></div>
                  <div><dt>{t('common.threshold')}</dt><dd>{d.stock.threshold ?? t('common.noThreshold')}</dd></div>
                  <div><dt>{t('common.status')}</dt><dd><StockStatusBadge status={d.stock.status} /></dd></div>
                </dl>
              </Card>
              <Card><RiskPanel risk={d.stock.risk} windowDays={d.stock.risk?.windowDays ?? 30} unit={d.stock.unit} /></Card>
            </div>
            <Card title={t('product.lots')}>
              {d.lots.length === 0 ? <EmptyState title={t('product.noLots')} /> : (
                <div className="table-wrap">
                  <table className="table table-cards">
                    <thead>
                      <tr>
                        <th scope="col">{t('common.lot')}</th>
                        <th scope="col">{t('common.expiry')}</th>
                        <th scope="col" className="num">{t('common.quantity')}</th>
                        <th scope="col">{t('common.status')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {d.lots.map((l) => (
                        <tr key={l.lotId} className={l.quantity <= 0 ? 'row-muted' : ''}>
                          <td data-label={t('common.lot')}><code>{l.lotNumber}</code></td>
                          <td data-label={t('common.expiry')}>{formatDate(l.expiryDate, lang)}</td>
                          <td data-label={t('common.quantity')} className="num">{formatNumber(l.quantity, lang)}</td>
                          <td data-label={t('common.status')}>
                            {l.quantity > 0 ? <ExpiryBadge status={l.expiryStatus} days={l.daysToExpiry} /> : '—'}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>
            <MovementHistory centerId={centerId} productId={productId} title={t('product.history')}
              onCorrect={isOperator ? (m) => setForm({ correction: m }) : undefined} />
          </div>
          {isOperator && (
            <MovementForm open={form !== null} centerId={centerId} centerName={d.centerName}
              products={products.data ?? []} initialProductId={productId} initialType={form?.type}
              correction={form?.correction} onClose={() => setForm(null)}
              onDone={(m) => { setForm(null); setToast(m); }} />
          )}
          <Toast message={toast} onDone={() => setToast(null)} />
        </>
      )}
    </QueryView>
  );
}

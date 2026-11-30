import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { ArrowLeft, Flag, Plus, SlidersHorizontal } from 'lucide-react';
import { api } from '../api/client';
import { useApiMutation, useCenter, useCenterStock, useProducts } from '../api/queries';
import type { AnomalyCategory, ProductStock, StockStatus } from '../api/types';
import { useUser } from '../auth/AuthContext';
import { StockStatusBadge } from '../components/badges';
import { MovementForm } from '../components/MovementForm';
import { QueryView } from '../components/QueryView';
import { Button, EmptyState, Field, Modal, Notice, PageHeader, Toast, errorText } from '../components/ui';
import { formatDate, formatNumber } from '../lib/format';
import { MovementHistory } from './ProductPage';

export function ThresholdModal({ centerId, product, onClose, onDone }:
  { centerId: string; product: ProductStock | null; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const [value, setValue] = useState('');
  const mutation = useApiMutation((min: number) =>
    api(`/api/centers/${centerId}/thresholds/${product?.productId}`, { method: 'PUT', body: { minQuantity: min } }));
  function submit(e: FormEvent) {
    e.preventDefault();
    const n = Number(value === '' ? product?.threshold ?? 0 : value);
    mutation.mutate(n, { onSuccess: () => { onDone(t('stock.thresholdSaved')); setValue(''); } });
  }
  return (
    <Modal open={product !== null} onClose={onClose} title={t('stock.thresholdTitle', { product: product?.productName ?? '' })}>
      <form className="stack" onSubmit={submit}>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        <Field label={`${t('stock.thresholdLabel')} (${product?.unit ?? ''})`} hint={t('stock.thresholdHint')} required>
          <input type="number" min={0} step={1} inputMode="numeric"
            value={value === '' ? String(product?.threshold ?? '') : value} onChange={(e) => setValue(e.target.value)} />
        </Field>
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}>{t('common.save')}</Button>
        </div>
      </form>
    </Modal>
  );
}

function AnomalyModal({ open, centerId, products, onClose, onDone }:
  { open: boolean; centerId: string; products: ProductStock[]; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const [category, setCategory] = useState<AnomalyCategory>('DAMAGED');
  const [productId, setProductId] = useState('');
  const [description, setDescription] = useState('');
  const mutation = useApiMutation(() => api('/api/anomalies', {
    method: 'POST', body: { centerId, productId: productId || undefined, category, description },
  }));
  return (
    <Modal open={open} onClose={onClose} title={t('anomaly.title')}>
      <form className="stack" onSubmit={(e) => {
        e.preventDefault();
        mutation.mutate(undefined, { onSuccess: () => { setDescription(''); onDone(t('anomaly.success')); } });
      }}>
        <Notice tone="info">{t('anomaly.hint')}</Notice>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        <Field label={t('anomaly.category')} required>
          <select value={category} onChange={(e) => setCategory(e.target.value as AnomalyCategory)}>
            {(['DAMAGED', 'COUNT_DISCREPANCY', 'EXPIRED', 'OTHER'] as const).map((c) =>
              <option key={c} value={c}>{t(`anomaly.categories.${c}`)}</option>)}
          </select>
        </Field>
        <Field label={`${t('common.product')} (${t('common.optional')})`}>
          <select value={productId} onChange={(e) => setProductId(e.target.value)}>
            <option value="">—</option>
            {products.map((p) => <option key={p.productId} value={p.productId}>{p.productName}</option>)}
          </select>
        </Field>
        <Field label={t('anomaly.description')} required>
          <textarea rows={3} minLength={5} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} />
        </Field>
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}
            disabled={description.trim().length < 5}>{t('anomaly.submit')}</Button>
        </div>
      </form>
    </Modal>
  );
}

export function CenterStockPage() {
  const { centerId = '' } = useParams();
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const user = useUser();
  const center = useCenter(centerId);
  const stock = useCenterStock(centerId);
  const products = useProducts();
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<StockStatus | ''>('');
  const [movementOpen, setMovementOpen] = useState(false);
  const [anomalyOpen, setAnomalyOpen] = useState(false);
  const [thresholdFor, setThresholdFor] = useState<ProductStock | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  const isOperator = user.role === 'CENTER_MANAGER' && user.centerId === centerId;
  const canEditThreshold = user.role === 'ADMIN' || user.role === 'DISTRICT_MANAGER';

  return (
    <>
      <PageHeader
        back={<Link to="/centers" className="back-link"><ArrowLeft className="icon" aria-hidden />{t('nav.centers')}</Link>}
        title={center.data?.name ?? t('stock.title')}
        subtitle={center.data ? `${center.data.code} · ${center.data.districtName}` : undefined}
        actions={isOperator && (
          <>
            <Button variant="primary" icon={<Plus className="icon" aria-hidden />} onClick={() => setMovementOpen(true)}>
              {t('stock.newMovement')}
            </Button>
            <Button icon={<Flag className="icon" aria-hidden />} onClick={() => setAnomalyOpen(true)}>
              {t('stock.reportAnomaly')}
            </Button>
          </>
        )}
      />
      <QueryView query={stock} rows={8}>
        {(rows) => {
          const q = search.trim().toLowerCase();
          const filtered = rows.filter((r) =>
            (!q || r.productName.toLowerCase().includes(q) || r.productCode.toLowerCase().includes(q))
            && (!status || r.status === status));
          return (
            <div className="stack-lg">
              <div className="filters">
                <Field label={t('stock.searchLabel')}>
                  <input type="search" value={search} onChange={(e) => setSearch(e.target.value)} />
                </Field>
                <Field label={t('stock.statusFilter')}>
                  <select value={status} onChange={(e) => setStatus(e.target.value as StockStatus | '')}>
                    <option value="">{t('common.all')}</option>
                    <option value="OUT_OF_STOCK">{t('status.OUT_OF_STOCK')}</option>
                    <option value="LOW">{t('status.LOW')}</option>
                    <option value="OK">{t('status.OK')}</option>
                  </select>
                </Field>
              </div>
              {filtered.length === 0 ? (
                <EmptyState title={t('common.noResults')} hint={t('common.noResultsHint')}
                  action={<Button onClick={() => { setSearch(''); setStatus(''); }}>{t('common.resetFilters')}</Button>} />
              ) : (
                <div className="table-wrap">
                  <table className="table table-cards">
                    <thead>
                      <tr>
                        <th scope="col">{t('common.product')}</th>
                        <th scope="col" className="num">{t('common.quantity')}</th>
                        <th scope="col" className="num">{t('common.threshold')}</th>
                        <th scope="col">{t('common.status')}</th>
                        <th scope="col">{t('stock.nextExpiry')}</th>
                        <th scope="col">{t('stock.cover')}</th>
                        {canEditThreshold && <th scope="col"><span className="sr-only">{t('common.actions')}</span></th>}
                      </tr>
                    </thead>
                    <tbody>
                      {filtered.map((r) => (
                        <tr key={r.productId}>
                          <td data-label={t('common.product')}>
                            <Link to={`/centers/${centerId}/products/${r.productId}`} className="strong-link">{r.productName}</Link>
                            <div className="muted small">{r.productCode} · {r.category}</div>
                          </td>
                          <td data-label={t('common.quantity')} className="num">{formatNumber(r.quantity, lang)} <span className="muted small">{r.unit}</span></td>
                          <td data-label={t('common.threshold')} className="num">{r.threshold ?? <span className="muted">{t('common.noThreshold')}</span>}</td>
                          <td data-label={t('common.status')}><StockStatusBadge status={r.status} /></td>
                          <td data-label={t('stock.nextExpiry')}>
                            {formatDate(r.nextExpiry, lang)}
                            {r.expiringLots + r.expiredLots > 0 && (
                              <div className="text-warn small">{t('stock.lotsAlert', { count: r.expiringLots + r.expiredLots })}</div>
                            )}
                          </td>
                          <td data-label={t('stock.cover')}>
                            {r.risk ? t('stock.coverDays', { count: r.risk.daysOfCover }) : '—'}
                          </td>
                          {canEditThreshold && (
                            <td>
                              <Button variant="ghost" className="btn-sm" icon={<SlidersHorizontal className="icon" aria-hidden />}
                                onClick={() => setThresholdFor(r)}>
                                {t('common.threshold')}
                              </Button>
                            </td>
                          )}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
              <MovementHistory centerId={centerId} title={t('stock.history')} pageSize={10} />
              <AnomalyModal open={anomalyOpen} centerId={centerId} products={rows} onClose={() => setAnomalyOpen(false)}
                onDone={(m) => { setAnomalyOpen(false); setToast(m); }} />
            </div>
          );
        }}
      </QueryView>
      {isOperator && (
        <MovementForm open={movementOpen} centerId={centerId} centerName={center.data?.name ?? ''}
          products={products.data ?? []} onClose={() => setMovementOpen(false)}
          onDone={(m) => { setMovementOpen(false); setToast(m); }} />
      )}
      <ThresholdModal centerId={centerId} product={thresholdFor} onClose={() => setThresholdFor(null)}
        onDone={(m) => { setThresholdFor(null); setToast(m); }} />
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

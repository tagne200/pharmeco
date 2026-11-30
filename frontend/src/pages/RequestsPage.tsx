import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { Plus, Trash2 } from 'lucide-react';
import { api, newId } from '../api/client';
import { useApiMutation, useCenters, useProducts, useRequests, type RequestFilters } from '../api/queries';
import type { RequestDetail, RequestStatus } from '../api/types';
import { useUser } from '../auth/AuthContext';
import { RequestStatusBadge } from '../components/badges';
import { QueryView } from '../components/QueryView';
import { Button, EmptyState, Field, Modal, Notice, PageHeader, errorText } from '../components/ui';
import { formatDateTime } from '../lib/format';

export interface LineDraft { productId: string; quantity: string }

/** Éditeur de lignes partagé entre création et modification d'un brouillon. */
export function LinesEditor({ lines, onChange }: { lines: LineDraft[]; onChange: (l: LineDraft[]) => void }) {
  const { t } = useTranslation();
  const products = useProducts();
  const all = products.data ?? [];
  return (
    <fieldset className="stack">
      <legend>{t('requests.lines')}</legend>
      {lines.map((line, i) => {
        const name = all.find((p) => p.id === line.productId)?.name ?? '';
        return (
          <div key={i} className="line-row">
            <Field label={t('common.product')}>
              <select value={line.productId}
                onChange={(e) => onChange(lines.map((l, j) => j === i ? { ...l, productId: e.target.value } : l))}>
                <option value="">—</option>
                {all.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
              </select>
            </Field>
            <Field label={t('common.quantity')}>
              <input type="number" min={1} step={1} inputMode="numeric" value={line.quantity}
                onChange={(e) => onChange(lines.map((l, j) => j === i ? { ...l, quantity: e.target.value } : l))} />
            </Field>
            <button type="button" className="icon-btn line-remove" aria-label={t('requests.removeLine', { product: name || '#' + (i + 1) })}
              onClick={() => onChange(lines.filter((_, j) => j !== i))}>
              <Trash2 className="icon" aria-hidden />
            </button>
          </div>
        );
      })}
      <Button icon={<Plus className="icon" aria-hidden />} onClick={() => onChange([...lines, { productId: '', quantity: '' }])}>
        {t('requests.addLine')}
      </Button>
    </fieldset>
  );
}

export function validateLines(lines: LineDraft[], t: (k: string) => string): string | null {
  const filled = lines.filter((l) => l.productId);
  if (filled.length === 0) return t('requests.linesRequired');
  if (new Set(filled.map((l) => l.productId)).size !== filled.length) return t('requests.duplicateProduct');
  if (filled.some((l) => !Number.isInteger(Number(l.quantity)) || Number(l.quantity) <= 0)) return t('movement.positive');
  return null;
}

function CreateRequestModal({ open, initialProducts, onClose }:
  { open: boolean; initialProducts: string[]; onClose: () => void }) {
  const { t } = useTranslation();
  const user = useUser();
  const navigate = useNavigate();
  const [clientRequestId] = useState(newId);
  const [note, setNote] = useState('');
  const [lines, setLines] = useState<LineDraft[]>(
    initialProducts.length ? initialProducts.map((p) => ({ productId: p, quantity: '' })) : [{ productId: '', quantity: '' }]);
  const [localError, setLocalError] = useState<string | null>(null);
  const mutation = useApiMutation(() => api<RequestDetail>('/api/replenishments', {
    method: 'POST',
    body: {
      clientRequestId, centerId: user.centerId, note: note || undefined,
      lines: lines.filter((l) => l.productId).map((l) => ({ productId: l.productId, quantity: Number(l.quantity) })),
    },
  }));
  function submit(e: FormEvent) {
    e.preventDefault();
    const err = validateLines(lines, t);
    setLocalError(err);
    if (!err) mutation.mutate(undefined, { onSuccess: (d) => navigate(`/requests/${d.id}`) });
  }
  return (
    <Modal open={open} onClose={onClose} title={t('requests.createTitle')} wide>
      <form className="stack" onSubmit={submit}>
        {initialProducts.length > 0 && <Notice tone="info">{t('requests.fromAlert')}</Notice>}
        {localError && <Notice tone="danger">{localError}</Notice>}
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        <LinesEditor lines={lines} onChange={setLines} />
        <Field label={`${t('requests.note')} (${t('common.optional')})`}>
          <textarea rows={2} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
        </Field>
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}>{t('requests.saveDraft')}</Button>
        </div>
      </form>
    </Modal>
  );
}

export function RequestsPage() {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const [params, setParams] = useSearchParams();
  const [filters, setFilters] = useState<RequestFilters>({
    status: (params.get('status') as RequestStatus | null) ?? '',
  });
  const query = useRequests(filters);
  const centers = useCenters();
  const createOpen = params.get('create') === '1' && user.role === 'CENTER_MANAGER';
  const initialProducts = (params.get('products') ?? '').split(',').filter(Boolean);
  const set = (patch: Partial<RequestFilters>) => setFilters((f) => ({ ...f, ...patch }));
  const statuses: RequestStatus[] = user.role === 'CENTER_MANAGER'
    ? ['DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RECEIVED']
    : ['SUBMITTED', 'APPROVED', 'REJECTED', 'RECEIVED'];

  return (
    <>
      <PageHeader title={t('requests.title')}
        actions={user.role === 'CENTER_MANAGER' && (
          <Button variant="primary" icon={<Plus className="icon" aria-hidden />}
            onClick={() => setParams({ create: '1' })}>{t('requests.new')}</Button>
        )} />
      <div className="filters">
        <Field label={t('common.status')}>
          <select value={filters.status ?? ''} onChange={(e) => set({ status: e.target.value as RequestStatus | '' })}>
            <option value="">{t('common.all')}</option>
            {statuses.map((s) => <option key={s} value={s}>{t(`requestStatus.${s}`)}</option>)}
          </select>
        </Field>
        {user.role !== 'CENTER_MANAGER' && (
          <Field label={t('common.center')}>
            <select value={filters.centerId ?? ''} onChange={(e) => set({ centerId: e.target.value || undefined })}>
              <option value="">{t('common.all')}</option>
              {(centers.data ?? []).map((c) => <option key={c.centerId} value={c.centerId}>{c.centerName}</option>)}
            </select>
          </Field>
        )}
        <Field label={t('common.from')}>
          <input type="date" value={filters.from ?? ''} onChange={(e) => set({ from: e.target.value })} />
        </Field>
        <Field label={t('common.to')}>
          <input type="date" value={filters.to ?? ''} onChange={(e) => set({ to: e.target.value })} />
        </Field>
      </div>
      <QueryView query={query}>
        {(rows) => rows.length === 0 ? (
          <EmptyState title={t('requests.empty')} hint={t('common.noResultsHint')}
            action={<Button onClick={() => setFilters({ status: '' })}>{t('common.resetFilters')}</Button>} />
        ) : (
          <div className="table-wrap">
            <table className="table table-cards">
              <thead>
                <tr>
                  <th scope="col">{t('requests.reference')}</th>
                  <th scope="col">{t('common.center')}</th>
                  <th scope="col">{t('common.status')}</th>
                  <th scope="col" className="num">{t('requests.lines')}</th>
                  <th scope="col">{t('requests.createdBy')}</th>
                  <th scope="col">{t('requests.updatedAt')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.id}>
                    <td data-label={t('requests.reference')}><Link to={`/requests/${r.id}`} className="strong-link">{r.reference}</Link></td>
                    <td data-label={t('common.center')}>{r.centerName}</td>
                    <td data-label={t('common.status')}><RequestStatusBadge status={r.status} /></td>
                    <td data-label={t('requests.lines')} className="num">{r.lineCount}</td>
                    <td data-label={t('requests.createdBy')}>{r.createdByName}</td>
                    <td data-label={t('requests.updatedAt')}>{formatDateTime(r.updatedAt, i18n.language)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </QueryView>
      {createOpen && (
        <CreateRequestModal open initialProducts={initialProducts} onClose={() => setParams({})} />
      )}
    </>
  );
}

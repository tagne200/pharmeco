import { useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { ArrowLeft, Check, PackageCheck, Pencil, Send, X } from 'lucide-react';
import { api } from '../api/client';
import { useApiMutation, useRequest } from '../api/queries';
import type { RequestDetail } from '../api/types';
import { RequestStatusBadge, StockStatusBadge } from '../components/badges';
import { QueryView } from '../components/QueryView';
import { Button, Card, Field, Modal, Notice, PageHeader, Toast, errorText } from '../components/ui';
import { formatDateTime, formatNumber, todayInDouala } from '../lib/format';
import { LinesEditor, validateLines, type LineDraft } from './RequestsPage';

type Dialog = 'edit' | 'approve' | 'reject' | 'receive' | null;

function ActionDialogs({ req, dialog, close, done }:
  { req: RequestDetail; dialog: Dialog; close: () => void; done: (m: string) => void }) {
  const { t } = useTranslation();
  const [comment, setComment] = useState('');
  const [approved, setApproved] = useState<Record<string, string>>({});
  const [lines, setLines] = useState<LineDraft[]>(req.lines.map((l) => ({ productId: l.productId, quantity: String(l.requestedQuantity) })));
  const [note, setNote] = useState(req.note ?? '');
  const [receipts, setReceipts] = useState(() => req.lines.map((l) => ({
    productId: l.productId, productName: l.productName, unit: l.unit,
    lotNumber: '', expiryDate: '', quantity: String(l.approvedQuantity ?? l.requestedQuantity),
  })));
  const [localError, setLocalError] = useState<string | null>(null);

  const mutation = useApiMutation(({ path, method, body }: { path: string; method: string; body: unknown }) =>
    api<RequestDetail>(`/api/replenishments/${req.id}${path}`, { method, body }));

  function run(path: string, method: string, body: unknown) {
    mutation.mutate({ path, method, body }, { onSuccess: () => done(t('requests.actionDone')) });
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (dialog === 'edit') {
      const err = validateLines(lines, t);
      if (err) { setLocalError(err); return; }
      run('', 'PUT', { note, lines: lines.filter((l) => l.productId).map((l) => ({ productId: l.productId, quantity: Number(l.quantity) })) });
    } else if (dialog === 'approve') {
      run('/approve', 'POST', {
        comment: comment || undefined,
        lines: req.lines.map((l) => ({ productId: l.productId, approvedQuantity: Number(approved[l.productId] ?? l.requestedQuantity) })),
      });
    } else if (dialog === 'reject') {
      if (comment.trim().length < 5) { setLocalError(t('errors.REASON_REQUIRED')); return; }
      run('/reject', 'POST', { comment });
    } else if (dialog === 'receive') {
      const filled = receipts.filter((r) => Number(r.quantity) > 0);
      if (filled.some((r) => !r.lotNumber.trim() || !r.expiryDate)) { setLocalError(t('movement.required')); return; }
      run('/receive', 'POST', {
        comment: comment || undefined,
        receipts: filled.map((r) => ({ productId: r.productId, lotNumber: r.lotNumber.trim(), expiryDate: r.expiryDate, quantity: Number(r.quantity) })),
      });
    }
  }

  const titles = { edit: t('common.edit'), approve: t('requests.approveTitle'), reject: t('requests.rejectTitle'), receive: t('requests.receiveTitle') };
  const confirmLabel = { edit: t('common.save'), approve: t('requests.approve'), reject: t('requests.reject'), receive: t('requests.receive') };

  return (
    <Modal open={dialog !== null} onClose={close} title={dialog ? titles[dialog] : ''} wide>
      {dialog && (
        <form className="stack" onSubmit={onSubmit}>
          {localError && <Notice tone="danger">{localError}</Notice>}
          {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
          {dialog === 'edit' && (
            <>
              <LinesEditor lines={lines} onChange={setLines} />
              <Field label={`${t('requests.note')} (${t('common.optional')})`}>
                <textarea rows={2} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
              </Field>
            </>
          )}
          {dialog === 'approve' && (
            <>
              <p className="muted">{t('requests.approveHint')}</p>
              {req.lines.map((l) => (
                <Field key={l.productId} label={`${l.productName} — ${t('requests.requested')} ${l.requestedQuantity} ${l.unit}`}>
                  <input type="number" min={0} step={1} inputMode="numeric"
                    value={approved[l.productId] ?? String(l.requestedQuantity)}
                    onChange={(e) => setApproved({ ...approved, [l.productId]: e.target.value })} />
                </Field>
              ))}
            </>
          )}
          {dialog === 'receive' && (
            <>
              <p className="muted">{t('requests.receiveHint')}</p>
              {receipts.map((r, i) => (
                <fieldset key={r.productId} className="receipt-row">
                  <legend>{r.productName}</legend>
                  <div className="grid-3">
                    <Field label={t('movement.lotNumber')}>
                      <input value={r.lotNumber} maxLength={64}
                        onChange={(e) => setReceipts(receipts.map((x, j) => j === i ? { ...x, lotNumber: e.target.value } : x))} />
                    </Field>
                    <Field label={t('movement.expiryDate')}>
                      <input type="date" min={todayInDouala()} value={r.expiryDate}
                        onChange={(e) => setReceipts(receipts.map((x, j) => j === i ? { ...x, expiryDate: e.target.value } : x))} />
                    </Field>
                    <Field label={`${t('requests.receivedQty')} (${r.unit})`}>
                      <input type="number" min={0} step={1} inputMode="numeric" value={r.quantity}
                        onChange={(e) => setReceipts(receipts.map((x, j) => j === i ? { ...x, quantity: e.target.value } : x))} />
                    </Field>
                  </div>
                </fieldset>
              ))}
            </>
          )}
          {dialog !== 'edit' && (
            <Field label={dialog === 'reject' ? t('common.reason') : `${t('common.comment')} (${t('common.optional')})`}
              hint={dialog === 'reject' ? t('requests.rejectHint') : undefined} required={dialog === 'reject'}>
              <textarea rows={2} maxLength={1000} value={comment} onChange={(e) => setComment(e.target.value)} />
            </Field>
          )}
          <div className="form-actions">
            <Button onClick={close}>{t('common.cancel')}</Button>
            <Button type="submit" variant={dialog === 'reject' ? 'danger' : 'primary'} loading={mutation.isPending}>
              {confirmLabel[dialog]}
            </Button>
          </div>
        </form>
      )}
    </Modal>
  );
}

export function RequestDetailPage() {
  const { requestId = '' } = useParams();
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const query = useRequest(requestId);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [toast, setToast] = useState<string | null>(null);
  const submit = useApiMutation(() => api(`/api/replenishments/${requestId}/submit`, { method: 'POST', body: {} }));

  return (
    <QueryView query={query}>
      {(req) => (
        <>
          <PageHeader
            back={<Link to="/requests" className="back-link"><ArrowLeft className="icon" aria-hidden />{t('requests.title')}</Link>}
            title={<>{req.reference} <RequestStatusBadge status={req.status} /></>}
            subtitle={`${req.centerName} · ${t('requests.createdBy')} ${req.createdByName} · ${formatDateTime(req.createdAt, lang)}`}
            actions={
              <>
                {req.allowedActions.includes('EDIT') && <Button icon={<Pencil className="icon" aria-hidden />} onClick={() => setDialog('edit')}>{t('common.edit')}</Button>}
                {req.allowedActions.includes('SUBMIT') && (
                  <Button variant="primary" icon={<Send className="icon" aria-hidden />} loading={submit.isPending}
                    onClick={() => submit.mutate(undefined, { onSuccess: () => setToast(t('requests.actionDone')) })}>
                    {t('requests.submit')}
                  </Button>
                )}
                {req.allowedActions.includes('APPROVE') && <Button variant="primary" icon={<Check className="icon" aria-hidden />} onClick={() => setDialog('approve')}>{t('requests.approve')}</Button>}
                {req.allowedActions.includes('REJECT') && <Button variant="danger" icon={<X className="icon" aria-hidden />} onClick={() => setDialog('reject')}>{t('requests.reject')}</Button>}
                {req.allowedActions.includes('RECEIVE') && <Button variant="primary" icon={<PackageCheck className="icon" aria-hidden />} onClick={() => setDialog('receive')}>{t('requests.receive')}</Button>}
              </>
            }
          />
          <div className="stack-lg">
            {submit.isError && <Notice tone="danger">{errorText(t, submit.error)}</Notice>}
            {req.allowedActions.length === 0 && <p className="muted">{t('requests.noActions')}</p>}
            {req.note && <Notice tone="info" title={t('requests.note')}>{req.note}</Notice>}
            <Card title={t('requests.lines')}>
              <div className="table-wrap">
                <table className="table table-cards">
                  <thead>
                    <tr>
                      <th scope="col">{t('common.product')}</th>
                      <th scope="col" className="num">{t('requests.currentStock')}</th>
                      <th scope="col">{t('common.status')}</th>
                      <th scope="col" className="num">{t('requests.requested')}</th>
                      <th scope="col" className="num">{t('requests.approved')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {req.lines.map((l) => (
                      <tr key={l.id}>
                        <td data-label={t('common.product')}>
                          <Link to={`/centers/${req.centerId}/products/${l.productId}`} className="strong-link">{l.productName}</Link>
                        </td>
                        <td data-label={t('requests.currentStock')} className="num">
                          {formatNumber(l.currentQuantity, lang)} {l.threshold != null && <span className="muted small">/ {l.threshold}</span>}
                        </td>
                        <td data-label={t('common.status')}>{l.stockStatus && <StockStatusBadge status={l.stockStatus} />}</td>
                        <td data-label={t('requests.requested')} className="num">{formatNumber(l.requestedQuantity, lang)} <span className="muted small">{l.unit}</span></td>
                        <td data-label={t('requests.approved')} className="num">{l.approvedQuantity != null ? formatNumber(l.approvedQuantity, lang) : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
            <Card title={t('requests.history')}>
              <ol className="timeline">
                {req.history.map((h, i) => (
                  <li key={i}>
                    <RequestStatusBadge status={h.toStatus} />
                    <div>
                      <p>{h.fromStatus
                        ? t('requests.historyChange', { from: t(`requestStatus.${h.fromStatus}`), to: t(`requestStatus.${h.toStatus}`), actor: h.actorName })
                        : t('requests.historyCreated', { actor: h.actorName })}</p>
                      <p className="muted small">{formatDateTime(h.changedAt, lang)}</p>
                      {h.comment && <blockquote>{h.comment}</blockquote>}
                    </div>
                  </li>
                ))}
              </ol>
            </Card>
            {req.receiptMovements.length > 0 && (
              <Card title={t('requests.receipts')}>
                <ul className="plain-list">
                  {req.receiptMovements.map((m) => (
                    <li key={m.id}>+{m.quantity} {m.unit} · {m.productName} · {t('common.lot')} <code>{m.lotNumber}</code> · {formatDateTime(m.occurredAt, lang)}</li>
                  ))}
                </ul>
              </Card>
            )}
          </div>
          <ActionDialogs key={`${req.id}-${req.version}-${dialog}`} req={req} dialog={dialog} close={() => setDialog(null)}
            done={(m) => { setDialog(null); setToast(m); }} />
          <Toast message={toast} onDone={() => setToast(null)} />
        </>
      )}
    </QueryView>
  );
}

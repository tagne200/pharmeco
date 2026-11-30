import { useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useQueryClient } from '@tanstack/react-query';
import { ArrowDownToLine, ArrowUpFromLine, SlidersHorizontal } from 'lucide-react';
import { ApiError, apiWithReplay, newId } from '../api/client';
import { useProductDetail } from '../api/queries';
import type { CreateMovementInput, Movement, MovementType, Product } from '../api/types';
import { useOffline } from '../offline/OfflineContext';
import { formatDate, fromDoualaInputValue, toDoualaInputValue, todayInDouala } from '../lib/format';
import { Button, Field, Modal, Notice, errorText } from './ui';

interface Props {
  open: boolean;
  centerId: string;
  centerName: string;
  products: Product[];
  initialProductId?: string;
  initialType?: MovementType;
  correction?: Movement;
  onClose: () => void;
  onDone: (message: string) => void;
}

const NEW_LOT = '__new__';

export function MovementForm(props: Props) {
  // Le contenu est remonté à chaque ouverture : identifiant client et champs repartent de zéro.
  return (
    <Modal open={props.open} onClose={props.onClose} wide
      title={props.correction ? <CorrectionTitle /> : <FormTitle />}>
      {props.open && <MovementFormBody {...props} />}
    </Modal>
  );
}

function FormTitle() {
  const { t } = useTranslation();
  return <>{t('movement.title')}</>;
}

function CorrectionTitle() {
  const { t } = useTranslation();
  return <>{t('movement.correctionTitle')}</>;
}

function MovementFormBody({ centerId, centerName, products, initialProductId, initialType, correction, onClose, onDone }: Props) {
  const { t, i18n } = useTranslation();
  const lang = i18n.language;
  const queryClient = useQueryClient();
  const offline = useOffline();

  const [clientRequestId] = useState(newId);
  const [type, setType] = useState<MovementType>(correction ? 'ADJUSTMENT' : initialType ?? 'OUT');
  const [productId, setProductId] = useState(correction?.productId ?? initialProductId ?? '');
  const [lotChoice, setLotChoice] = useState(correction?.lotId ?? '');
  const [lotNumber, setLotNumber] = useState('');
  const [expiryDate, setExpiryDate] = useState('');
  const [quantity, setQuantity] = useState(correction ? String(Math.abs(correction.quantity)) : '');
  const [direction, setDirection] = useState<1 | -1>(correction ? (correction.quantity > 0 ? -1 : 1) : -1);
  const [occurredAt, setOccurredAt] = useState(() => toDoualaInputValue(new Date()));
  const [reason, setReason] = useState('');
  const [step, setStep] = useState<'edit' | 'review'>('edit');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<unknown>(null);
  const [submitting, setSubmitting] = useState(false);

  const detail = useProductDetail(centerId, productId, Boolean(productId));
  const lots = useMemo(() => detail.data?.lots ?? [], [detail.data]);
  const product = products.find((p) => p.id === productId);
  const unit = product?.unit ?? '';
  const isNewLot = type === 'IN' && lotChoice === NEW_LOT;
  const selectedLot = lots.find((l) => l.lotId === lotChoice);
  const qty = Number(quantity);
  const signed = type === 'IN' ? qty : type === 'OUT' ? -qty : direction * qty;
  const available = selectedLot?.quantity ?? 0;

  const selectableLots = useMemo(() => {
    if (type === 'IN') return lots;
    if (type === 'OUT') return lots.filter((l) => l.quantity > 0);
    return lots;
  }, [lots, type]);

  function validate(): boolean {
    const e: Record<string, string> = {};
    if (!productId) e.product = t('movement.required');
    if (!lotChoice) e.lot = t('movement.required');
    if (isNewLot && !lotNumber.trim()) e.lotNumber = t('movement.required');
    if (isNewLot && !expiryDate) e.expiryDate = t('movement.required');
    if (!Number.isInteger(qty) || qty <= 0) e.quantity = t('movement.positive');
    else if (signed < 0 && selectedLot && -signed > available) e.quantity = t('movement.exceeds', { qty: available });
    if (type === 'ADJUSTMENT' && reason.trim().length < 5) e.reason = t('movement.reasonHint');
    if (!occurredAt) e.occurredAt = t('movement.required');
    setErrors(e);
    return Object.keys(e).length === 0;
  }

  function buildInput(): CreateMovementInput {
    return {
      clientRequestId,
      centerId,
      productId,
      type,
      quantity: type === 'ADJUSTMENT' ? signed : qty,
      lotId: isNewLot ? undefined : lotChoice,
      lotNumber: isNewLot ? lotNumber.trim() : undefined,
      expiryDate: isNewLot ? expiryDate : undefined,
      reason: reason.trim() || undefined,
      occurredAt: fromDoualaInputValue(occurredAt),
      correctsMovementId: correction?.id,
    };
  }

  function review(e: FormEvent) {
    e.preventDefault();
    setServerError(null);
    if (validate()) setStep('review');
  }

  async function submit() {
    const input = buildInput();
    const display = {
      productName: product?.name ?? '', unit, centerName,
      lotNumber: isNewLot ? lotNumber.trim() : selectedLot?.lotNumber ?? '',
    };
    if (!offline.online) {
      offline.add(input, display);
      onDone(t('movement.queued'));
      return;
    }
    setSubmitting(true);
    setServerError(null);
    try {
      const { replayed } = await apiWithReplay<Movement>('/api/movements', input);
      await queryClient.invalidateQueries();
      onDone(replayed ? t('movement.replayed') : t('movement.success'));
    } catch (err) {
      if (err instanceof ApiError && err.isNetwork) {
        offline.add(input, display);
        onDone(t('movement.queued'));
      } else {
        setServerError(err);
        setStep('edit');
      }
    } finally {
      setSubmitting(false);
    }
  }

  const typeOptions: { id: MovementType; Icon: typeof ArrowDownToLine }[] = [
    { id: 'IN', Icon: ArrowDownToLine },
    { id: 'OUT', Icon: ArrowUpFromLine },
    { id: 'ADJUSTMENT', Icon: SlidersHorizontal },
  ];

  if (step === 'review') {
    const summary = isNewLot
      ? t('movement.summaryNewLot', { qty, unit, lot: lotNumber.trim(), date: formatDate(expiryDate, lang) })
      : t('movement.summary', {
        type: t(`movementType.${type}`), qty: Math.abs(signed), unit,
        lot: selectedLot?.lotNumber ?? '', after: available + signed,
      });
    return (
      <div className="stack">
        <Notice tone="info" title={product?.name}>{summary}</Notice>
        {type === 'ADJUSTMENT' && <p><strong>{t('movement.reason')} :</strong> {reason}</p>}
        {!offline.online && <Notice tone="warn">{t('offline.banner')}</Notice>}
        <div className="form-actions">
          <Button onClick={() => setStep('edit')}>{t('movement.edit')}</Button>
          <Button variant="primary" loading={submitting} onClick={() => void submit()}>{t('movement.submit')}</Button>
        </div>
      </div>
    );
  }

  return (
    <form className="stack" onSubmit={review} noValidate>
      {correction && <Notice tone="info">{t('movement.correctionHint')}</Notice>}
      {serverError != null && <Notice tone="danger">{errorText(t, serverError)}</Notice>}

      {!correction && (
        <fieldset className="segmented">
          <legend>{t('movement.type')}</legend>
          {typeOptions.map(({ id, Icon }) => (
            <label key={id} className={`segment ${type === id ? 'segment-active' : ''}`}>
              <input type="radio" name="type" value={id} checked={type === id}
                onChange={() => { setType(id); setLotChoice(''); }} />
              <Icon className="icon" aria-hidden />
              {t(`movementType.${id}`)}
            </label>
          ))}
        </fieldset>
      )}

      <Field label={t('movement.product')} error={errors.product} required>
        <select value={productId} disabled={Boolean(correction)}
          onChange={(e) => { setProductId(e.target.value); setLotChoice(''); }}>
          <option value="">—</option>
          {products.map((p) => <option key={p.id} value={p.id}>{p.name} ({p.code})</option>)}
        </select>
      </Field>

      {productId && (
        <Field label={t('movement.lot')} error={errors.lot} required
          hint={selectedLot && type !== 'IN' ? t('movement.available', { qty: selectedLot.quantity, unit }) : undefined}>
          <select value={lotChoice} disabled={Boolean(correction)} onChange={(e) => setLotChoice(e.target.value)}>
            <option value="">{t('movement.chooseLot')}</option>
            {type === 'IN' && <option value={NEW_LOT}>+ {t('movement.newLot')}</option>}
            {selectableLots.map((l) => {
              const expired = l.expiryStatus === 'EXPIRED';
              return (
                <option key={l.lotId} value={l.lotId} disabled={type === 'OUT' && expired}>
                  {type === 'OUT' && expired
                    ? t('movement.lotExpiredOption', { lot: l.lotNumber })
                    : t('movement.lotOption', { lot: l.lotNumber, qty: l.quantity, unit, date: formatDate(l.expiryDate, lang) })}
                </option>
              );
            })}
          </select>
        </Field>
      )}

      {isNewLot && (
        <div className="grid-2">
          <Field label={t('movement.lotNumber')} error={errors.lotNumber} required>
            <input value={lotNumber} maxLength={64} autoComplete="off" onChange={(e) => setLotNumber(e.target.value)} />
          </Field>
          <Field label={t('movement.expiryDate')} error={errors.expiryDate} required>
            <input type="date" value={expiryDate} min={todayInDouala()} onChange={(e) => setExpiryDate(e.target.value)} />
          </Field>
        </div>
      )}

      {type === 'ADJUSTMENT' && (
        <fieldset className="segmented">
          <legend>{t('movement.direction')}</legend>
          {([1, -1] as const).map((d) => (
            <label key={d} className={`segment ${direction === d ? 'segment-active' : ''}`}>
              <input type="radio" name="direction" checked={direction === d} onChange={() => setDirection(d)} />
              {d === 1 ? t('movement.increase') : t('movement.decrease')}
            </label>
          ))}
        </fieldset>
      )}

      <div className="grid-2">
        <Field label={`${t('movement.quantity')}${unit ? ` (${unit})` : ''}`} error={errors.quantity} required>
          <input type="number" inputMode="numeric" min={1} step={1} value={quantity}
            onChange={(e) => setQuantity(e.target.value)} />
        </Field>
        <Field label={t('movement.occurredAt')} error={errors.occurredAt} required hint="Africa/Douala">
          <input type="datetime-local" value={occurredAt} max={toDoualaInputValue(new Date())}
            onChange={(e) => setOccurredAt(e.target.value)} />
        </Field>
      </div>

      <Field label={type === 'ADJUSTMENT' ? t('movement.reason') : `${t('movement.reason')} (${t('common.optional')})`}
        hint={type === 'ADJUSTMENT' ? t('movement.reasonHint') : undefined} error={errors.reason}
        required={type === 'ADJUSTMENT'}>
        <textarea rows={2} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
      </Field>

      <div className="form-actions">
        <Button onClick={onClose}>{t('common.cancel')}</Button>
        <Button type="submit" variant="primary">{t('movement.review')}</Button>
      </div>
    </form>
  );
}

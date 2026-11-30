import {
  cloneElement, isValidElement, useEffect, useId, useRef, type ButtonHTMLAttributes, type ReactElement, type ReactNode,
} from 'react';
import { useTranslation } from 'react-i18next';
import { CircleAlert, CircleCheck, Info, LoaderCircle, SearchX, TriangleAlert, X } from 'lucide-react';
import { ApiError } from '../api/client';

// ---- Bouton --------------------------------------------------------------------------------------

type Variant = 'primary' | 'secondary' | 'danger' | 'ghost';

export function Button({ variant = 'secondary', icon, loading, children, className = '', ...rest }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; icon?: ReactNode; loading?: boolean }) {
  return (
    <button type="button" {...rest} className={`btn btn-${variant} ${className}`} disabled={rest.disabled || loading}
      aria-busy={loading || undefined}>
      {loading ? <LoaderCircle className="icon spin" aria-hidden /> : icon}
      {children && <span>{children}</span>}
    </button>
  );
}

// ---- Carte et en-tête -------------------------------------------------------------------------

export function Card({ title, actions, children, className = '' }:
  { title?: ReactNode; actions?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <section className={`card ${className}`}>
      {(title || actions) && (
        <header className="card-header">
          {title && <h2 className="card-title">{title}</h2>}
          {actions && <div className="card-actions">{actions}</div>}
        </header>
      )}
      {children}
    </section>
  );
}

export function PageHeader({ title, subtitle, actions, back }:
  { title: ReactNode; subtitle?: ReactNode; actions?: ReactNode; back?: ReactNode }) {
  return (
    <div className="page-header">
      <div>
        {back}
        <h1>{title}</h1>
        {subtitle && <p className="muted">{subtitle}</p>}
      </div>
      {actions && <div className="page-actions">{actions}</div>}
    </div>
  );
}

// ---- Badge (texte + icône + couleur, jamais la couleur seule) ---------------------------------

export type Tone = 'ok' | 'warn' | 'danger' | 'info' | 'neutral';

export function Badge({ tone, icon, children }: { tone: Tone; icon?: ReactNode; children: ReactNode }) {
  return <span className={`badge badge-${tone}`}>{icon}<span>{children}</span></span>;
}

// ---- Champs de formulaire ----------------------------------------------------------------------

export function Field({ label, hint, error, children, required }:
  { label: ReactNode; hint?: ReactNode; error?: ReactNode; children: ReactElement<Record<string, unknown>>; required?: boolean }) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined;
  const control = isValidElement(children)
    ? cloneElement(children, { id, 'aria-describedby': describedBy, 'aria-invalid': error ? true : undefined, required })
    : children;
  return (
    <div className={`field ${error ? 'field-error' : ''}`}>
      <label htmlFor={id}>{label}{required && <span aria-hidden className="req"> *</span>}</label>
      {control}
      {hint && <p id={hintId} className="field-hint">{hint}</p>}
      {error && <p id={errorId} className="field-message" role="alert"><CircleAlert className="icon" aria-hidden />{error}</p>}
    </div>
  );
}

// ---- Messages ----------------------------------------------------------------------------------

export function Notice({ tone = 'info', title, children, action }:
  { tone?: Tone; title?: ReactNode; children?: ReactNode; action?: ReactNode }) {
  const Icon = tone === 'danger' ? CircleAlert : tone === 'warn' ? TriangleAlert : tone === 'ok' ? CircleCheck : Info;
  return (
    <div className={`notice notice-${tone}`} role={tone === 'danger' ? 'alert' : 'status'}>
      <Icon className="icon notice-icon" aria-hidden />
      <div className="notice-body">
        {title && <strong>{title}</strong>}
        {children && <div>{children}</div>}
      </div>
      {action}
    </div>
  );
}

export function errorText(t: (k: string, o?: Record<string, unknown>) => string, error: unknown): string {
  if (error instanceof ApiError) {
    const key = `errors.${error.code}`;
    const msg = t(key, { available: error.body.available ?? '?', detail: error.message });
    if (msg !== key) return msg;
    return error.message || t('errors.UNKNOWN');
  }
  return t('errors.UNKNOWN');
}

export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const { t } = useTranslation();
  return (
    <Notice tone="danger" title={t('common.errorTitle')}
      action={onRetry && <Button onClick={onRetry}>{t('common.retry')}</Button>}>
      {errorText(t, error)}
    </Notice>
  );
}

export function EmptyState({ title, hint, action, icon }:
  { title: ReactNode; hint?: ReactNode; action?: ReactNode; icon?: ReactNode }) {
  return (
    <div className="empty" role="status">
      {icon ?? <SearchX className="icon empty-icon" aria-hidden />}
      <p className="empty-title">{title}</p>
      {hint && <p className="muted">{hint}</p>}
      {action}
    </div>
  );
}

export function Loading({ rows = 4 }: { rows?: number }) {
  const { t } = useTranslation();
  return (
    <div aria-busy="true" aria-live="polite" className="skeleton-list">
      <span className="sr-only">{t('common.loading')}</span>
      {Array.from({ length: rows }, (_, i) => <div key={i} className="skeleton" />)}
    </div>
  );
}

// ---- Modale (élément <dialog> natif : focus et Échap gérés par le navigateur) -----------------

export function Modal({ open, title, onClose, children, footer, wide }:
  { open: boolean; title: ReactNode; onClose: () => void; children: ReactNode; footer?: ReactNode; wide?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) {
      if (typeof d.showModal === 'function') d.showModal();
      else d.setAttribute('open', '');
    }
    if (!open && d.open) {
      if (typeof d.close === 'function') d.close();
      else d.removeAttribute('open');
    }
  }, [open]);
  const { t } = useTranslation();
  return (
    <dialog ref={ref} className={`modal ${wide ? 'modal-wide' : ''}`} aria-labelledby={titleId}
      onCancel={(e) => { e.preventDefault(); onClose(); }}>
      {open && (
        <>
          <header className="modal-header">
            <h2 id={titleId}>{title}</h2>
            <button type="button" className="icon-btn" onClick={onClose} aria-label={t('common.close')}>
              <X className="icon" aria-hidden />
            </button>
          </header>
          <div className="modal-body">{children}</div>
          {footer && <footer className="modal-footer">{footer}</footer>}
        </>
      )}
    </dialog>
  );
}

// ---- Onglets -----------------------------------------------------------------------------------

export function Tabs<T extends string>({ tabs, value, onChange, label }:
  { tabs: { id: T; label: ReactNode }[]; value: T; onChange: (id: T) => void; label: string }) {
  return (
    <div role="tablist" aria-label={label} className="tabs">
      {tabs.map((tab) => (
        <button key={tab.id} type="button" role="tab" aria-selected={value === tab.id}
          className={`tab ${value === tab.id ? 'tab-active' : ''}`} onClick={() => onChange(tab.id)}>
          {tab.label}
        </button>
      ))}
    </div>
  );
}

export function Pagination({ page, size, total, onPage }:
  { page: number; size: number; total: number; onPage: (p: number) => void }) {
  const { t } = useTranslation();
  const pages = Math.max(1, Math.ceil(total / size));
  if (pages <= 1) return null;
  return (
    <nav className="pagination" aria-label="pagination">
      <Button onClick={() => onPage(page - 1)} disabled={page <= 0}>{t('common.previous')}</Button>
      <span>{t('common.pageOf', { page: page + 1, pages })}</span>
      <Button onClick={() => onPage(page + 1)} disabled={page + 1 >= pages}>{t('common.next')}</Button>
    </nav>
  );
}

export function Toast({ message, onDone }: { message: ReactNode | null; onDone: () => void }) {
  const done = useRef(onDone);
  useEffect(() => {
    done.current = onDone;
  });
  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(() => done.current(), 5000);
    return () => window.clearTimeout(timer);
  }, [message]);
  return (
    <div className="toast-region" role="status" aria-live="polite">
      {message && <div className="toast"><CircleCheck className="icon" aria-hidden />{message}</div>}
    </div>
  );
}

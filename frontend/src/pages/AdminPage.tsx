import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { KeyRound, Pencil, Plus } from 'lucide-react';
import { api } from '../api/client';
import {
  useAdminCenters, useAdminDistricts, useAdminUsers, useApiMutation, useAudit, useProducts, useSettings,
} from '../api/queries';
import type { AdminUser, Center, Product, Role } from '../api/types';
import { QueryView } from '../components/QueryView';
import { Badge, Button, Card, Field, Modal, Notice, PageHeader, Pagination, Tabs, Toast, errorText } from '../components/ui';
import { formatDateTime } from '../lib/format';

type Tab = 'users' | 'centers' | 'products' | 'settings' | 'audit';

function UserModal({ user, open, onClose, onDone }:
  { user: AdminUser | null; open: boolean; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const centers = useAdminCenters();
  const districts = useAdminDistricts();
  const [form, setForm] = useState({
    username: user?.username ?? '', displayName: user?.displayName ?? '', role: (user?.role ?? 'CENTER_MANAGER') as Role,
    centerId: user?.centerId ?? '', districtId: user?.districtId ?? '', preferredLocale: user?.preferredLocale ?? 'fr',
    active: user?.active ?? true, password: '',
  });
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }));
  const mutation = useApiMutation(() => {
    const scope = {
      centerId: form.role === 'CENTER_MANAGER' ? form.centerId || undefined : undefined,
      districtId: form.role === 'DISTRICT_MANAGER' ? form.districtId || undefined : undefined,
    };
    return user
      ? api(`/api/admin/users/${user.id}`, { method: 'PUT', body: { displayName: form.displayName, role: form.role, preferredLocale: form.preferredLocale, active: form.active, ...scope } })
      : api('/api/admin/users', { method: 'POST', body: { username: form.username, displayName: form.displayName, role: form.role, preferredLocale: form.preferredLocale, password: form.password, ...scope } });
  });
  return (
    <Modal open={open} onClose={onClose} title={user ? t('admin.editUser', { name: user.username }) : t('admin.newUser')}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); mutation.mutate(undefined, { onSuccess: () => onDone(t('admin.saved')) }); }}>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        {!user && (
          <Field label={t('admin.username')} required hint="a-z, 0-9, . _ -">
            <input value={form.username} autoComplete="off" onChange={(e) => set({ username: e.target.value })} />
          </Field>
        )}
        <Field label={t('admin.displayName')} required>
          <input value={form.displayName} onChange={(e) => set({ displayName: e.target.value })} />
        </Field>
        <Field label={t('admin.role')} required>
          <select value={form.role} onChange={(e) => set({ role: e.target.value as Role })}>
            {(['CENTER_MANAGER', 'DISTRICT_MANAGER', 'ADMIN'] as const).map((r) => <option key={r} value={r}>{t(`role.${r}`)}</option>)}
          </select>
        </Field>
        {form.role === 'CENTER_MANAGER' && (
          <Field label={`${t('admin.attachment')} — ${t('common.center')}`} required>
            <select value={form.centerId} onChange={(e) => set({ centerId: e.target.value })}>
              <option value="">—</option>
              {(centers.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
        )}
        {form.role === 'DISTRICT_MANAGER' && (
          <Field label={`${t('admin.attachment')} — ${t('common.district')}`} required>
            <select value={form.districtId} onChange={(e) => set({ districtId: e.target.value })}>
              <option value="">—</option>
              {(districts.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
            </select>
          </Field>
        )}
        <Field label={t('admin.locale')}>
          <select value={form.preferredLocale} onChange={(e) => set({ preferredLocale: e.target.value as 'fr' | 'en' })}>
            <option value="fr">Français</option>
            <option value="en">English</option>
          </select>
        </Field>
        {user ? (
          <label className="checkbox">
            <input type="checkbox" checked={form.active} onChange={(e) => set({ active: e.target.checked })} />
            {t('admin.active')}
          </label>
        ) : (
          <Field label={t('admin.initialPassword')} required>
            <input type="password" minLength={10} autoComplete="new-password" value={form.password}
              onChange={(e) => set({ password: e.target.value })} />
          </Field>
        )}
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}>{t('common.save')}</Button>
        </div>
      </form>
    </Modal>
  );
}

function PasswordModal({ user, onClose, onDone }: { user: AdminUser | null; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const [password, setPassword] = useState('');
  const mutation = useApiMutation(() => api(`/api/admin/users/${user?.id}/password`, { method: 'POST', body: { password } }));
  return (
    <Modal open={user !== null} onClose={onClose} title={`${t('admin.resetPassword')} — ${user?.username ?? ''}`}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); mutation.mutate(undefined, { onSuccess: () => { setPassword(''); onDone(t('admin.passwordReset')); } }); }}>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        <Field label={t('admin.newPassword')} required>
          <input type="password" minLength={10} autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} />
        </Field>
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending} disabled={password.length < 10}>{t('common.save')}</Button>
        </div>
      </form>
    </Modal>
  );
}

function UsersTab({ notify }: { notify: (m: string) => void }) {
  const { t } = useTranslation();
  const users = useAdminUsers();
  const [editing, setEditing] = useState<AdminUser | null | 'new'>(null);
  const [resetting, setResetting] = useState<AdminUser | null>(null);
  return (
    <Card title={t('admin.users')} actions={<Button variant="primary" icon={<Plus className="icon" aria-hidden />} onClick={() => setEditing('new')}>{t('admin.newUser')}</Button>}>
      <QueryView query={users}>
        {(list) => (
          <div className="table-wrap">
            <table className="table table-cards">
              <thead><tr>
                <th scope="col">{t('admin.username')}</th><th scope="col">{t('admin.displayName')}</th>
                <th scope="col">{t('admin.role')}</th><th scope="col">{t('admin.attachment')}</th>
                <th scope="col">{t('common.status')}</th><th scope="col"><span className="sr-only">{t('common.actions')}</span></th>
              </tr></thead>
              <tbody>
                {list.map((u) => (
                  <tr key={u.id}>
                    <td data-label={t('admin.username')}><code>{u.username}</code></td>
                    <td data-label={t('admin.displayName')}>{u.displayName}</td>
                    <td data-label={t('admin.role')}>{t(`role.${u.role}`)}</td>
                    <td data-label={t('admin.attachment')}>{u.centerName ?? u.districtName ?? '—'}</td>
                    <td data-label={t('common.status')}>{u.active ? <Badge tone="ok">{t('admin.active')}</Badge> : <Badge tone="neutral">{t('admin.inactive')}</Badge>}</td>
                    <td className="row-actions">
                      <Button variant="ghost" className="btn-sm" icon={<Pencil className="icon" aria-hidden />} onClick={() => setEditing(u)}>{t('common.edit')}</Button>
                      <Button variant="ghost" className="btn-sm" icon={<KeyRound className="icon" aria-hidden />} onClick={() => setResetting(u)}>{t('admin.resetPassword')}</Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </QueryView>
      {editing !== null && (
        <UserModal key={editing === 'new' ? 'new' : editing.id} open user={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)} onDone={(m) => { setEditing(null); notify(m); }} />
      )}
      <PasswordModal user={resetting} onClose={() => setResetting(null)} onDone={(m) => { setResetting(null); notify(m); }} />
    </Card>
  );
}

function CenterModal({ center, onClose, onDone }: { center: Center | null; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const districts = useAdminDistricts();
  const [form, setForm] = useState({ code: center?.code ?? '', name: center?.name ?? '', districtId: center?.districtId ?? '', locality: center?.locality ?? '', active: center?.active ?? true });
  const mutation = useApiMutation(() => center
    ? api(`/api/admin/centers/${center.id}`, { method: 'PUT', body: form })
    : api('/api/admin/centers', { method: 'POST', body: form }));
  return (
    <Modal open onClose={onClose} title={center ? center.name : t('admin.newCenter')}>
      <form className="stack" onSubmit={(e: FormEvent) => { e.preventDefault(); mutation.mutate(undefined, { onSuccess: () => onDone(t('admin.saved')) }); }}>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        {!center && <Field label={t('admin.code')} required><input value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value })} /></Field>}
        <Field label={t('admin.name')} required><input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
        <Field label={t('common.district')} required>
          <select value={form.districtId} onChange={(e) => setForm({ ...form, districtId: e.target.value })}>
            <option value="">—</option>
            {(districts.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
          </select>
        </Field>
        <Field label={t('admin.locality')}><input value={form.locality} onChange={(e) => setForm({ ...form, locality: e.target.value })} /></Field>
        {center && <label className="checkbox"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />{t('admin.active')}</label>}
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}>{t('common.save')}</Button>
        </div>
      </form>
    </Modal>
  );
}

function ProductModal({ product, onClose, onDone }: { product: Product | null; onClose: () => void; onDone: (m: string) => void }) {
  const { t } = useTranslation();
  const [form, setForm] = useState({ code: product?.code ?? 'DEMO-', name: product?.name ?? '', category: product?.category ?? '', unit: product?.unit ?? '', active: product?.active ?? true });
  const mutation = useApiMutation(() => product
    ? api(`/api/admin/products/${product.id}`, { method: 'PUT', body: form })
    : api('/api/admin/products', { method: 'POST', body: form }));
  return (
    <Modal open onClose={onClose} title={product ? product.name : t('admin.newProduct')}>
      <form className="stack" onSubmit={(e: FormEvent) => { e.preventDefault(); mutation.mutate(undefined, { onSuccess: () => onDone(t('admin.saved')) }); }}>
        {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
        {!product && <Field label={t('admin.code')} required><input value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value })} /></Field>}
        <Field label={t('admin.name')} required><input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
        <div className="grid-2">
          <Field label={t('admin.category')} required><input value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value })} /></Field>
          <Field label={t('admin.unit')} required><input value={form.unit} onChange={(e) => setForm({ ...form, unit: e.target.value })} /></Field>
        </div>
        {product && <label className="checkbox"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />{t('admin.active')}</label>}
        <div className="form-actions">
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button type="submit" variant="primary" loading={mutation.isPending}>{t('common.save')}</Button>
        </div>
      </form>
    </Modal>
  );
}

function ReferenceTab({ notify }: { notify: (m: string) => void }) {
  const { t } = useTranslation();
  const centers = useAdminCenters();
  const products = useProducts();
  const [center, setCenter] = useState<Center | null | 'new'>(null);
  const [product, setProduct] = useState<Product | null | 'new'>(null);
  return (
    <div className="stack-lg">
      <Card title={t('admin.centers')} actions={<Button variant="primary" icon={<Plus className="icon" aria-hidden />} onClick={() => setCenter('new')}>{t('admin.newCenter')}</Button>}>
        <QueryView query={centers}>
          {(list) => (
            <ul className="plain-list">
              {list.map((c) => (
                <li key={c.id} className="list-row">
                  <span><strong>{c.name}</strong> <span className="muted">{c.code} · {c.districtName}</span> {!c.active && <Badge tone="neutral">{t('admin.inactive')}</Badge>}</span>
                  <Button variant="ghost" className="btn-sm" icon={<Pencil className="icon" aria-hidden />} onClick={() => setCenter(c)}>{t('common.edit')}</Button>
                </li>
              ))}
            </ul>
          )}
        </QueryView>
      </Card>
      <Card title={t('admin.products')} actions={<Button variant="primary" icon={<Plus className="icon" aria-hidden />} onClick={() => setProduct('new')}>{t('admin.newProduct')}</Button>}>
        <QueryView query={products}>
          {(list) => (
            <ul className="plain-list">
              {list.map((p) => (
                <li key={p.id} className="list-row">
                  <span><strong>{p.name}</strong> <span className="muted">{p.code} · {p.category} · {p.unit}</span> {!p.active && <Badge tone="neutral">{t('admin.inactive')}</Badge>}</span>
                  <Button variant="ghost" className="btn-sm" icon={<Pencil className="icon" aria-hidden />} onClick={() => setProduct(p)}>{t('common.edit')}</Button>
                </li>
              ))}
            </ul>
          )}
        </QueryView>
      </Card>
      {center !== null && <CenterModal center={center === 'new' ? null : center} onClose={() => setCenter(null)} onDone={(m) => { setCenter(null); notify(m); }} />}
      {product !== null && <ProductModal product={product === 'new' ? null : product} onClose={() => setProduct(null)} onDone={(m) => { setProduct(null); notify(m); }} />}
    </div>
  );
}

function SettingsTab({ notify }: { notify: (m: string) => void }) {
  const { t } = useTranslation();
  const settings = useSettings();
  return (
    <Card title={t('admin.settings')}>
      <QueryView query={settings}>
        {(s) => <SettingsForm key={`${s.expiryWarningDays}-${s.riskWindowDays}`} initial={s} notify={notify} />}
      </QueryView>
    </Card>
  );
}

function SettingsForm({ initial, notify }: { initial: { expiryWarningDays: number; riskWindowDays: number }; notify: (m: string) => void }) {
  const { t } = useTranslation();
  const [form, setForm] = useState({ expiryWarningDays: String(initial.expiryWarningDays), riskWindowDays: String(initial.riskWindowDays) });
  const mutation = useApiMutation(() => api('/api/admin/settings', {
    method: 'PUT', body: { expiryWarningDays: Number(form.expiryWarningDays), riskWindowDays: Number(form.riskWindowDays) },
  }));
  return (
    <form className="stack narrow" onSubmit={(e) => { e.preventDefault(); mutation.mutate(undefined, { onSuccess: () => notify(t('admin.saved')) }); }}>
      {mutation.isError && <Notice tone="danger">{errorText(t, mutation.error)}</Notice>}
      <Field label={t('admin.expiryWarningDays')} hint="1–730" required>
        <input type="number" min={1} max={730} value={form.expiryWarningDays} onChange={(e) => setForm({ ...form, expiryWarningDays: e.target.value })} />
      </Field>
      <Field label={t('admin.riskWindowDays')} hint="7–365" required>
        <input type="number" min={7} max={365} value={form.riskWindowDays} onChange={(e) => setForm({ ...form, riskWindowDays: e.target.value })} />
      </Field>
      <div className="form-actions"><Button type="submit" variant="primary" loading={mutation.isPending}>{t('common.save')}</Button></div>
    </form>
  );
}

function AuditTab() {
  const { t, i18n } = useTranslation();
  const [page, setPage] = useState(0);
  const audit = useAudit(page);
  return (
    <Card title={t('admin.audit')}>
      <QueryView query={audit}>
        {(p) => (
          <>
            <div className="table-wrap">
              <table className="table table-cards">
                <thead><tr>
                  <th scope="col">{t('common.date')}</th><th scope="col">{t('common.by')}</th>
                  <th scope="col">{t('admin.action')}</th><th scope="col">{t('admin.details')}</th>
                </tr></thead>
                <tbody>
                  {p.items.map((a) => (
                    <tr key={a.id}>
                      <td data-label={t('common.date')}>{formatDateTime(a.occurredAt, i18n.language)}</td>
                      <td data-label={t('common.by')}>{a.actorName ?? '—'}</td>
                      <td data-label={t('admin.action')}><code>{a.action}</code></td>
                      <td data-label={t('admin.details')} className="small">{a.details ?? '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pagination page={p.page} size={p.size} total={p.total} onPage={setPage} />
          </>
        )}
      </QueryView>
    </Card>
  );
}

export function AdminPage() {
  const { t } = useTranslation();
  const [tab, setTab] = useState<Tab>('users');
  const [toast, setToast] = useState<string | null>(null);
  return (
    <>
      <PageHeader title={t('admin.title')} />
      <Tabs label={t('admin.title')} value={tab} onChange={setTab} tabs={[
        { id: 'users', label: t('admin.users') },
        { id: 'centers', label: `${t('admin.centers')} / ${t('admin.products')}` },
        { id: 'settings', label: t('admin.settings') },
        { id: 'audit', label: t('admin.audit') },
      ]} />
      <div role="tabpanel" className="tabpanel">
        {tab === 'users' && <UsersTab notify={setToast} />}
        {(tab === 'centers' || tab === 'products') && <ReferenceTab notify={setToast} />}
        {tab === 'settings' && <SettingsTab notify={setToast} />}
        {tab === 'audit' && <AuditTab />}
      </div>
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

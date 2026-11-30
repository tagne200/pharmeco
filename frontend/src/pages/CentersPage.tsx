import { useState } from 'react';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import { Building2, ChevronRight } from 'lucide-react';
import { useCenters } from '../api/queries';
import { QueryView } from '../components/QueryView';
import { Button, EmptyState, Field, PageHeader } from '../components/ui';

export function CentersPage() {
  const { t } = useTranslation();
  const query = useCenters();
  const [search, setSearch] = useState('');
  const [district, setDistrict] = useState('');

  return (
    <>
      <PageHeader title={t('centers.title')} subtitle={t('centers.subtitle')} />
      <QueryView query={query}>
        {(centers) => {
          const districts = [...new Map(centers.map((c) => [c.districtId, c.districtName])).entries()];
          const q = search.trim().toLowerCase();
          const filtered = centers.filter((c) =>
            (!q || c.centerName.toLowerCase().includes(q) || c.centerCode.toLowerCase().includes(q))
            && (!district || c.districtId === district));
          return (
            <>
              <div className="filters">
                <Field label={t('centers.searchLabel')}>
                  <input type="search" value={search} placeholder={t('centers.searchPlaceholder')}
                    onChange={(e) => setSearch(e.target.value)} />
                </Field>
                {districts.length > 1 && (
                  <Field label={t('common.district')}>
                    <select value={district} onChange={(e) => setDistrict(e.target.value)}>
                      <option value="">{t('common.all')}</option>
                      {districts.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
                    </select>
                  </Field>
                )}
              </div>
              {filtered.length === 0 ? (
                <EmptyState title={t('common.noResults')} hint={t('common.noResultsHint')}
                  action={<Button onClick={() => { setSearch(''); setDistrict(''); }}>{t('common.resetFilters')}</Button>} />
              ) : (
                <ul className="card-grid">
                  {filtered.map((c) => (
                    <li key={c.centerId}>
                      <Link to={`/centers/${c.centerId}`} className="card center-card">
                        <Building2 className="icon center-icon" aria-hidden />
                        <div>
                          <h2 className="card-title">{c.centerName}</h2>
                          <p className="muted">{c.centerCode} · {c.districtName}{c.locality ? ` · ${c.locality}` : ''}</p>
                          <p className={c.outOfStock + c.lowStock + c.expiringLots > 0 ? 'text-warn' : 'muted'}>
                            {t('centers.counts', { out: c.outOfStock, low: c.lowStock, exp: c.expiringLots })}
                          </p>
                        </div>
                        <ChevronRight className="icon" aria-hidden />
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </>
          );
        }}
      </QueryView>
    </>
  );
}

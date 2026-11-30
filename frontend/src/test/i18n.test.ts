import fr from '../i18n/fr';
import en from '../i18n/en';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';

function keys(obj: object, prefix = ''): string[] {
  return Object.entries(obj).flatMap(([k, v]) =>
    typeof v === 'object' && v !== null ? keys(v, `${prefix}${k}.`) : [`${prefix}${k}`]);
}

function sources(dir: string): string[] {
  return readdirSync(dir).flatMap((f) => {
    const p = join(dir, f);
    if (statSync(p).isDirectory()) return f === 'test' ? [] : sources(p);
    return /\.(ts|tsx)$/.test(f) ? [readFileSync(p, 'utf8')] : [];
  });
}

describe('traductions', () => {
  const frKeys = keys(fr).sort();
  const enKeys = keys(en).sort();

  it('le français et l’anglais ont exactement les mêmes clés', () => {
    expect(enKeys).toEqual(frKeys);
  });

  it('aucune traduction n’est vide', () => {
    const empty = [...keys(fr), ...keys(en)].filter((k) => {
      const v = k.split('.').reduce<unknown>((o, p) => (o as Record<string, unknown>)?.[p], fr);
      return v === '';
    });
    expect(empty).toEqual([]);
  });

  it('chaque clé statique utilisée dans le code existe', () => {
    const used = new Set<string>();
    for (const src of sources(join(process.cwd(), 'src'))) {
      for (const m of src.matchAll(/\bt\(\s*'([a-zA-Z]+\.[a-zA-Z_.]+)'/g)) used.add(m[1]);
    }
    const known = new Set(frKeys.map((k) => k.replace(/_(one|other)$/, '')));
    const missing = [...used].filter((k) => !known.has(k));
    expect(missing).toEqual([]);
  });

  it('chaque code d’erreur de l’API a un message', () => {
    const codes = ['VALIDATION_FAILED', 'MALFORMED_REQUEST', 'UNAUTHENTICATED', 'BAD_CREDENTIALS', 'ACCESS_DENIED',
      'NOT_FOUND', 'IDEMPOTENCY_CONFLICT', 'POSSIBLE_DUPLICATE', 'INVALID_TRANSITION', 'DUPLICATE_VALUE',
      'INSUFFICIENT_STOCK', 'LOT_EXPIRED', 'LOT_MISMATCH', 'REASON_REQUIRED', 'FUTURE_DATE', 'BUSINESS_RULE',
      'INTERNAL_ERROR'];
    for (const c of codes) {
      expect(frKeys).toContain(`errors.${c}`);
    }
  });
});

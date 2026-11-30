// Toutes les dates/heures sont affichées dans le fuseau Africa/Douala (UTC+1, sans heure d'été).
export const TIME_ZONE = 'Africa/Douala';

function locale(lang: string): string {
  return lang.startsWith('en') ? 'en-GB' : 'fr-FR';
}

export function formatDateTime(iso: string | undefined, lang: string): string {
  if (!iso) return '—';
  return new Intl.DateTimeFormat(locale(lang), {
    timeZone: TIME_ZONE, day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit',
  }).format(new Date(iso));
}

/** Date calendaire (AAAA-MM-JJ) : aucun décalage de fuseau ne doit s'appliquer. */
export function formatDate(day: string | undefined, lang: string): string {
  if (!day) return '—';
  const [y, m, d] = day.split('-').map(Number);
  return new Intl.DateTimeFormat(locale(lang), { timeZone: 'UTC', day: '2-digit', month: 'short', year: 'numeric' })
    .format(new Date(Date.UTC(y, m - 1, d)));
}

export function formatNumber(n: number | undefined, lang: string): string {
  if (n === undefined || n === null) return '—';
  return new Intl.NumberFormat(locale(lang)).format(n);
}

/** Valeur pour <input type="datetime-local">, exprimée à l'heure de Douala. */
export function toDoualaInputValue(date: Date): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: TIME_ZONE, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(date);
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? '00';
  return `${get('year')}-${get('month')}-${get('day')}T${get('hour')}:${get('minute')}`;
}

/** Interprète une saisie datetime-local comme heure de Douala (UTC+1 toute l'année). */
export function fromDoualaInputValue(value: string): string {
  return new Date(`${value}:00+01:00`).toISOString();
}

/** Date du jour (AAAA-MM-JJ) à Douala. */
export function todayInDouala(now = new Date()): string {
  return toDoualaInputValue(now).slice(0, 10);
}

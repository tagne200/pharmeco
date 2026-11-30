import { render, screen } from '@testing-library/react';
import i18n from '../i18n';
import { ExpiryBadge, StockStatusBadge } from '../components/badges';
import { errorText } from '../components/ui';
import { ApiError } from '../api/client';
import { formatDate, formatDateTime, fromDoualaInputValue, toDoualaInputValue } from '../lib/format';

describe('statuts de stock', () => {
  beforeEach(() => i18n.changeLanguage('fr'));

  it.each([
    ['OK', 'Normal'],
    ['LOW', 'Stock faible'],
    ['OUT_OF_STOCK', 'Rupture'],
  ] as const)('%s affiche un texte et une icône, pas seulement une couleur', (status, label) => {
    const { container } = render(<StockStatusBadge status={status} />);
    expect(screen.getByText(label)).toBeInTheDocument();
    expect(container.querySelector('svg')).not.toBeNull();
  });

  it('affiche le nombre de jours avant expiration, en anglais aussi', async () => {
    render(<ExpiryBadge status="EXPIRING_SOON" days={12} />);
    expect(screen.getByText('Expire dans 12 j')).toBeInTheDocument();
    await i18n.changeLanguage('en');
    render(<ExpiryBadge status="EXPIRED" />);
    expect(screen.getByText('Expired')).toBeInTheDocument();
  });
});

describe('messages d’erreur', () => {
  it('traduit le code API et intègre la quantité disponible', async () => {
    await i18n.changeLanguage('fr');
    const err = new ApiError(422, 'INSUFFICIENT_STOCK', 'raw', { available: 20 });
    expect(errorText(i18n.t.bind(i18n) as never, err)).toBe('Quantité supérieure au stock disponible (20).');
  });
});

describe('dates en Africa/Douala', () => {
  it('affiche l’heure de Douala (UTC+1) quel que soit le fuseau du navigateur', () => {
    expect(formatDateTime('2026-11-30T23:30:00Z', 'fr')).toContain('01 déc. 2026');
    expect(formatDateTime('2026-11-30T23:30:00Z', 'fr')).toContain('00:30');
  });

  it('ne décale pas les dates calendaires', () => {
    expect(formatDate('2027-01-01', 'en')).toBe('01 Jan 2027');
  });

  it('aller-retour cohérent pour la saisie date/heure', () => {
    const iso = '2026-11-30T07:15:00.000Z';
    expect(toDoualaInputValue(new Date(iso))).toBe('2026-11-30T08:15');
    expect(fromDoualaInputValue('2026-11-30T08:15')).toBe(iso);
  });
});

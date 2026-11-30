import { useTranslation } from 'react-i18next';
import { Languages } from 'lucide-react';

export function LanguageSwitch({ compact }: { compact?: boolean }) {
  const { t, i18n } = useTranslation();
  return (
    <div className="lang-switch" role="group" aria-label={t('nav.language')}>
      {!compact && <Languages className="icon" aria-hidden />}
      {(['fr', 'en'] as const).map((lng) => (
        <button key={lng} type="button" lang={lng} aria-pressed={i18n.language === lng}
          className={`lang-btn ${i18n.language === lng ? 'lang-active' : ''}`}
          onClick={() => void i18n.changeLanguage(lng)}>
          {lng === 'fr' ? 'FR' : 'EN'}
          <span className="sr-only">{lng === 'fr' ? ' — Français' : ' — English'}</span>
        </button>
      ))}
    </div>
  );
}

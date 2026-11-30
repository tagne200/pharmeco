package cm.mediflux.admin;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cm.mediflux.audit.AuditService;
import cm.mediflux.security.CurrentUser;

/** Paramètres généraux modifiables par l'administrateur. */
@Service
public class SettingsService {

    public record Settings(int expiryWarningDays, int riskWindowDays) {
    }

    private final JdbcClient jdbc;
    private final AuditService audit;

    public SettingsService(JdbcClient jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Settings get() {
        return new Settings(intValue("expiryWarningDays", 90), intValue("riskWindowDays", 30));
    }

    @Transactional
    public Settings update(CurrentUser actor, Settings s) {
        upsert("expiryWarningDays", s.expiryWarningDays());
        upsert("riskWindowDays", s.riskWindowDays());
        audit.record(actor, "SETTINGS_UPDATED", "SETTINGS", "global", null,
                "expiryWarningDays=" + s.expiryWarningDays() + ", riskWindowDays=" + s.riskWindowDays());
        return get();
    }

    private int intValue(String key, int fallback) {
        return jdbc.sql("SELECT value FROM app_setting WHERE key = :k").param("k", key).query(String.class)
                .optional().map(Integer::parseInt).orElse(fallback);
    }

    private void upsert(String key, int value) {
        jdbc.sql("""
                INSERT INTO app_setting (key, value, updated_at) VALUES (:k, :v, now())
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now()""")
                .param("k", key).param("v", String.valueOf(value)).update();
    }
}

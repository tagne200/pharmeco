package cm.mediflux.stock;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import cm.mediflux.stock.StockModels.ExpiryStatus;
import cm.mediflux.stock.StockModels.RiskEstimate;
import cm.mediflux.stock.StockModels.RiskLevel;
import cm.mediflux.stock.StockModels.StockStatus;

/** Règles de calcul pures, sans accès aux données (faciles à tester unitairement). */
public final class StockRules {

    public static final int HIGH_RISK_DAYS = 14;
    public static final int MEDIUM_RISK_DAYS = 30;

    private StockRules() {
    }

    /** RM-31. */
    public static StockStatus status(long quantity, Integer threshold) {
        if (quantity <= 0) {
            return StockStatus.OUT_OF_STOCK;
        }
        if (threshold != null && quantity <= threshold) {
            return StockStatus.LOW;
        }
        return StockStatus.OK;
    }

    /** RM-32. */
    public static ExpiryStatus expiry(LocalDate expiryDate, LocalDate today, int warningDays) {
        if (expiryDate.isBefore(today)) {
            return ExpiryStatus.EXPIRED;
        }
        if (!expiryDate.isAfter(today.plusDays(warningDays))) {
            return ExpiryStatus.EXPIRING_SOON;
        }
        return ExpiryStatus.OK;
    }

    public static long daysBetween(LocalDate today, LocalDate expiry) {
        return ChronoUnit.DAYS.between(today, expiry);
    }

    /**
     * RM-33 : estimation indicative de la couverture, à partir des sorties récentes.
     * Renvoie {@code null} sans consommation sur la période (aucune estimation possible).
     */
    public static RiskEstimate estimate(long quantity, long consumed, int outCount, int windowDays) {
        if (consumed <= 0 || windowDays <= 0) {
            return null;
        }
        double daily = (double) consumed / windowDays;
        int cover = quantity <= 0 ? 0 : (int) Math.floor(quantity / daily);
        RiskLevel level = cover < HIGH_RISK_DAYS ? RiskLevel.HIGH
                : cover < MEDIUM_RISK_DAYS ? RiskLevel.MEDIUM : RiskLevel.LOW;
        double rounded = Math.round(daily * 100.0) / 100.0;
        return new RiskEstimate(level, cover, rounded, windowDays, outCount, consumed, false);
    }
}

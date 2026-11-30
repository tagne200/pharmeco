package cm.mediflux.stock;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import cm.mediflux.stock.StockModels.ExpiryStatus;
import cm.mediflux.stock.StockModels.RiskLevel;
import cm.mediflux.stock.StockModels.StockStatus;

class StockRulesTest {

    @Test
    void statusFollowsThreshold_RM31() {
        assertThat(StockRules.status(0, 10)).isEqualTo(StockStatus.OUT_OF_STOCK);
        assertThat(StockRules.status(-1, null)).isEqualTo(StockStatus.OUT_OF_STOCK);
        assertThat(StockRules.status(10, 10)).isEqualTo(StockStatus.LOW);
        assertThat(StockRules.status(11, 10)).isEqualTo(StockStatus.OK);
        assertThat(StockRules.status(5, null)).isEqualTo(StockStatus.OK);
    }

    @Test
    void expiryStatus_RM32() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertThat(StockRules.expiry(today.minusDays(1), today, 90)).isEqualTo(ExpiryStatus.EXPIRED);
        assertThat(StockRules.expiry(today, today, 90)).isEqualTo(ExpiryStatus.EXPIRING_SOON);
        assertThat(StockRules.expiry(today.plusDays(90), today, 90)).isEqualTo(ExpiryStatus.EXPIRING_SOON);
        assertThat(StockRules.expiry(today.plusDays(91), today, 90)).isEqualTo(ExpiryStatus.OK);
    }

    @Test
    void riskEstimateExposesItsInputsAndIsNeverClinical_RM33() {
        var r = StockRules.estimate(100, 300, 12, 30); // 10 / jour → 10 jours de couverture
        assertThat(r.daysOfCover()).isEqualTo(10);
        assertThat(r.level()).isEqualTo(RiskLevel.HIGH);
        assertThat(r.averageDailyConsumption()).isEqualTo(10.0);
        assertThat(r.windowDays()).isEqualTo(30);
        assertThat(r.outMovementCount()).isEqualTo(12);
        assertThat(r.consumedQuantity()).isEqualTo(300);
        assertThat(r.clinical()).isFalse();

        assertThat(StockRules.estimate(200, 300, 12, 30).level()).isEqualTo(RiskLevel.MEDIUM);
        assertThat(StockRules.estimate(400, 300, 12, 30).level()).isEqualTo(RiskLevel.LOW);
        assertThat(StockRules.estimate(0, 300, 12, 30).daysOfCover()).isZero();
    }

    @Test
    void noEstimateWithoutConsumption() {
        assertThat(StockRules.estimate(100, 0, 0, 30)).isNull();
    }
}

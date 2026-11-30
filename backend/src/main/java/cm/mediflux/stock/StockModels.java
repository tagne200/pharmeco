package cm.mediflux.stock;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Types publics du module stock. */
public final class StockModels {

    private StockModels() {
    }

    public enum MovementType { IN, OUT, ADJUSTMENT }

    public enum StockStatus { OK, LOW, OUT_OF_STOCK }

    public enum ExpiryStatus { OK, EXPIRING_SOON, EXPIRED }

    public enum RiskLevel { LOW, MEDIUM, HIGH }

    public enum AlertType { OUT_OF_STOCK, EXPIRED, LOW_STOCK, EXPIRING_SOON }

    /**
     * Estimation indicative du risque de rupture (RM-33). Les champs {@code windowDays},
     * {@code outMovementCount} et {@code consumedQuantity} exposent les données utilisées.
     */
    public record RiskEstimate(RiskLevel level, Integer daysOfCover, double averageDailyConsumption,
                               int windowDays, int outMovementCount, long consumedQuantity, boolean clinical) {
    }

    public record ProductStock(UUID productId, String productCode, String productName, String category, String unit,
                               long quantity, Integer threshold, StockStatus status, int expiringLots,
                               int expiredLots, LocalDate nextExpiry, RiskEstimate risk) {
    }

    public record LotBalance(UUID lotId, String lotNumber, LocalDate expiryDate, long quantity,
                             ExpiryStatus expiryStatus, Long daysToExpiry) {
    }

    public record ProductDetail(UUID centerId, String centerName, ProductStock stock, List<LotBalance> lots) {
    }

    public record MovementView(UUID id, UUID clientRequestId, UUID centerId, String centerName, UUID productId,
                               String productName, String unit, UUID lotId, String lotNumber, LocalDate expiryDate,
                               MovementType type, int quantity, String reason, UUID correctsMovementId,
                               UUID replenishmentId, Instant occurredAt, Instant recordedAt, UUID recordedById,
                               String recordedByName, boolean recordedOffline) {
    }

    public record Alert(AlertType type, UUID centerId, String centerName, UUID productId, String productCode,
                        String productName, String unit, long quantity, Integer threshold, UUID lotId,
                        String lotNumber, LocalDate expiryDate, Long daysToExpiry) {
    }

    public record CenterSummary(UUID centerId, String centerCode, String centerName, UUID districtId,
                                String districtName, String locality, int outOfStock, int lowStock,
                                int expiringLots, int expiredLots, int submittedRequests, int openAnomalies) {
    }

    public record Kpis(int centers, int outOfStock, int lowStock, int expiringLots, int expiredLots,
                       int pendingRequests, int openAnomalies) {
    }

    public record RiskItem(UUID centerId, String centerName, UUID productId, String productName, String unit,
                           long quantity, RiskEstimate risk) {
    }

    public record Dashboard(Kpis kpis, List<Alert> alerts, List<RiskItem> highRisk, List<CenterSummary> centers,
                            int expiryWarningDays, int riskWindowDays) {
    }
}

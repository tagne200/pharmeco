package cm.mediflux.replenishment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import cm.mediflux.stock.StockModels.MovementView;
import cm.mediflux.stock.StockModels.StockStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ReplenishmentModels {

    private ReplenishmentModels() {
    }

    public enum Status { DRAFT, SUBMITTED, APPROVED, REJECTED, RECEIVED }

    public record LineInput(@NotNull UUID productId, @NotNull @Min(1) @Max(1_000_000) Integer quantity) {
    }

    public record CreateRequest(@NotNull UUID clientRequestId, @NotNull UUID centerId, @Size(max = 1000) String note,
                                @NotEmpty @Size(max = 100) List<@Valid LineInput> lines) {
    }

    public record UpdateRequest(@Size(max = 1000) String note,
                                @NotEmpty @Size(max = 100) List<@Valid LineInput> lines) {
    }

    public record ApprovalLine(@NotNull UUID productId, @NotNull @Min(0) @Max(1_000_000) Integer approvedQuantity) {
    }

    public record ApproveRequest(@Size(max = 1000) String comment, List<@Valid ApprovalLine> lines) {
    }

    public record CommentRequest(@Size(max = 1000) String comment) {
    }

    public record ReceiptLine(@NotNull UUID productId, UUID lotId, @Size(max = 64) String lotNumber,
                              LocalDate expiryDate, @NotNull @Min(1) @Max(1_000_000) Integer quantity) {
    }

    public record ReceiveRequest(@Size(max = 1000) String comment, List<@Valid ReceiptLine> receipts) {
    }

    public record Summary(UUID id, String reference, UUID centerId, String centerName, Status status, int lineCount,
                          String createdByName, Instant createdAt, Instant updatedAt) {
    }

    public record Line(UUID id, UUID productId, String productCode, String productName, String unit,
                       int requestedQuantity, Integer approvedQuantity, long currentQuantity, Integer threshold,
                       StockStatus stockStatus) {
    }

    public record HistoryEntry(Status fromStatus, Status toStatus, UUID actorId, String actorName, String comment,
                               Instant changedAt) {
    }

    public record Detail(UUID id, UUID clientRequestId, String reference, UUID centerId, String centerName,
                        UUID districtId, Status status, String note, UUID createdById, String createdByName,
                        Instant createdAt, Instant updatedAt, int version, List<Line> lines,
                        List<HistoryEntry> history, List<MovementView> receiptMovements, List<String> allowedActions) {
    }
}

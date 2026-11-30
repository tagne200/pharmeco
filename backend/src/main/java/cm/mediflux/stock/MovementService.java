package cm.mediflux.stock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cm.mediflux.audit.AuditService;
import cm.mediflux.catalog.ProductRepository;
import cm.mediflux.common.ApiException;
import cm.mediflux.common.TimeConfig.BusinessCalendar;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.stock.MovementRepository.Lot;
import cm.mediflux.stock.StockModels.MovementType;
import cm.mediflux.stock.StockModels.MovementView;

/** Enregistrement des mouvements de stock (RM-10 à RM-23). */
@Service
public class MovementService {

    public static final int DUPLICATE_WINDOW_MINUTES = 10;
    private static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);

    /** Commande interne ; {@code replenishmentId} n'est renseigné que par la réception d'une demande. */
    public record MovementCommand(UUID clientRequestId, UUID centerId, UUID productId, UUID lotId, String lotNumber,
                                  LocalDate expiryDate, MovementType type, int quantity, String reason,
                                  Instant occurredAt, UUID correctsMovementId, boolean recordedOffline,
                                  boolean confirmDuplicate, UUID replenishmentId) {
    }

    public record MovementResult(MovementView movement, boolean replayed) {
    }

    private final MovementRepository movements;
    private final ProductRepository products;
    private final StockQueryService stock;
    private final AccessPolicy access;
    private final AuditService audit;
    private final BusinessCalendar calendar;
    private final Clock clock;

    public MovementService(MovementRepository movements, ProductRepository products, StockQueryService stock,
                           AccessPolicy access, AuditService audit, BusinessCalendar calendar, Clock clock) {
        this.movements = movements;
        this.products = products;
        this.stock = stock;
        this.access = access;
        this.audit = audit;
        this.calendar = calendar;
        this.clock = clock;
    }

    @Transactional
    public MovementResult record(CurrentUser user, MovementCommand cmd) {
        access.requireCenterOperator(user, cmd.centerId());

        // RM-20 : idempotence. Le verrou évite que deux renvois simultanés passent tous les deux.
        movements.lock("crid:" + cmd.clientRequestId());
        var existing = movements.findByClientRequestId(cmd.clientRequestId());
        if (existing.isPresent()) {
            if (sameIntent(existing.get(), cmd)) {
                return new MovementResult(existing.get(), true);
            }
            throw ApiException.conflict("IDEMPOTENCY_CONFLICT",
                    "clientRequestId already used for a different movement");
        }

        var product = products.find(cmd.productId()).filter(ProductRepository.Product::active)
                .orElseThrow(() -> ApiException.notFound("Product"));
        if (cmd.type() == null) {
            throw ApiException.badRequest("type is required");
        }
        int delta = signedQuantity(cmd);
        String reason = cmd.reason() == null ? null : cmd.reason().trim();
        if (cmd.type() == MovementType.ADJUSTMENT && (reason == null || reason.length() < 5)) {
            throw ApiException.unprocessable("REASON_REQUIRED", "An adjustment requires a reason (min. 5 characters)");
        }

        Instant now = clock.instant();
        Instant occurredAt = cmd.occurredAt() == null ? now : cmd.occurredAt();
        if (occurredAt.isAfter(now.plus(FUTURE_TOLERANCE))) {
            throw ApiException.unprocessable("FUTURE_DATE", "The movement date cannot be in the future");
        }

        Lot lot = resolveLot(cmd, product.id());

        if (cmd.correctsMovementId() != null) {
            var corrected = movements.findById(cmd.correctsMovementId())
                    .orElseThrow(() -> ApiException.notFound("Corrected movement"));
            if (!corrected.centerId().equals(cmd.centerId()) || !corrected.productId().equals(product.id())) {
                throw ApiException.unprocessable("BUSINESS_RULE",
                        "A correction must target a movement of the same center and product");
            }
            if (cmd.type() != MovementType.ADJUSTMENT) {
                throw ApiException.unprocessable("BUSINESS_RULE", "A correction must be an adjustment");
            }
        }

        // RM-12 : sérialise les écritures sur le lot de ce centre avant de lire le solde.
        movements.lock("lot:" + cmd.centerId() + ":" + lot.id());

        if (cmd.type() == MovementType.OUT && lot.expiryDate().isBefore(calendar.today())) {
            throw ApiException.unprocessable("LOT_EXPIRED",
                    "Lot " + lot.lotNumber() + " is expired; record its disposal as an adjustment");
        }
        if (delta < 0) {
            long available = stock.lotBalance(cmd.centerId(), lot.id());
            if (available + delta < 0) {
                throw ApiException.unprocessable("INSUFFICIENT_STOCK",
                                "Requested " + (-delta) + " but only " + available + " available in lot "
                                        + lot.lotNumber())
                        .with("available", available)
                        .with("lotNumber", lot.lotNumber());
            }
        }

        // RM-22 : une saisie hors connexion très proche d'un mouvement existant est un doublon probable.
        if (cmd.recordedOffline() && !cmd.confirmDuplicate()) {
            var dup = movements.findPossibleDuplicate(cmd.centerId(), lot.id(), cmd.type(), delta, occurredAt,
                    DUPLICATE_WINDOW_MINUTES);
            if (dup.isPresent()) {
                throw ApiException.conflict("POSSIBLE_DUPLICATE",
                                "A very similar movement was already recorded; confirm to record it anyway")
                        .with("existingMovementId", dup.get());
            }
        }

        UUID id = UUID.randomUUID();
        movements.insert(id, cmd.clientRequestId(), cmd.centerId(), product.id(), lot.id(), cmd.type(), delta,
                reason, cmd.correctsMovementId(), cmd.replenishmentId(), occurredAt, user.id(), cmd.recordedOffline());
        audit.record(user, "MOVEMENT_RECORDED", "STOCK_MOVEMENT", id, cmd.centerId(),
                cmd.type() + " " + delta + " " + product.code() + " lot " + lot.lotNumber()
                        + (cmd.correctsMovementId() != null ? " corrects " + cmd.correctsMovementId() : "")
                        + (cmd.recordedOffline() ? " (offline)" : ""));
        return new MovementResult(movements.findById(id).orElseThrow(), false);
    }

    private static int signedQuantity(MovementCommand cmd) {
        int q = cmd.quantity();
        return switch (cmd.type()) {
            case IN -> {
                requirePositive(q);
                yield q;
            }
            case OUT -> {
                requirePositive(q);
                yield -q;
            }
            case ADJUSTMENT -> {
                if (q == 0) {
                    throw ApiException.badRequest("An adjustment quantity cannot be zero");
                }
                yield q;
            }
        };
    }

    private static void requirePositive(int q) {
        if (q <= 0) {
            throw ApiException.badRequest("Quantity must be greater than zero");
        }
    }

    private Lot resolveLot(MovementCommand cmd, UUID productId) {
        if (cmd.lotId() != null) {
            Lot lot = movements.findLot(cmd.lotId()).orElseThrow(() -> ApiException.notFound("Lot"));
            if (!lot.productId().equals(productId)) {
                throw ApiException.unprocessable("LOT_MISMATCH", "This lot belongs to another product");
            }
            return lot;
        }
        if (cmd.type() != MovementType.IN) {
            throw ApiException.badRequest("lotId is required for this movement type");
        }
        String number = cmd.lotNumber() == null ? "" : cmd.lotNumber().trim();
        if (number.isEmpty() || cmd.expiryDate() == null) {
            throw ApiException.badRequest("lotNumber and expiryDate are required for a new lot");
        }
        movements.lock("lotnum:" + productId + ":" + number.toUpperCase());
        var existing = movements.findLot(productId, number);
        if (existing.isPresent()) {
            if (!existing.get().expiryDate().equals(cmd.expiryDate())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "LOT_MISMATCH",
                        "Lot " + number + " already exists with expiry date " + existing.get().expiryDate())
                        .with("expiryDate", existing.get().expiryDate().toString());
            }
            return existing.get();
        }
        return movements.insertLot(productId, number, cmd.expiryDate());
    }

    private static boolean sameIntent(MovementView m, MovementCommand cmd) {
        int expected = switch (cmd.type() == null ? MovementType.IN : cmd.type()) {
            case IN, ADJUSTMENT -> cmd.quantity();
            case OUT -> -cmd.quantity();
        };
        boolean lotMatches = cmd.lotId() != null ? cmd.lotId().equals(m.lotId())
                : cmd.lotNumber() != null && cmd.lotNumber().trim().equalsIgnoreCase(m.lotNumber());
        return m.centerId().equals(cmd.centerId()) && m.productId().equals(cmd.productId())
                && m.type() == cmd.type() && m.quantity() == expected && lotMatches
                && Objects.equals(m.correctsMovementId(), cmd.correctsMovementId());
    }
}

package cm.mediflux.stock;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.common.ApiException;
import cm.mediflux.common.PageResult;
import cm.mediflux.common.TimeConfig.BusinessCalendar;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.stock.MovementRepository.MovementFilter;
import cm.mediflux.stock.MovementService.MovementCommand;
import cm.mediflux.stock.StockModels.MovementType;
import cm.mediflux.stock.StockModels.MovementView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/movements")
@Tag(name = "Mouvements de stock")
public class MovementController {

    public record CreateMovementRequest(
            @NotNull UUID clientRequestId,
            @NotNull UUID centerId,
            @NotNull UUID productId,
            UUID lotId,
            @Size(max = 64) String lotNumber,
            LocalDate expiryDate,
            @NotNull MovementType type,
            @NotNull Integer quantity,
            @Size(max = 500) String reason,
            Instant occurredAt,
            UUID correctsMovementId,
            Boolean recordedOffline,
            Boolean confirmDuplicate) {
    }

    private final MovementService service;
    private final MovementRepository repository;
    private final AccessPolicy access;
    private final BusinessCalendar calendar;

    public MovementController(MovementService service, MovementRepository repository, AccessPolicy access,
                              BusinessCalendar calendar) {
        this.service = service;
        this.repository = repository;
        this.access = access;
        this.calendar = calendar;
    }

    @PostMapping
    @Operation(summary = "Enregistre une entrée, une sortie ou un ajustement (idempotent par clientRequestId)")
    public ResponseEntity<MovementView> create(@AuthenticationPrincipal CurrentUser user,
                                               @Valid @RequestBody CreateMovementRequest req) {
        var result = service.record(user, new MovementCommand(req.clientRequestId(), req.centerId(), req.productId(),
                req.lotId(), req.lotNumber(), req.expiryDate(), req.type(), req.quantity(), req.reason(),
                req.occurredAt(), req.correctsMovementId(), Boolean.TRUE.equals(req.recordedOffline()),
                Boolean.TRUE.equals(req.confirmDuplicate()), null));
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(result.movement());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.movement());
    }

    @GetMapping
    @Operation(summary = "Historique des mouvements du périmètre, filtrable (dates en Africa/Douala)")
    public PageResult<MovementView> search(@AuthenticationPrincipal CurrentUser user,
                                           @RequestParam(required = false) UUID centerId,
                                           @RequestParam(required = false) UUID productId,
                                           @RequestParam(required = false) UUID lotId,
                                           @RequestParam(required = false) MovementType type,
                                           @RequestParam(required = false) LocalDate from,
                                           @RequestParam(required = false) LocalDate to,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        List<UUID> centers;
        if (centerId != null) {
            access.requireRead(user, centerId);
            centers = List.of(centerId);
        } else {
            centers = access.readableCenterIds(user);
        }
        var filter = new MovementFilter(centers, productId, lotId, type,
                from == null ? null : from.atStartOfDay(calendar.zone()).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(calendar.zone()).toInstant(), null);
        return repository.search(filter, PageResult.clampPage(page), PageResult.clampSize(size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail d'un mouvement")
    public MovementView get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        var m = repository.findById(id).orElseThrow(() -> ApiException.notFound("Movement"));
        access.requireRead(user, m.centerId());
        return m;
    }
}

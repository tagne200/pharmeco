package cm.mediflux.replenishment;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.common.TimeConfig.BusinessCalendar;
import cm.mediflux.replenishment.ReplenishmentModels.ApproveRequest;
import cm.mediflux.replenishment.ReplenishmentModels.CommentRequest;
import cm.mediflux.replenishment.ReplenishmentModels.CreateRequest;
import cm.mediflux.replenishment.ReplenishmentModels.Detail;
import cm.mediflux.replenishment.ReplenishmentModels.ReceiveRequest;
import cm.mediflux.replenishment.ReplenishmentModels.Status;
import cm.mediflux.replenishment.ReplenishmentModels.Summary;
import cm.mediflux.replenishment.ReplenishmentModels.UpdateRequest;
import cm.mediflux.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/replenishments")
@Tag(name = "Demandes de réapprovisionnement")
public class ReplenishmentController {

    private final ReplenishmentService service;
    private final BusinessCalendar calendar;

    public ReplenishmentController(ReplenishmentService service, BusinessCalendar calendar) {
        this.service = service;
        this.calendar = calendar;
    }

    @GetMapping
    @Operation(summary = "Liste des demandes du périmètre")
    public List<Summary> list(@AuthenticationPrincipal CurrentUser user,
                              @RequestParam(required = false) Status status,
                              @RequestParam(required = false) UUID centerId,
                              @RequestParam(required = false) LocalDate from,
                              @RequestParam(required = false) LocalDate to) {
        return service.list(user, status, centerId,
                from == null ? null : from.atStartOfDay(calendar.zone()).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(calendar.zone()).toInstant());
    }

    @PostMapping
    @Operation(summary = "Crée une demande en brouillon (idempotent par clientRequestId)")
    public ResponseEntity<Detail> create(@AuthenticationPrincipal CurrentUser user,
                                         @Valid @RequestBody CreateRequest req) {
        var result = service.create(user, req);
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(result.detail());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.detail());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail, lignes, historique et actions possibles")
    public Detail get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return service.get(user, id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Modifie un brouillon")
    public Detail update(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                         @Valid @RequestBody UpdateRequest req) {
        return service.update(user, id, req);
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Soumet un brouillon")
    public Detail submit(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                         @Valid @RequestBody(required = false) CommentRequest req) {
        return service.submit(user, id, req == null ? null : req.comment());
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approuve une demande soumise (responsable du district)")
    public Detail approve(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                          @Valid @RequestBody(required = false) ApproveRequest req) {
        return service.approve(user, id, req);
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Rejette une demande soumise ; commentaire obligatoire")
    public Detail reject(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                         @Valid @RequestBody(required = false) CommentRequest req) {
        return service.reject(user, id, req == null ? null : req.comment());
    }

    @PostMapping("/{id}/receive")
    @Operation(summary = "Marque une demande approuvée comme reçue, avec entrées de stock optionnelles")
    public Detail receive(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                          @Valid @RequestBody(required = false) ReceiveRequest req) {
        return service.receive(user, id, req);
    }
}

package cm.mediflux.anomaly;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.audit.AuditService;
import cm.mediflux.common.ApiException;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.security.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Signalement d'anomalies (RM-50). Une anomalie ne modifie jamais le stock. */
@RestController
@RequestMapping("/api/anomalies")
@Tag(name = "Anomalies")
public class AnomalyController {

    public enum Category { DAMAGED, COUNT_DISCREPANCY, EXPIRED, OTHER }

    public enum Status { OPEN, RESOLVED }

    public record CreateAnomaly(@NotNull UUID centerId, UUID productId, UUID lotId, @NotNull Category category,
                                @NotBlank @Size(min = 5, max = 1000) String description) {
    }

    public record ResolveAnomaly(@NotBlank @Size(max = 1000) String resolution) {
    }

    public record Anomaly(UUID id, UUID centerId, String centerName, UUID productId, String productName, UUID lotId,
                          String lotNumber, Category category, String description, Status status,
                          String reportedByName, Instant reportedAt, String resolvedByName, Instant resolvedAt,
                          String resolution) {
    }

    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final AuditService audit;

    public AnomalyController(JdbcClient jdbc, AccessPolicy access, AuditService audit) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "Anomalies du périmètre")
    public List<Anomaly> list(@AuthenticationPrincipal CurrentUser user,
                              @RequestParam(required = false) UUID centerId,
                              @RequestParam(required = false) Status status) {
        List<UUID> centers;
        if (centerId != null) {
            access.requireRead(user, centerId);
            centers = List.of(centerId);
        } else {
            centers = access.readableCenterIds(user);
        }
        if (centers.isEmpty()) {
            return List.of();
        }
        Map<String, Object> params = new HashMap<>();
        params.put("centers", centers);
        String sql = SELECT + " WHERE a.center_id IN (:centers)";
        if (status != null) {
            sql += " AND a.status = :status";
            params.put("status", status.name());
        }
        return jdbc.sql(sql + " ORDER BY a.reported_at DESC LIMIT 500").params(params).query(this::map).list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Signale une anomalie (gestionnaire du centre)")
    public Anomaly create(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody CreateAnomaly req) {
        access.requireCenterOperator(user, req.centerId());
        if (req.lotId() != null) {
            UUID lotProduct = jdbc.sql("SELECT product_id FROM lot WHERE id = :id").param("id", req.lotId())
                    .query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Lot"));
            if (req.productId() != null && !lotProduct.equals(req.productId())) {
                throw ApiException.unprocessable("LOT_MISMATCH", "This lot belongs to another product");
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO anomaly_report (id, center_id, product_id, lot_id, category, description, reported_by)
                        VALUES (:id, :c, :p, :l, :cat, :d, :by)""")
                .param("id", id).param("c", req.centerId()).param("p", req.productId()).param("l", req.lotId())
                .param("cat", req.category().name()).param("d", req.description().trim()).param("by", user.id())
                .update();
        audit.record(user, "ANOMALY_REPORTED", "ANOMALY", id, req.centerId(), req.category().name());
        return find(id);
    }

    @PostMapping("/{id}/resolve")
    @Transactional
    @Operation(summary = "Marque une anomalie résolue (responsable du district ou admin)")
    public Anomaly resolve(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                           @Valid @RequestBody ResolveAnomaly req) {
        Anomaly a = find(id);
        if (!user.is(Role.ADMIN)) {
            access.requireDistrictReviewer(user, a.centerId());
        }
        int n = jdbc.sql("""
                        UPDATE anomaly_report SET status = 'RESOLVED', resolved_by = :by, resolved_at = now(),
                            resolution = :r
                        WHERE id = :id AND status = 'OPEN'""")
                .param("by", user.id()).param("r", req.resolution().trim()).param("id", id).update();
        if (n == 0) {
            throw ApiException.conflict("INVALID_TRANSITION", "Anomaly is already resolved");
        }
        audit.record(user, "ANOMALY_RESOLVED", "ANOMALY", id, a.centerId(), null);
        return find(id);
    }

    private static final String SELECT = """
            SELECT a.id, a.center_id, c.name AS center_name, a.product_id, p.name AS product_name, a.lot_id,
                   l.lot_number, a.category, a.description, a.status, ru.display_name AS reported_by_name,
                   a.reported_at, vu.display_name AS resolved_by_name, a.resolved_at, a.resolution
            FROM anomaly_report a
            JOIN health_center c ON c.id = a.center_id
            LEFT JOIN product p ON p.id = a.product_id
            LEFT JOIN lot l ON l.id = a.lot_id
            JOIN app_user ru ON ru.id = a.reported_by
            LEFT JOIN app_user vu ON vu.id = a.resolved_by""";

    private Anomaly find(UUID id) {
        return jdbc.sql(SELECT + " WHERE a.id = :id").param("id", id).query(this::map).optional()
                .orElseThrow(() -> ApiException.notFound("Anomaly"));
    }

    private Anomaly map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        var resolvedAt = rs.getTimestamp("resolved_at");
        return new Anomaly(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class),
                rs.getString("center_name"), rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                rs.getObject("lot_id", UUID.class), rs.getString("lot_number"),
                Category.valueOf(rs.getString("category")), rs.getString("description"),
                Status.valueOf(rs.getString("status")), rs.getString("reported_by_name"),
                rs.getTimestamp("reported_at").toInstant(), rs.getString("resolved_by_name"),
                resolvedAt == null ? null : resolvedAt.toInstant(), rs.getString("resolution"));
    }
}

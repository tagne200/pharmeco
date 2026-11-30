package cm.mediflux.replenishment;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cm.mediflux.audit.AuditService;
import cm.mediflux.catalog.ProductRepository;
import cm.mediflux.common.ApiException;
import cm.mediflux.common.TimeConfig.BusinessCalendar;
import cm.mediflux.replenishment.ReplenishmentModels.ApproveRequest;
import cm.mediflux.replenishment.ReplenishmentModels.CreateRequest;
import cm.mediflux.replenishment.ReplenishmentModels.Detail;
import cm.mediflux.replenishment.ReplenishmentModels.HistoryEntry;
import cm.mediflux.replenishment.ReplenishmentModels.Line;
import cm.mediflux.replenishment.ReplenishmentModels.LineInput;
import cm.mediflux.replenishment.ReplenishmentModels.ReceiptLine;
import cm.mediflux.replenishment.ReplenishmentModels.ReceiveRequest;
import cm.mediflux.replenishment.ReplenishmentModels.Status;
import cm.mediflux.replenishment.ReplenishmentModels.Summary;
import cm.mediflux.replenishment.ReplenishmentModels.UpdateRequest;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.security.Role;
import cm.mediflux.stock.MovementRepository;
import cm.mediflux.stock.MovementRepository.MovementFilter;
import cm.mediflux.stock.MovementService;
import cm.mediflux.stock.MovementService.MovementCommand;
import cm.mediflux.stock.StockModels.MovementType;
import cm.mediflux.stock.StockModels.ProductStock;
import cm.mediflux.stock.StockQueryService;

/** Demandes de réapprovisionnement : DRAFT → SUBMITTED → APPROVED/REJECTED → RECEIVED (RM-40 à RM-43). */
@Service
public class ReplenishmentService {

    private record Header(UUID id, UUID clientRequestId, String reference, UUID centerId, String centerName,
                          UUID districtId, Status status, String note, UUID createdBy, String createdByName,
                          Instant createdAt, Instant updatedAt, int version) {
    }

    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final AuditService audit;
    private final ProductRepository products;
    private final StockQueryService stock;
    private final MovementService movementService;
    private final MovementRepository movementRepository;
    private final BusinessCalendar calendar;

    public ReplenishmentService(JdbcClient jdbc, AccessPolicy access, AuditService audit, ProductRepository products,
                                StockQueryService stock, MovementService movementService,
                                MovementRepository movementRepository, BusinessCalendar calendar) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
        this.products = products;
        this.stock = stock;
        this.movementService = movementService;
        this.movementRepository = movementRepository;
        this.calendar = calendar;
    }

    @Transactional
    public CreateResult create(CurrentUser user, CreateRequest req) {
        access.requireCenterOperator(user, req.centerId());
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))")
                .param("k", "rq:" + req.clientRequestId()).query().singleRow();
        var existing = jdbc.sql("SELECT id, center_id FROM replenishment_request WHERE client_request_id = :c")
                .param("c", req.clientRequestId())
                .query((rs, i) -> new UUID[] {rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class)})
                .optional();
        if (existing.isPresent()) {
            if (!existing.get()[1].equals(req.centerId())) {
                throw ApiException.conflict("IDEMPOTENCY_CONFLICT", "clientRequestId already used");
            }
            return new CreateResult(get(user, existing.get()[0]), true);
        }
        validateLines(req.lines());
        UUID id = UUID.randomUUID();
        long seq = jdbc.sql("SELECT nextval('replenishment_reference_seq')").query(Long.class).single();
        String reference = "RQ-" + Year.now(calendar.clock().withZone(calendar.zone())) + "-"
                + String.format("%04d", seq);
        jdbc.sql("""
                        INSERT INTO replenishment_request (id, client_request_id, reference, center_id, status, note, created_by)
                        VALUES (:id, :crid, :ref, :c, 'DRAFT', :note, :by)""")
                .param("id", id).param("crid", req.clientRequestId()).param("ref", reference)
                .param("c", req.centerId()).param("note", trim(req.note())).param("by", user.id()).update();
        insertLines(id, req.lines());
        history(id, null, Status.DRAFT, user, null);
        audit.record(user, "REPLENISHMENT_CREATED", "REPLENISHMENT", id, req.centerId(), reference);
        return new CreateResult(get(user, id), false);
    }

    public record CreateResult(Detail detail, boolean replayed) {
    }

    @Transactional
    public Detail update(CurrentUser user, UUID id, UpdateRequest req) {
        Header h = header(id);
        access.requireCenterOperator(user, h.centerId());
        if (h.status() != Status.DRAFT) {
            throw invalid(h.status(), "edit");
        }
        validateLines(req.lines());
        int n = jdbc.sql("""
                        UPDATE replenishment_request SET note = :note, updated_at = now(), version = version + 1
                        WHERE id = :id AND status = 'DRAFT'""")
                .param("id", id).param("note", trim(req.note())).update();
        if (n == 0) {
            throw invalid(h.status(), "edit");
        }
        jdbc.sql("DELETE FROM replenishment_line WHERE request_id = :id").param("id", id).update();
        insertLines(id, req.lines());
        audit.record(user, "REPLENISHMENT_UPDATED", "REPLENISHMENT", id, h.centerId(), null);
        return get(user, id);
    }

    @Transactional
    public Detail submit(CurrentUser user, UUID id, String comment) {
        Header h = header(id);
        access.requireCenterOperator(user, h.centerId());
        transition(h, Status.DRAFT, Status.SUBMITTED, user, comment);
        return get(user, id);
    }

    @Transactional
    public Detail approve(CurrentUser user, UUID id, ApproveRequest req) {
        Header h = header(id);
        access.requireDistrictReviewer(user, h.centerId());
        transition(h, Status.SUBMITTED, Status.APPROVED, user, req == null ? null : req.comment());
        Map<UUID, Integer> approved = new HashMap<>();
        if (req != null && req.lines() != null) {
            req.lines().forEach(l -> approved.put(l.productId(), l.approvedQuantity()));
        }
        jdbc.sql("UPDATE replenishment_line SET approved_quantity = requested_quantity WHERE request_id = :id")
                .param("id", id).update();
        approved.forEach((productId, qty) -> {
            int n = jdbc.sql("UPDATE replenishment_line SET approved_quantity = :q WHERE request_id = :id AND product_id = :p")
                    .param("q", qty).param("id", id).param("p", productId).update();
            if (n == 0) {
                throw ApiException.unprocessable("BUSINESS_RULE", "Product " + productId + " is not in this request");
            }
        });
        return get(user, id);
    }

    @Transactional
    public Detail reject(CurrentUser user, UUID id, String comment) {
        Header h = header(id);
        access.requireDistrictReviewer(user, h.centerId());
        if (comment == null || comment.trim().length() < 5) {
            throw ApiException.unprocessable("REASON_REQUIRED", "A rejection requires a comment (min. 5 characters)");
        }
        transition(h, Status.SUBMITTED, Status.REJECTED, user, comment);
        return get(user, id);
    }

    @Transactional
    public Detail receive(CurrentUser user, UUID id, ReceiveRequest req) {
        Header h = header(id);
        access.requireCenterOperator(user, h.centerId());
        transition(h, Status.APPROVED, Status.RECEIVED, user, req == null ? null : req.comment());
        if (req != null && req.receipts() != null) {
            var requested = lines(h).stream().map(Line::productId).collect(java.util.stream.Collectors.toSet());
            int index = 0;
            for (ReceiptLine r : req.receipts()) {
                if (!requested.contains(r.productId())) {
                    throw ApiException.unprocessable("BUSINESS_RULE", "Received product is not part of the request");
                }
                // Identifiant déterministe : une réception renvoyée ne crée pas de doublon.
                UUID crid = UUID.nameUUIDFromBytes((id + ":receipt:" + index++).getBytes(StandardCharsets.UTF_8));
                movementService.record(user, new MovementCommand(crid, h.centerId(), r.productId(), r.lotId(),
                        r.lotNumber(), r.expiryDate(), MovementType.IN, r.quantity(),
                        "Réception " + h.reference(), null, null, false, true, id));
            }
        }
        return get(user, id);
    }

    @Transactional(readOnly = true)
    public Detail get(CurrentUser user, UUID id) {
        Header h = header(id);
        access.requireRead(user, h.centerId());
        List<HistoryEntry> history = jdbc.sql("""
                        SELECT h.from_status, h.to_status, h.actor_id, u.display_name, h.comment, h.changed_at
                        FROM replenishment_status_history h JOIN app_user u ON u.id = h.actor_id
                        WHERE h.request_id = :id ORDER BY h.changed_at, h.id""")
                .param("id", id)
                .query((rs, i) -> new HistoryEntry(
                        rs.getString("from_status") == null ? null : Status.valueOf(rs.getString("from_status")),
                        Status.valueOf(rs.getString("to_status")), rs.getObject("actor_id", UUID.class),
                        rs.getString("display_name"), rs.getString("comment"),
                        rs.getTimestamp("changed_at").toInstant()))
                .list();
        var receipts = movementRepository.search(new MovementFilter(List.of(h.centerId()), null, null, null, null,
                null, id), 0, 200).items();
        return new Detail(h.id(), h.clientRequestId(), h.reference(), h.centerId(), h.centerName(), h.districtId(),
                h.status(), h.note(), h.createdBy(), h.createdByName(), h.createdAt(), h.updatedAt(), h.version(),
                lines(h), history, receipts, allowedActions(user, h));
    }

    @Transactional(readOnly = true)
    public List<Summary> list(CurrentUser user, Status status, UUID centerId, Instant from, Instant to) {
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
        StringBuilder sql = new StringBuilder("""
                SELECT r.id, r.reference, r.center_id, c.name AS center_name, r.status, r.created_at, r.updated_at,
                       u.display_name, (SELECT count(*) FROM replenishment_line l WHERE l.request_id = r.id) AS lines
                FROM replenishment_request r
                JOIN health_center c ON c.id = r.center_id JOIN app_user u ON u.id = r.created_by
                WHERE r.center_id IN (:centers)""");
        Map<String, Object> params = new HashMap<>();
        params.put("centers", centers);
        if (status != null) {
            sql.append(" AND r.status = :status");
            params.put("status", status.name());
        }
        if (from != null) {
            sql.append(" AND r.updated_at >= :from");
            params.put("from", Timestamp.from(from));
        }
        if (to != null) {
            sql.append(" AND r.updated_at < :to");
            params.put("to", Timestamp.from(to));
        }
        // Les brouillons des autres ne concernent pas le district.
        if (!user.is(Role.CENTER_MANAGER)) {
            sql.append(" AND r.status <> 'DRAFT'");
        }
        sql.append(" ORDER BY r.updated_at DESC LIMIT 500");
        return jdbc.sql(sql.toString()).params(params)
                .query((rs, i) -> new Summary(rs.getObject("id", UUID.class), rs.getString("reference"),
                        rs.getObject("center_id", UUID.class), rs.getString("center_name"),
                        Status.valueOf(rs.getString("status")), rs.getInt("lines"), rs.getString("display_name"),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()))
                .list();
    }

    // ---------------------------------------------------------------------------------------------

    private void transition(Header h, Status from, Status to, CurrentUser user, String comment) {
        if (h.status() != from) {
            throw invalid(h.status(), to.name());
        }
        // Condition sur le statut courant : deux décisions concurrentes ne peuvent pas réussir toutes les deux.
        int n = jdbc.sql("""
                        UPDATE replenishment_request SET status = :to, updated_at = now(), version = version + 1
                        WHERE id = :id AND status = :from""")
                .param("to", to.name()).param("id", h.id()).param("from", from.name()).update();
        if (n == 0) {
            throw invalid(h.status(), to.name());
        }
        history(h.id(), from, to, user, comment);
        audit.record(user, "REPLENISHMENT_" + to.name(), "REPLENISHMENT", h.id(), h.centerId(),
                h.reference() + (comment == null || comment.isBlank() ? "" : " — " + comment.trim()));
    }

    private static ApiException invalid(Status current, String action) {
        return ApiException.conflict("INVALID_TRANSITION",
                "Action '" + action + "' is not allowed when the request is " + current).with("currentStatus", current);
    }

    private void history(UUID requestId, Status from, Status to, CurrentUser user, String comment) {
        jdbc.sql("""
                        INSERT INTO replenishment_status_history (id, request_id, from_status, to_status, actor_id, comment)
                        VALUES (:id, :r, :from, :to, :actor, :comment)""")
                .param("id", UUID.randomUUID()).param("r", requestId)
                .param("from", from == null ? null : from.name()).param("to", to.name())
                .param("actor", user.id()).param("comment", trim(comment)).update();
    }

    private void validateLines(List<LineInput> lines) {
        var seen = new HashSet<UUID>();
        for (LineInput l : lines) {
            if (!seen.add(l.productId())) {
                throw ApiException.badRequest("Each product can appear only once");
            }
            products.find(l.productId()).filter(ProductRepository.Product::active)
                    .orElseThrow(() -> ApiException.notFound("Product"));
        }
    }

    private void insertLines(UUID requestId, List<LineInput> lines) {
        for (LineInput l : lines) {
            jdbc.sql("""
                            INSERT INTO replenishment_line (id, request_id, product_id, requested_quantity)
                            VALUES (:id, :r, :p, :q)""")
                    .param("id", UUID.randomUUID()).param("r", requestId).param("p", l.productId())
                    .param("q", l.quantity()).update();
        }
    }

    private Header header(UUID id) {
        return jdbc.sql("""
                        SELECT r.id, r.client_request_id, r.reference, r.center_id, c.name AS center_name, c.district_id,
                               r.status, r.note, r.created_by, u.display_name, r.created_at, r.updated_at, r.version
                        FROM replenishment_request r
                        JOIN health_center c ON c.id = r.center_id JOIN app_user u ON u.id = r.created_by
                        WHERE r.id = :id""")
                .param("id", id)
                .query((rs, i) -> new Header(rs.getObject("id", UUID.class),
                        rs.getObject("client_request_id", UUID.class), rs.getString("reference"),
                        rs.getObject("center_id", UUID.class), rs.getString("center_name"),
                        rs.getObject("district_id", UUID.class), Status.valueOf(rs.getString("status")),
                        rs.getString("note"), rs.getObject("created_by", UUID.class), rs.getString("display_name"),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                        rs.getInt("version")))
                .optional().orElseThrow(() -> ApiException.notFound("Replenishment request"));
    }

    private List<Line> lines(Header h) {
        Map<UUID, ProductStock> current = new HashMap<>();
        // Lecture interne : l'accès au centre a déjà été vérifié par l'appelant.
        stockSnapshot(h.centerId()).forEach(p -> current.put(p.productId(), p));
        List<Line> out = new ArrayList<>();
        jdbc.sql("""
                        SELECT l.id, l.product_id, p.code, p.name, p.unit, l.requested_quantity, l.approved_quantity
                        FROM replenishment_line l JOIN product p ON p.id = l.product_id
                        WHERE l.request_id = :id ORDER BY p.name""")
                .param("id", h.id())
                .query((rs, i) -> {
                    UUID pid = rs.getObject("product_id", UUID.class);
                    ProductStock ps = current.get(pid);
                    return new Line(rs.getObject("id", UUID.class), pid, rs.getString("code"), rs.getString("name"),
                            rs.getString("unit"), rs.getInt("requested_quantity"),
                            (Integer) rs.getObject("approved_quantity"),
                            ps == null ? 0 : ps.quantity(), ps == null ? null : ps.threshold(),
                            ps == null ? null : ps.status());
                })
                .list().forEach(out::add);
        return out;
    }

    private List<ProductStock> stockSnapshot(UUID centerId) {
        return stock.centerStock(SYSTEM_READER, centerId);
    }

    /** Lecteur interne à portée administrateur, utilisé uniquement après contrôle d'accès. */
    private static final CurrentUser SYSTEM_READER = new CurrentUser(new UUID(0, 0), "system", "system", Role.ADMIN,
            null, null, "fr");

    private List<String> allowedActions(CurrentUser user, Header h) {
        List<String> actions = new ArrayList<>();
        boolean operator = user.is(Role.CENTER_MANAGER) && h.centerId().equals(user.centerId());
        boolean reviewer = user.is(Role.DISTRICT_MANAGER) && Objects.equals(user.districtId(), h.districtId());
        switch (h.status()) {
            case DRAFT -> {
                if (operator) {
                    actions.add("EDIT");
                    actions.add("SUBMIT");
                }
            }
            case SUBMITTED -> {
                if (reviewer) {
                    actions.add("APPROVE");
                    actions.add("REJECT");
                }
            }
            case APPROVED -> {
                if (operator) {
                    actions.add("RECEIVE");
                }
            }
            default -> {
            }
        }
        return actions;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

package cm.mediflux.stock;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import cm.mediflux.common.PageResult;
import cm.mediflux.stock.StockModels.MovementType;
import cm.mediflux.stock.StockModels.MovementView;

@Repository
public class MovementRepository {

    public record Lot(UUID id, UUID productId, String lotNumber, java.time.LocalDate expiryDate) {
    }

    public record MovementFilter(List<UUID> centerIds, UUID productId, UUID lotId, MovementType type, Instant from,
                                 Instant to, UUID replenishmentId) {
    }

    private static final String SELECT = """
            SELECT m.id, m.client_request_id, m.center_id, c.name AS center_name, m.product_id, p.name AS product_name,
                   p.unit, m.lot_id, l.lot_number, l.expiry_date, m.movement_type, m.quantity_delta, m.reason,
                   m.corrects_movement_id, m.replenishment_id, m.occurred_at, m.recorded_at, m.recorded_by,
                   u.display_name AS recorded_by_name, m.recorded_offline
            FROM stock_movement m
            JOIN health_center c ON c.id = m.center_id
            JOIN product p ON p.id = m.product_id
            JOIN lot l ON l.id = m.lot_id
            JOIN app_user u ON u.id = m.recorded_by""";

    private final JdbcClient jdbc;

    public MovementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<MovementView> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE m.id = :id").param("id", id).query(MovementRepository::map).optional();
    }

    public Optional<MovementView> findByClientRequestId(UUID id) {
        return jdbc.sql(SELECT + " WHERE m.client_request_id = :id").param("id", id)
                .query(MovementRepository::map).optional();
    }

    /** RM-22 : mouvement très proche (doublon probable d'une saisie hors connexion). */
    public Optional<UUID> findPossibleDuplicate(UUID centerId, UUID lotId, MovementType type, int delta,
                                                Instant occurredAt, int windowMinutes) {
        return jdbc.sql("""
                        SELECT id FROM stock_movement
                        WHERE center_id = :c AND lot_id = :l AND movement_type = :t AND quantity_delta = :d
                          AND occurred_at BETWEEN :from AND :to
                        ORDER BY recorded_at DESC LIMIT 1""")
                .param("c", centerId).param("l", lotId).param("t", type.name()).param("d", delta)
                .param("from", Timestamp.from(occurredAt.minusSeconds(windowMinutes * 60L)))
                .param("to", Timestamp.from(occurredAt.plusSeconds(windowMinutes * 60L)))
                .query(UUID.class).optional();
    }

    public void insert(UUID id, UUID clientRequestId, UUID centerId, UUID productId, UUID lotId, MovementType type,
                       int delta, String reason, UUID correctsId, UUID replenishmentId, Instant occurredAt,
                       UUID recordedBy, boolean offline) {
        jdbc.sql("""
                        INSERT INTO stock_movement (id, client_request_id, center_id, product_id, lot_id, movement_type,
                            quantity_delta, reason, corrects_movement_id, replenishment_id, occurred_at, recorded_by,
                            recorded_offline)
                        VALUES (:id, :crid, :c, :p, :l, :t, :d, :reason, :corrects, :repl, :occurred, :by, :offline)""")
                .param("id", id).param("crid", clientRequestId).param("c", centerId).param("p", productId)
                .param("l", lotId).param("t", type.name()).param("d", delta).param("reason", reason)
                .param("corrects", correctsId).param("repl", replenishmentId)
                .param("occurred", Timestamp.from(occurredAt)).param("by", recordedBy).param("offline", offline)
                .update();
    }

    public Optional<Lot> findLot(UUID id) {
        return jdbc.sql("SELECT id, product_id, lot_number, expiry_date FROM lot WHERE id = :id").param("id", id)
                .query(MovementRepository::mapLot).optional();
    }

    public Optional<Lot> findLot(UUID productId, String lotNumber) {
        return jdbc.sql("SELECT id, product_id, lot_number, expiry_date FROM lot WHERE product_id = :p AND lot_number = :n")
                .param("p", productId).param("n", lotNumber).query(MovementRepository::mapLot).optional();
    }

    public Lot insertLot(UUID productId, String lotNumber, java.time.LocalDate expiry) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO lot (id, product_id, lot_number, expiry_date) VALUES (:id, :p, :n, :e)")
                .param("id", id).param("p", productId).param("n", lotNumber).param("e", java.sql.Date.valueOf(expiry))
                .update();
        return new Lot(id, productId, lotNumber, expiry);
    }

    /** Verrou transactionnel : sérialise les écritures concurrentes sur une même clé. */
    public void lock(String key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))").param("k", key).query().singleRow();
    }

    public PageResult<MovementView> search(MovementFilter f, int page, int size) {
        if (f.centerIds().isEmpty()) {
            return new PageResult<>(List.of(), page, size, 0);
        }
        List<String> where = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        where.add("m.center_id IN (:centers)");
        params.put("centers", f.centerIds());
        if (f.productId() != null) {
            where.add("m.product_id = :product");
            params.put("product", f.productId());
        }
        if (f.lotId() != null) {
            where.add("m.lot_id = :lot");
            params.put("lot", f.lotId());
        }
        if (f.type() != null) {
            where.add("m.movement_type = :type");
            params.put("type", f.type().name());
        }
        if (f.from() != null) {
            where.add("m.occurred_at >= :from");
            params.put("from", Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            where.add("m.occurred_at < :to");
            params.put("to", Timestamp.from(f.to()));
        }
        if (f.replenishmentId() != null) {
            where.add("m.replenishment_id = :repl");
            params.put("repl", f.replenishmentId());
        }
        String clause = " WHERE " + String.join(" AND ", where);
        long total = jdbc.sql("SELECT count(*) FROM stock_movement m" + clause).params(params)
                .query(Long.class).single();
        List<MovementView> items = jdbc.sql(SELECT + clause
                        + " ORDER BY m.occurred_at DESC, m.recorded_at DESC LIMIT :limit OFFSET :offset")
                .params(params).param("limit", size).param("offset", page * size)
                .query(MovementRepository::map).list();
        return new PageResult<>(items, page, size, total);
    }

    private static Lot mapLot(ResultSet rs, int i) throws SQLException {
        return new Lot(rs.getObject("id", UUID.class), rs.getObject("product_id", UUID.class),
                rs.getString("lot_number"), rs.getDate("expiry_date").toLocalDate());
    }

    private static MovementView map(ResultSet rs, int i) throws SQLException {
        return new MovementView(rs.getObject("id", UUID.class), rs.getObject("client_request_id", UUID.class),
                rs.getObject("center_id", UUID.class), rs.getString("center_name"),
                rs.getObject("product_id", UUID.class), rs.getString("product_name"), rs.getString("unit"),
                rs.getObject("lot_id", UUID.class), rs.getString("lot_number"),
                rs.getDate("expiry_date").toLocalDate(), MovementType.valueOf(rs.getString("movement_type")),
                rs.getInt("quantity_delta"), rs.getString("reason"), rs.getObject("corrects_movement_id", UUID.class),
                rs.getObject("replenishment_id", UUID.class), rs.getTimestamp("occurred_at").toInstant(),
                rs.getTimestamp("recorded_at").toInstant(), rs.getObject("recorded_by", UUID.class),
                rs.getString("recorded_by_name"), rs.getBoolean("recorded_offline"));
    }
}

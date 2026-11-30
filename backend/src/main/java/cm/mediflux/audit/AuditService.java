package cm.mediflux.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import cm.mediflux.common.PageResult;
import cm.mediflux.security.CurrentUser;

/** Journal d'audit en ajout seul (RM-60). Écrit dans la transaction de l'opération auditée. */
@Service
public class AuditService {

    public record AuditEntry(long id, Instant occurredAt, UUID actorId, String actorName, String action,
                             String entityType, String entityId, UUID centerId, String details) {
    }

    private final JdbcClient jdbc;

    public AuditService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(CurrentUser actor, String action, String entityType, Object entityId, UUID centerId,
                       String details) {
        insert(actor == null ? null : actor.id(), actor == null ? null : actor.username(), action, entityType,
                entityId, centerId, details);
    }

    /** Pour les événements hors transaction métier (ex. échec de connexion). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordStandalone(UUID actorId, String actorName, String action, String details) {
        insert(actorId, actorName, action, null, null, null, details);
    }

    private void insert(UUID actorId, String actorName, String action, String entityType, Object entityId,
                        UUID centerId, String details) {
        jdbc.sql("""
                        INSERT INTO audit_log (actor_id, actor_name, action, entity_type, entity_id, center_id, details)
                        VALUES (:actorId, :actorName, :action, :entityType, :entityId, :centerId, :details)""")
                .param("actorId", actorId)
                .param("actorName", actorName == null ? null : truncate(actorName, 64))
                .param("action", action)
                .param("entityType", entityType)
                .param("entityId", entityId == null ? null : entityId.toString())
                .param("centerId", centerId)
                .param("details", details == null ? null : truncate(details, 2000))
                .update();
    }

    @Transactional(readOnly = true)
    public PageResult<AuditEntry> list(String action, int page, int size) {
        String where = action == null || action.isBlank() ? "" : " WHERE action = :action";
        var count = jdbc.sql("SELECT count(*) FROM audit_log" + where);
        var select = jdbc.sql("""
                SELECT id, occurred_at, actor_id, actor_name, action, entity_type, entity_id, center_id, details
                FROM audit_log""" + where + " ORDER BY occurred_at DESC, id DESC LIMIT :limit OFFSET :offset");
        if (!where.isEmpty()) {
            count = count.param("action", action);
            select = select.param("action", action);
        }
        long total = count.query(Long.class).single();
        List<AuditEntry> items = select.param("limit", size).param("offset", page * size)
                .query((rs, i) -> new AuditEntry(rs.getLong("id"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getObject("actor_id", UUID.class), rs.getString("actor_name"), rs.getString("action"),
                        rs.getString("entity_type"), rs.getString("entity_id"),
                        rs.getObject("center_id", UUID.class), rs.getString("details")))
                .list();
        return new PageResult<>(items, page, size, total);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}

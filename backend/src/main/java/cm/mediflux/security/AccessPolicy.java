package cm.mediflux.security;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import cm.mediflux.common.ApiException;

/**
 * Point unique de décision pour le cloisonnement centres / districts (RM-01).
 * Chaque service appelle ces méthodes avant de lire ou d'écrire.
 */
@Component
public class AccessPolicy {

    private final JdbcClient jdbc;

    public AccessPolicy(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Centres visibles par l'utilisateur. */
    public List<UUID> readableCenterIds(CurrentUser user) {
        return switch (user.role()) {
            case ADMIN -> jdbc.sql("SELECT id FROM health_center").query(UUID.class).list();
            case DISTRICT_MANAGER -> jdbc.sql("SELECT id FROM health_center WHERE district_id = :d")
                    .param("d", user.districtId()).query(UUID.class).list();
            case CENTER_MANAGER -> List.of(user.centerId());
        };
    }

    public void requireRead(CurrentUser user, UUID centerId) {
        if (!canRead(user, centerId)) {
            throw ApiException.forbidden();
        }
    }

    public boolean canRead(CurrentUser user, UUID centerId) {
        return switch (user.role()) {
            case ADMIN -> true;
            case CENTER_MANAGER -> centerId.equals(user.centerId());
            case DISTRICT_MANAGER -> user.districtId().equals(districtOf(centerId));
        };
    }

    /** Saisie de stock, anomalies et demandes : gestionnaire de ce centre uniquement. */
    public void requireCenterOperator(CurrentUser user, UUID centerId) {
        if (!(user.is(Role.CENTER_MANAGER) && centerId.equals(user.centerId()))) {
            throw ApiException.forbidden();
        }
    }

    /** Examen des demandes et résolution d'anomalies : responsable du district du centre. */
    public void requireDistrictReviewer(CurrentUser user, UUID centerId) {
        if (!(user.is(Role.DISTRICT_MANAGER) && user.districtId().equals(districtOf(centerId)))) {
            throw ApiException.forbidden();
        }
    }

    /** Seuils : responsable du district ou administrateur. */
    public void requireThresholdEditor(CurrentUser user, UUID centerId) {
        boolean ok = user.is(Role.ADMIN)
                || (user.is(Role.DISTRICT_MANAGER) && user.districtId().equals(districtOf(centerId)));
        if (!ok) {
            throw ApiException.forbidden();
        }
    }

    public UUID districtOf(UUID centerId) {
        return jdbc.sql("SELECT district_id FROM health_center WHERE id = :id").param("id", centerId)
                .query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Center"));
    }
}

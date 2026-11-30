package cm.mediflux.security;

import java.util.UUID;

/** Utilisateur authentifié, relu en base à chaque requête (RM-02). */
public record CurrentUser(
        UUID id,
        String username,
        String displayName,
        Role role,
        UUID centerId,
        UUID districtId,
        String preferredLocale) {

    public boolean is(Role r) {
        return role == r;
    }
}

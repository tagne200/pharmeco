package cm.mediflux.security;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    public record UserRow(UUID id, String username, String displayName, String passwordHash, Role role,
                          UUID centerId, UUID districtId, String preferredLocale, boolean active) {
        public CurrentUser toCurrentUser() {
            return new CurrentUser(id, username, displayName, role, centerId, districtId, preferredLocale);
        }
    }

    private static final String SELECT = """
            SELECT id, username, display_name, password_hash, role, center_id, district_id, preferred_locale, active
            FROM app_user""";

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> findByUsername(String username) {
        return jdbc.sql(SELECT + " WHERE lower(username) = lower(:u)").param("u", username)
                .query(UserRepository::map).optional();
    }

    public Optional<UserRow> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(UserRepository::map).optional();
    }

    private static UserRow map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new UserRow(
                rs.getObject("id", UUID.class),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("password_hash"),
                Role.valueOf(rs.getString("role")),
                rs.getObject("center_id", UUID.class),
                rs.getObject("district_id", UUID.class),
                rs.getString("preferred_locale"),
                rs.getBoolean("active"));
    }
}

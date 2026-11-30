package cm.mediflux.organization;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrganizationRepository {

    public record District(UUID id, String code, String name) {
    }

    public record Center(UUID id, String code, String name, UUID districtId, String districtName, String locality,
                         boolean active) {
    }

    private static final String CENTER_SELECT = """
            SELECT c.id, c.code, c.name, c.district_id, d.name AS district_name, c.locality, c.active
            FROM health_center c JOIN district d ON d.id = c.district_id""";

    private final JdbcClient jdbc;

    public OrganizationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<District> districts() {
        return jdbc.sql("SELECT id, code, name FROM district ORDER BY name")
                .query((rs, i) -> new District(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getString("name")))
                .list();
    }

    public List<Center> centers(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(CENTER_SELECT + " WHERE c.id IN (:ids) ORDER BY d.name, c.name").param("ids", ids)
                .query(OrganizationRepository::mapCenter).list();
    }

    public List<Center> allCenters() {
        return jdbc.sql(CENTER_SELECT + " ORDER BY d.name, c.name").query(OrganizationRepository::mapCenter).list();
    }

    public Optional<Center> center(UUID id) {
        return jdbc.sql(CENTER_SELECT + " WHERE c.id = :id").param("id", id)
                .query(OrganizationRepository::mapCenter).optional();
    }

    public void insertDistrict(UUID id, String code, String name) {
        jdbc.sql("INSERT INTO district (id, code, name) VALUES (:id, :code, :name)")
                .param("id", id).param("code", code).param("name", name).update();
    }

    public void insertCenter(UUID id, String code, String name, UUID districtId, String locality) {
        jdbc.sql("""
                INSERT INTO health_center (id, code, name, district_id, locality)
                VALUES (:id, :code, :name, :district, :locality)""")
                .param("id", id).param("code", code).param("name", name).param("district", districtId)
                .param("locality", locality).update();
    }

    public int updateCenter(UUID id, String name, UUID districtId, String locality, boolean active) {
        return jdbc.sql("""
                UPDATE health_center SET name = :name, district_id = :district, locality = :locality, active = :active
                WHERE id = :id""")
                .param("id", id).param("name", name).param("district", districtId).param("locality", locality)
                .param("active", active).update();
    }

    private static Center mapCenter(ResultSet rs, int i) throws SQLException {
        return new Center(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getObject("district_id", UUID.class), rs.getString("district_name"), rs.getString("locality"),
                rs.getBoolean("active"));
    }
}

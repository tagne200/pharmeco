package cm.mediflux.catalog;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProductRepository {

    public record Product(UUID id, String code, String name, String category, String unit, boolean demo,
                          boolean active) {
    }

    private static final String SELECT = "SELECT id, code, name, category, unit, is_demo, active FROM product";

    private final JdbcClient jdbc;

    public ProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Product> all(boolean activeOnly) {
        return jdbc.sql(SELECT + (activeOnly ? " WHERE active" : "") + " ORDER BY name")
                .query(ProductRepository::map).list();
    }

    public Optional<Product> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(ProductRepository::map).optional();
    }

    public void insert(UUID id, String code, String name, String category, String unit) {
        jdbc.sql("""
                INSERT INTO product (id, code, name, category, unit, is_demo)
                VALUES (:id, :code, :name, :category, :unit, TRUE)""")
                .param("id", id).param("code", code).param("name", name).param("category", category)
                .param("unit", unit).update();
    }

    public int update(UUID id, String name, String category, String unit, boolean active) {
        return jdbc.sql("UPDATE product SET name = :name, category = :category, unit = :unit, active = :active WHERE id = :id")
                .param("id", id).param("name", name).param("category", category).param("unit", unit)
                .param("active", active).update();
    }

    private static Product map(ResultSet rs, int i) throws SQLException {
        return new Product(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("category"), rs.getString("unit"), rs.getBoolean("is_demo"), rs.getBoolean("active"));
    }
}

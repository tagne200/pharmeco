package cm.mediflux.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base des tests d'intégration : vraie base PostgreSQL (Testcontainers), vrai serveur HTTP, vraie sécurité.
 * Le conteneur est partagé par toutes les classes (motif singleton) ; la base est vidée avant chaque test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mediflux.security.allow-ephemeral-secret=true",
        "mediflux.demo.enabled=false"})
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "integration-" + UUID.randomUUID();

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static String cachedHash;

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    /** Jeu de données minimal : 2 districts, 3 centres (A1, A2 dans le district A ; B1 dans B), 2 produits. */
    protected UUID districtA, districtB, centerA1, centerA2, centerB1, productX, productY;

    @BeforeEach
    void resetDatabase() {
        jdbc.sql("""
                TRUNCATE audit_log, anomaly_report, replenishment_status_history, replenishment_line,
                         stock_movement, replenishment_request, lot, stock_threshold, app_user, product,
                         health_center, district CASCADE""").update();
        if (cachedHash == null) {
            cachedHash = passwordEncoder.encode(PASSWORD);
        }
        districtA = insert("district", "DA", "District test A", null);
        districtB = insert("district", "DB", "District test B", null);
        centerA1 = insert("health_center", "A1", "Centre test A1", districtA);
        centerA2 = insert("health_center", "A2", "Centre test A2", districtA);
        centerB1 = insert("health_center", "B1", "Centre test B1", districtB);
        productX = product("TX", "Produit test X");
        productY = product("TY", "Produit test Y");
        user("admin", "ADMIN", null, null);
        user("dist.a", "DISTRICT_MANAGER", null, districtA);
        user("dist.b", "DISTRICT_MANAGER", null, districtB);
        user("mgr.a1", "CENTER_MANAGER", centerA1, null);
        user("mgr.a2", "CENTER_MANAGER", centerA2, null);
        user("mgr.b1", "CENTER_MANAGER", centerB1, null);
    }

    private UUID insert(String table, String code, String name, UUID district) {
        UUID id = UUID.randomUUID();
        if (table.equals("district")) {
            jdbc.sql("INSERT INTO district (id, code, name) VALUES (:id, :c, :n)")
                    .param("id", id).param("c", code).param("n", name).update();
        } else {
            jdbc.sql("INSERT INTO health_center (id, code, name, district_id) VALUES (:id, :c, :n, :d)")
                    .param("id", id).param("c", code).param("n", name).param("d", district).update();
        }
        return id;
    }

    private UUID product(String code, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO product (id, code, name, category, unit) VALUES (:id, :c, :n, 'Test', 'unité')")
                .param("id", id).param("c", code).param("n", name).update();
        return id;
    }

    protected UUID user(String username, String role, UUID center, UUID district) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO app_user (id, username, display_name, password_hash, role, center_id, district_id)
                        VALUES (:id, :u, :u, :h, :r, :c, :d)""")
                .param("id", id).param("u", username).param("h", cachedHash).param("r", role)
                .param("c", center).param("d", district).update();
        return id;
    }

    protected void threshold(UUID center, UUID product, int min) {
        jdbc.sql("INSERT INTO stock_threshold (center_id, product_id, min_quantity) VALUES (:c, :p, :q)")
                .param("c", center).param("p", product).param("q", min).update();
    }

    protected UUID lot(UUID product, String number, LocalDate expiry) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO lot (id, product_id, lot_number, expiry_date) VALUES (:id, :p, :n, :e)")
                .param("id", id).param("p", product).param("n", number).param("e", Date.valueOf(expiry)).update();
        return id;
    }

    // ---- HTTP ------------------------------------------------------------------------------------

    public record Response(int status, JsonNode body, Map<String, List<String>> headers) {
        public String code() {
            return body == null || body.get("code") == null ? null : body.get("code").asString();
        }

        public String header(String name) {
            return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).findFirst()
                    .map(e -> e.getValue().getFirst()).orElse(null);
        }
    }

    protected String login(String username) {
        Response r = call("POST", "/api/auth/login", null, Map.of("username", username, "password", PASSWORD));
        if (r.status() != 200) {
            throw new IllegalStateException("Login failed for " + username + ": " + r);
        }
        return r.body().get("token").asString();
    }

    protected Response get(String token, String path) {
        return call("GET", path, token, null);
    }

    protected Response post(String token, String path, Object body) {
        return call("POST", path, token, body);
    }

    protected Response put(String token, String path, Object body) {
        return call("PUT", path, token, body);
    }

    protected Response call(String method, String path, String token, Object body) {
        try {
            var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("Accept", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            if (body != null) {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> res = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode node = res.body() == null || res.body().isBlank() ? null : JSON.readTree(res.body());
            return new Response(res.statusCode(), node, res.headers().map());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected static Map<String, Object> movement(UUID center, UUID product, UUID lot, String type, int quantity) {
        var m = new java.util.HashMap<String, Object>();
        m.put("clientRequestId", UUID.randomUUID().toString());
        m.put("centerId", center.toString());
        m.put("productId", product.toString());
        if (lot != null) {
            m.put("lotId", lot.toString());
        }
        m.put("type", type);
        m.put("quantity", quantity);
        return m;
    }
}

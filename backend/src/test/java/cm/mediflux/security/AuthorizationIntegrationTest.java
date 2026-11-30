package cm.mediflux.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import cm.mediflux.support.IntegrationTestBase;
import tools.jackson.databind.JsonNode;

/** Cloisonnement par rôle, centre et district, vérifié côté serveur (RM-01, RM-02). */
class AuthorizationIntegrationTest extends IntegrationTestBase {

    @Test
    void loginSucceedsAndFailsGenerically() {
        var ok = post(null, "/api/auth/login", Map.of("username", "mgr.a1", "password", PASSWORD));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body().get("user").get("role").asString()).isEqualTo("CENTER_MANAGER");
        assertThat(ok.body().get("user").get("passwordHash")).isNull();

        var bad = post(null, "/api/auth/login", Map.of("username", "mgr.a1", "password", "wrong-password"));
        var unknown = post(null, "/api/auth/login", Map.of("username", "nobody", "password", "wrong-password"));
        assertThat(bad.status()).isEqualTo(401);
        assertThat(bad.code()).isEqualTo("BAD_CREDENTIALS");
        assertThat(unknown.body().get("detail").asString()).isEqualTo(bad.body().get("detail").asString());

        long failures = jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'LOGIN_FAILED'").query(Long.class)
                .single();
        assertThat(failures).isEqualTo(2);
    }

    @Test
    void requestsWithoutValidTokenAreRejected() {
        assertThat(get(null, "/api/dashboard").status()).isEqualTo(401);
        var forged = get("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.invalid", "/api/dashboard");
        assertThat(forged.status()).isEqualTo(401);
        assertThat(forged.code()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void deactivatedAccountLosesAccessImmediately_RM02() {
        String token = login("mgr.a1");
        assertThat(get(token, "/api/auth/me").status()).isEqualTo(200);
        jdbc.sql("UPDATE app_user SET active = FALSE WHERE username = 'mgr.a1'").update();
        assertThat(get(token, "/api/auth/me").status()).isEqualTo(401);
    }

    @Test
    void centerManagerSeesOnlyOwnCenter() {
        String token = login("mgr.a1");
        assertThat(get(token, "/api/centers/" + centerA1 + "/stock").status()).isEqualTo(200);
        var other = get(token, "/api/centers/" + centerA2 + "/stock");
        assertThat(other.status()).isEqualTo(403);
        assertThat(other.code()).isEqualTo("ACCESS_DENIED");
        assertThat(get(token, "/api/movements?centerId=" + centerB1).status()).isEqualTo(403);

        JsonNode centers = get(token, "/api/centers").body();
        assertThat(centers.size()).isEqualTo(1);
        assertThat(centers.get(0).get("centerId").asString()).isEqualTo(centerA1.toString());
    }

    @Test
    void movementHistoryIsScopedWithoutExplicitFilter() {
        UUID lotA1 = lot(productX, "L-A1", LocalDate.now().plusYears(1));
        post(login("mgr.a1"), "/api/movements", movement(centerA1, productX, lotA1, "IN", 5));
        post(login("mgr.b1"), "/api/movements", movement(centerB1, productX, lotA1, "IN", 7));

        JsonNode a1 = get(login("mgr.a1"), "/api/movements").body();
        assertThat(a1.get("total").asInt()).isEqualTo(1);
        JsonNode distA = get(login("dist.a"), "/api/movements").body();
        assertThat(distA.get("total").asInt()).isEqualTo(1);
        JsonNode admin = get(login("admin"), "/api/movements").body();
        assertThat(admin.get("total").asInt()).isEqualTo(2);
    }

    @Test
    void onlyTheCenterManagerOfTheCenterCanRecordMovements() {
        UUID lotX = lot(productX, "L-1", LocalDate.now().plusYears(1));
        var m = movement(centerA1, productX, lotX, "IN", 10);
        assertThat(post(login("mgr.a2"), "/api/movements", m).status()).isEqualTo(403);
        assertThat(post(login("dist.a"), "/api/movements", m).status()).isEqualTo(403);
        assertThat(post(login("admin"), "/api/movements", m).status()).isEqualTo(403);
        assertThat(post(login("mgr.a1"), "/api/movements", m).status()).isEqualTo(201);
    }

    @Test
    void districtManagerSeesOnlyOwnDistrict() {
        String token = login("dist.a");
        assertThat(get(token, "/api/centers/" + centerA2 + "/stock").status()).isEqualTo(200);
        assertThat(get(token, "/api/centers/" + centerB1 + "/stock").status()).isEqualTo(403);
        assertThat(get(token, "/api/centers").body().size()).isEqualTo(2);
        assertThat(get(token, "/api/dashboard?centerId=" + centerB1).status()).isEqualTo(403);
    }

    @Test
    void thresholdsAreEditableByDistrictOfCenterOrAdminOnly() {
        var body = Map.of("minQuantity", 25);
        String path = "/api/centers/" + centerA1 + "/thresholds/" + productX;
        assertThat(put(login("mgr.a1"), path, body).status()).isEqualTo(403);
        assertThat(put(login("dist.b"), path, body).status()).isEqualTo(403);
        assertThat(put(login("dist.a"), path, body).status()).isEqualTo(200);
        assertThat(put(login("admin"), path, Map.of("minQuantity", 30)).body().get("threshold").asInt())
                .isEqualTo(30);
    }

    @Test
    void administrationIsReservedToAdmins() {
        assertThat(get(login("mgr.a1"), "/api/admin/users").status()).isEqualTo(403);
        assertThat(get(login("dist.a"), "/api/admin/users").status()).isEqualTo(403);
        assertThat(get(login("admin"), "/api/admin/users").status()).isEqualTo(200);
        assertThat(put(login("dist.a"), "/api/admin/settings",
                Map.of("expiryWarningDays", 10, "riskWindowDays", 10)).status()).isEqualTo(403);
    }

    @Test
    void adminCreatesUsersWithConsistentScope() {
        String admin = login("admin");
        var missingCenter = post(admin, "/api/admin/users", Map.of("username", "new.mgr", "displayName", "Nouveau",
                "role", "CENTER_MANAGER", "password", "a-long-enough-password"));
        assertThat(missingCenter.status()).isEqualTo(400);

        var created = post(admin, "/api/admin/users", Map.of("username", "new.mgr", "displayName", "Nouveau",
                "role", "CENTER_MANAGER", "centerId", centerA2.toString(), "password", "a-long-enough-password"));
        assertThat(created.status()).isEqualTo(201);
        String hash = jdbc.sql("SELECT password_hash FROM app_user WHERE username = 'new.mgr'").query(String.class)
                .single();
        assertThat(hash).startsWith("$2").doesNotContain("a-long-enough-password");

        var dup = post(admin, "/api/admin/users", Map.of("username", "new.mgr", "displayName", "Nouveau",
                "role", "ADMIN", "password", "a-long-enough-password"));
        assertThat(dup.status()).isEqualTo(409);
    }
}

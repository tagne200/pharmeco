package cm.mediflux.replenishment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import cm.mediflux.support.IntegrationTestBase;
import tools.jackson.databind.JsonNode;

/** Circuit DRAFT → SUBMITTED → APPROVED/REJECTED → RECEIVED (RM-40 à RM-43). */
class ReplenishmentIntegrationTest extends IntegrationTestBase {

    private Map<String, Object> draft(UUID center, int qty) {
        return Map.of("clientRequestId", UUID.randomUUID().toString(), "centerId", center.toString(),
                "note", "Besoin test", "lines", List.of(Map.of("productId", productX.toString(), "quantity", qty)));
    }

    @Test
    void fullWorkflowKeepsHistoryAndCreatesReceiptMovements() {
        String mgr = login("mgr.a1");
        String dist = login("dist.a");

        var created = post(mgr, "/api/replenishments", draft(centerA1, 100));
        assertThat(created.status()).isEqualTo(201);
        String id = created.body().get("id").asString();
        assertThat(created.body().get("status").asString()).isEqualTo("DRAFT");
        assertThat(created.body().get("reference").asString()).startsWith("RQ-");

        // Le district ne voit pas les brouillons et ne peut pas les approuver.
        assertThat(post(dist, "/api/replenishments/" + id + "/approve", Map.of()).code())
                .isEqualTo("INVALID_TRANSITION");

        var submitted = post(mgr, "/api/replenishments/" + id + "/submit", Map.of());
        assertThat(submitted.body().get("status").asString()).isEqualTo("SUBMITTED");
        assertThat(submitted.body().get("allowedActions").size()).isZero();

        JsonNode asDistrict = get(dist, "/api/replenishments/" + id).body();
        assertThat(asDistrict.get("allowedActions").toString()).contains("APPROVE", "REJECT");

        var approved = post(dist, "/api/replenishments/" + id + "/approve",
                Map.of("comment", "OK partiel", "lines",
                        List.of(Map.of("productId", productX.toString(), "approvedQuantity", 80))));
        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.body().get("lines").get(0).get("approvedQuantity").asInt()).isEqualTo(80);

        var received = post(mgr, "/api/replenishments/" + id + "/receive", Map.of("receipts", List.of(Map.of(
                "productId", productX.toString(), "lotNumber", "RCPT-1",
                "expiryDate", LocalDate.now().plusYears(1).toString(), "quantity", 80))));
        assertThat(received.status()).isEqualTo(200);
        assertThat(received.body().get("status").asString()).isEqualTo("RECEIVED");
        assertThat(received.body().get("receiptMovements").size()).isEqualTo(1);
        assertThat(received.body().get("lines").get(0).get("currentQuantity").asLong()).isEqualTo(80);

        JsonNode history = received.body().get("history");
        assertThat(history.size()).isEqualTo(4);
        assertThat(history.get(0).get("toStatus").asString()).isEqualTo("DRAFT");
        assertThat(history.get(2).get("toStatus").asString()).isEqualTo("APPROVED");
        assertThat(history.get(2).get("actorName").asString()).isEqualTo("dist.a");
        assertThat(history.get(2).get("comment").asString()).isEqualTo("OK partiel");

        // Une réception déjà faite ne peut pas être rejouée.
        assertThat(post(mgr, "/api/replenishments/" + id + "/receive", Map.of()).status()).isEqualTo(409);
    }

    @Test
    void creationIsIdempotent() {
        String mgr = login("mgr.a1");
        var body = draft(centerA1, 10);
        var first = post(mgr, "/api/replenishments", body);
        var second = post(mgr, "/api/replenishments", body);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
    }

    @Test
    void reviewerMustBelongToTheDistrictAndRejectionNeedsAComment() {
        String mgr = login("mgr.a1");
        String id = post(mgr, "/api/replenishments", draft(centerA1, 10)).body().get("id").asString();
        post(mgr, "/api/replenishments/" + id + "/submit", Map.of());

        assertThat(post(mgr, "/api/replenishments/" + id + "/approve", Map.of()).status()).isEqualTo(403);
        assertThat(post(login("dist.b"), "/api/replenishments/" + id + "/approve", Map.of()).status())
                .isEqualTo(403);
        assertThat(get(login("dist.b"), "/api/replenishments/" + id).status()).isEqualTo(403);

        String dist = login("dist.a");
        var noComment = post(dist, "/api/replenishments/" + id + "/reject", Map.of());
        assertThat(noComment.status()).isEqualTo(422);
        assertThat(noComment.code()).isEqualTo("REASON_REQUIRED");

        var rejected = post(dist, "/api/replenishments/" + id + "/reject", Map.of("comment", "Stock suffisant"));
        assertThat(rejected.body().get("status").asString()).isEqualTo("REJECTED");
        assertThat(post(dist, "/api/replenishments/" + id + "/approve", Map.of()).code())
                .isEqualTo("INVALID_TRANSITION");
    }

    @Test
    void onlyDraftsCanBeEditedAndOnlyByTheirCenter() {
        String mgr = login("mgr.a1");
        String id = post(mgr, "/api/replenishments", draft(centerA1, 10)).body().get("id").asString();
        var update = Map.of("note", "Modifié", "lines", List.of(
                Map.of("productId", productX.toString(), "quantity", 15),
                Map.of("productId", productY.toString(), "quantity", 5)));
        assertThat(put(login("mgr.a2"), "/api/replenishments/" + id, update).status()).isEqualTo(403);
        var updated = put(mgr, "/api/replenishments/" + id, update);
        assertThat(updated.body().get("lines").size()).isEqualTo(2);

        post(mgr, "/api/replenishments/" + id + "/submit", Map.of());
        assertThat(put(mgr, "/api/replenishments/" + id, update).code()).isEqualTo("INVALID_TRANSITION");
    }

    @Test
    void listIsFilteredByScopeAndStatus() {
        String a1 = login("mgr.a1");
        String b1 = login("mgr.b1");
        String idA = post(a1, "/api/replenishments", draft(centerA1, 10)).body().get("id").asString();
        post(a1, "/api/replenishments/" + idA + "/submit", Map.of());
        post(b1, "/api/replenishments", draft(centerB1, 10));

        assertThat(get(a1, "/api/replenishments").body().size()).isEqualTo(1);
        assertThat(get(login("dist.a"), "/api/replenishments?status=SUBMITTED").body().size()).isEqualTo(1);
        assertThat(get(login("dist.b"), "/api/replenishments").body().size()).isZero(); // brouillon masqué
        assertThat(get(login("admin"), "/api/replenishments?status=DRAFT").body().size()).isZero();
    }
}

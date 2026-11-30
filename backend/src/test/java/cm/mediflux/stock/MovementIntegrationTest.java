package cm.mediflux.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import cm.mediflux.support.IntegrationTestBase;
import tools.jackson.databind.JsonNode;

class MovementIntegrationTest extends IntegrationTestBase {

    private String manager;
    private UUID lot;

    @BeforeEach
    void receiveInitialStock() {
        manager = login("mgr.a1");
        lot = lot(productX, "LOT-X-1", LocalDate.now().plusYears(1));
        var r = post(manager, "/api/movements", movement(centerA1, productX, lot, "IN", 100));
        assertThat(r.status()).isEqualTo(201);
    }

    private long stockOf(UUID product) {
        JsonNode stock = get(manager, "/api/centers/" + centerA1 + "/stock").body();
        for (JsonNode p : stock) {
            if (p.get("productId").asString().equals(product.toString())) {
                return p.get("quantity").asLong();
            }
        }
        throw new AssertionError("product not found");
    }

    @Test
    void displayedBalanceEqualsSumOfMovements_RM11() {
        assertThat(post(manager, "/api/movements", movement(centerA1, productX, lot, "OUT", 30)).status())
                .isEqualTo(201);
        var adj = movement(centerA1, productX, lot, "ADJUSTMENT", -5);
        adj.put("reason", "Inventaire : 5 unités abîmées");
        assertThat(post(manager, "/api/movements", adj).status()).isEqualTo(201);

        assertThat(stockOf(productX)).isEqualTo(65);
        long sum = jdbc.sql("SELECT SUM(quantity_delta) FROM stock_movement WHERE center_id = :c AND product_id = :p")
                .param("c", centerA1).param("p", productX).query(Long.class).single();
        assertThat(sum).isEqualTo(65);

        JsonNode history = get(manager, "/api/movements?centerId=" + centerA1 + "&productId=" + productX).body();
        assertThat(history.get("total").asInt()).isEqualTo(3);
        JsonNode latest = history.get("items").get(0);
        assertThat(latest.get("recordedByName").asString()).isEqualTo("mgr.a1");
        assertThat(latest.get("occurredAt")).isNotNull();
    }

    @Test
    void outGreaterThanAvailableIsRefusedWithAvailableQuantity_RM12() {
        var r = post(manager, "/api/movements", movement(centerA1, productX, lot, "OUT", 101));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.code()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(r.body().get("available").asLong()).isEqualTo(100);
        assertThat(stockOf(productX)).isEqualTo(100);
    }

    @Test
    void negativeAdjustmentCannotMakeBalanceNegative() {
        var adj = movement(centerA1, productX, lot, "ADJUSTMENT", -150);
        adj.put("reason", "Correction d'inventaire");
        var r = post(manager, "/api/movements", adj);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.code()).isEqualTo("INSUFFICIENT_STOCK");
    }

    @Test
    void adjustmentRequiresReason_RM13() {
        var r = post(manager, "/api/movements", movement(centerA1, productX, lot, "ADJUSTMENT", -1));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.code()).isEqualTo("REASON_REQUIRED");
    }

    @Test
    void movementsAreImmutableInDatabase_RM14() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE stock_movement SET quantity_delta = 1").update())
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM stock_movement").update())
                .hasMessageContaining("append-only");
    }

    @Test
    void correctionCreatesATraceableAdjustment_RM14() {
        var out = post(manager, "/api/movements", movement(centerA1, productX, lot, "OUT", 20));
        String outId = out.body().get("id").asString();
        var fix = movement(centerA1, productX, lot, "ADJUSTMENT", 20);
        fix.put("reason", "Annulation d'une sortie saisie par erreur");
        fix.put("correctsMovementId", outId);
        var r = post(manager, "/api/movements", fix);
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("correctsMovementId").asString()).isEqualTo(outId);
        assertThat(stockOf(productX)).isEqualTo(100);
        long count = jdbc.sql("SELECT count(*) FROM stock_movement WHERE center_id = :c").param("c", centerA1)
                .query(Long.class).single();
        assertThat(count).isEqualTo(3); // rien n'a été supprimé
    }

    @Test
    void newLotIsCreatedOnEntryAndExpiryMustStayConsistent_RM15() {
        var in = movement(centerA1, productY, null, "IN", 40);
        in.put("lotNumber", "LOT-Y-NEW");
        in.put("expiryDate", LocalDate.now().plusMonths(8).toString());
        var r = post(manager, "/api/movements", in);
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("lotNumber").asString()).isEqualTo("LOT-Y-NEW");

        var mismatch = movement(centerA1, productY, null, "IN", 5);
        mismatch.put("lotNumber", "LOT-Y-NEW");
        mismatch.put("expiryDate", LocalDate.now().plusMonths(2).toString());
        var m = post(manager, "/api/movements", mismatch);
        assertThat(m.status()).isEqualTo(422);
        assertThat(m.code()).isEqualTo("LOT_MISMATCH");
    }

    @Test
    void outFromExpiredLotIsRefused_RM16() {
        UUID expired = lot(productX, "LOT-X-OLD", LocalDate.now().minusDays(3));
        jdbc.sql("""
                        INSERT INTO stock_movement (id, client_request_id, center_id, product_id, lot_id, movement_type,
                            quantity_delta, occurred_at, recorded_by)
                        VALUES (gen_random_uuid(), gen_random_uuid(), :c, :p, :l, 'IN', 10, now(),
                            (SELECT id FROM app_user WHERE username = 'mgr.a1'))""")
                .param("c", centerA1).param("p", productX).param("l", expired).update();
        var r = post(manager, "/api/movements", movement(centerA1, productX, expired, "OUT", 1));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.code()).isEqualTo("LOT_EXPIRED");
    }

    @Test
    void futureDateIsRefused_RM17() {
        var m = movement(centerA1, productX, lot, "OUT", 1);
        m.put("occurredAt", Instant.now().plus(1, ChronoUnit.DAYS).toString());
        var r = post(manager, "/api/movements", m);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.code()).isEqualTo("FUTURE_DATE");
    }

    @Test
    void resendingTheSameRequestIsIdempotent_RM20() {
        var m = movement(centerA1, productX, lot, "OUT", 10);
        var first = post(manager, "/api/movements", m);
        var second = post(manager, "/api/movements", m);
        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
        assertThat(stockOf(productX)).isEqualTo(90);

        m.put("quantity", 11);
        var conflict = post(manager, "/api/movements", m);
        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.code()).isEqualTo("IDEMPOTENCY_CONFLICT");
    }

    @Test
    void offlineDuplicateIsDetectedNotOverwritten_RM22() {
        Instant at = Instant.now().minus(1, ChronoUnit.HOURS);
        var online = movement(centerA1, productX, lot, "OUT", 7);
        online.put("occurredAt", at.toString());
        assertThat(post(manager, "/api/movements", online).status()).isEqualTo(201);

        var offline = movement(centerA1, productX, lot, "OUT", 7);
        offline.put("occurredAt", at.plus(3, ChronoUnit.MINUTES).toString());
        offline.put("recordedOffline", true);
        var dup = post(manager, "/api/movements", offline);
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.code()).isEqualTo("POSSIBLE_DUPLICATE");
        assertThat(dup.body().get("existingMovementId")).isNotNull();
        assertThat(stockOf(productX)).isEqualTo(93);

        offline.put("confirmDuplicate", true);
        var confirmed = post(manager, "/api/movements", offline);
        assertThat(confirmed.status()).isEqualTo(201);
        assertThat(confirmed.body().get("recordedOffline").asBoolean()).isTrue();
        assertThat(stockOf(productX)).isEqualTo(86);
    }

    @Test
    void concurrentOutsNeverOverdraw_RM12() throws Exception {
        String token = manager;
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> post(token, "/api/movements", movement(centerA1, productX, lot, "OUT", 15)).status());
        }
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (Future<Integer> f : pool.invokeAll(tasks)) {
                statuses.add(f.get());
            }
        }
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(6);
        assertThat(statuses.stream().filter(s -> s == 422).count()).isEqualTo(4);
        assertThat(stockOf(productX)).isEqualTo(10);
    }

    @Test
    void stockBelowThresholdRaisesAlert_RM31() {
        threshold(centerA1, productX, 50);
        assertThat(get(manager, "/api/alerts?centerId=" + centerA1).body().size()).isZero();

        post(manager, "/api/movements", movement(centerA1, productX, lot, "OUT", 60));
        JsonNode alerts = get(manager, "/api/alerts?centerId=" + centerA1).body();
        assertThat(alerts.size()).isEqualTo(1);
        assertThat(alerts.get(0).get("type").asString()).isEqualTo("LOW_STOCK");
        assertThat(alerts.get(0).get("quantity").asLong()).isEqualTo(40);

        JsonNode dashboard = get(manager, "/api/dashboard").body();
        assertThat(dashboard.get("kpis").get("lowStock").asInt()).isEqualTo(1);
    }

    @Test
    void expiringLotIsSignalled_RM32() {
        UUID soon = lot(productY, "LOT-Y-SOON", LocalDate.now().plusDays(20));
        post(manager, "/api/movements", movement(centerA1, productY, soon, "IN", 5));
        JsonNode alerts = get(manager, "/api/alerts?centerId=" + centerA1 + "&type=EXPIRING_SOON").body();
        assertThat(alerts.size()).isEqualTo(1);
        assertThat(alerts.get(0).get("lotNumber").asString()).isEqualTo("LOT-Y-SOON");
    }

    @Test
    void riskEstimateUsesRecentConsumption_RM33() {
        post(manager, "/api/movements", movement(centerA1, productX, lot, "OUT", 60));
        JsonNode detail = get(manager, "/api/centers/" + centerA1 + "/products/" + productX).body();
        JsonNode risk = detail.get("stock").get("risk");
        assertThat(risk.get("windowDays").asInt()).isEqualTo(30);
        assertThat(risk.get("consumedQuantity").asLong()).isEqualTo(60);
        assertThat(risk.get("outMovementCount").asInt()).isEqualTo(1);
        assertThat(risk.get("daysOfCover").asInt()).isEqualTo(20); // 40 / (60/30)
        assertThat(risk.get("clinical").asBoolean()).isFalse();
    }

    @Test
    void validationErrorsAreReadable() {
        var r = post(manager, "/api/movements", Map.of("centerId", centerA1.toString()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(r.body().get("errors").size()).isGreaterThan(0);
    }
}

package cm.mediflux.demo;

import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Données de démonstration <strong>fictives</strong> : districts, centres, produits, lots et mouvements
 * inventés, identifiés « DÉMO ». Exécuté une seule fois, sur une base sans utilisateur.
 */
@Component
@ConditionalOnProperty(name = "mediflux.demo.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final String PASSWORD_ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private record P(String code, String name, String category, String unit, int threshold) {
    }

    private static final List<P> PRODUCTS = List.of(
            new P("DEMO-P01", "Antalgique DÉMO-A 500 mg (fictif)", "Médicament", "comprimé", 300),
            new P("DEMO-P02", "Antipaludique DÉMO-B (fictif)", "Médicament", "plaquette", 60),
            new P("DEMO-P03", "Sels de réhydratation DÉMO-C (fictif)", "Médicament", "sachet", 120),
            new P("DEMO-P04", "Antibiotique DÉMO-D 250 mg (fictif)", "Médicament", "flacon", 40),
            new P("DEMO-P05", "Test de diagnostic rapide DÉMO (fictif)", "Diagnostic", "test", 80),
            new P("DEMO-P06", "Gants d'examen DÉMO (fictif)", "Consommable", "boîte", 20),
            new P("DEMO-P07", "Seringue 5 ml DÉMO (fictif)", "Consommable", "unité", 200),
            new P("DEMO-P08", "Compresse stérile DÉMO (fictif)", "Consommable", "paquet", 50));

    private enum Target { OK, LOW, OUT, EXPIRING, EXPIRED }

    /** Situation finale voulue par centre (ligne) et produit (colonne), pour une démonstration variée. */
    private static final Target[][] SCENARIO = {
            {Target.OK, Target.OUT, Target.LOW, Target.OK, Target.EXPIRING, Target.OK, Target.LOW, Target.EXPIRED},
            {Target.LOW, Target.OK, Target.OK, Target.EXPIRING, Target.OK, Target.OK, Target.OK, Target.OK},
            {Target.OK, Target.LOW, Target.OK, Target.OUT, Target.OK, Target.EXPIRED, Target.OK, Target.OK},
            {Target.OK, Target.OK, Target.EXPIRING, Target.OK, Target.LOW, Target.OK, Target.OK, Target.OK},
    };

    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ZoneId zone;
    private final String configuredPassword;

    public DemoDataSeeder(JdbcClient jdbc, PasswordEncoder passwordEncoder, TransactionTemplate tx, Clock clock,
                          @Value("${mediflux.zone:Africa/Douala}") String zone,
                          @Value("${mediflux.demo.password:}") String configuredPassword) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
        this.configuredPassword = configuredPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        long users = jdbc.sql("SELECT count(*) FROM app_user").query(Long.class).single();
        if (users > 0) {
            log.info("Demo data: database already initialised, nothing to do.");
            return;
        }
        String password = configuredPassword == null || configuredPassword.isBlank() ? randomPassword()
                : configuredPassword;
        tx.executeWithoutResult(status -> seed(password));
        if (configuredPassword == null || configuredPassword.isBlank()) {
            log.warn("Demo data created. MEDIFLUX_DEMO_PASSWORD was empty: generated demo password = {} "
                    + "(shown once; set MEDIFLUX_DEMO_PASSWORD to choose it).", password);
        } else {
            log.info("Demo data created with the password from MEDIFLUX_DEMO_PASSWORD.");
        }
    }

    private void seed(String password) {
        String hash = passwordEncoder.encode(password);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Random rnd = new Random(20261130L);

        UUID dA = district("DEMO-LTA", "District Démo Littoral-A (fictif)");
        UUID dB = district("DEMO-CTB", "District Démo Centre-B (fictif)");
        List<UUID> centers = List.of(
                center("CSD-ALPHA", "Centre de santé Démo Alpha", dA, "Localité fictive Alpha"),
                center("CSD-BETA", "Centre de santé Démo Bêta", dA, "Localité fictive Bêta"),
                center("CSD-GAMMA", "Centre de santé Démo Gamma", dB, "Localité fictive Gamma"),
                center("CSD-DELTA", "Centre de santé Démo Delta", dB, "Localité fictive Delta"));

        user("admin.demo", "Administrateur Démo", hash, "ADMIN", null, null);
        user("district.a", "Responsable Démo District A", hash, "DISTRICT_MANAGER", null, dA);
        user("district.b", "Responsable Démo District B", hash, "DISTRICT_MANAGER", null, dB);
        String[] names = {"alpha", "beta", "gamma", "delta"};
        String[] labels = {"Alpha", "Bêta", "Gamma", "Delta"};
        List<UUID> managers = new ArrayList<>();
        for (int i = 0; i < centers.size(); i++) {
            managers.add(user("stock." + names[i], "Gestionnaire Démo " + labels[i], hash, "CENTER_MANAGER",
                    centers.get(i), null));
        }

        List<UUID> productIds = new ArrayList<>();
        for (P p : PRODUCTS) {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO product (id, code, name, category, unit, is_demo) VALUES (:id, :c, :n, :cat, :u, TRUE)")
                    .param("id", id).param("c", p.code()).param("n", p.name()).param("cat", p.category())
                    .param("u", p.unit()).update();
            productIds.add(id);
        }

        int lotSeq = 1;
        for (int ci = 0; ci < centers.size(); ci++) {
            UUID center = centers.get(ci);
            UUID manager = managers.get(ci);
            for (int pi = 0; pi < PRODUCTS.size(); pi++) {
                P p = PRODUCTS.get(pi);
                UUID product = productIds.get(pi);
                jdbc.sql("INSERT INTO stock_threshold (center_id, product_id, min_quantity) VALUES (:c, :p, :q)")
                        .param("c", center).param("p", product).param("q", p.threshold()).update();

                Target target = SCENARIO[ci][pi];
                int initial = p.threshold() * 4;
                LocalDate mainExpiry = target == Target.EXPIRING ? today.plusDays(35 + rnd.nextInt(30))
                        : today.plusDays(240 + rnd.nextInt(300));
                UUID mainLot = lot(product, String.format("DEMO-LOT-%04d", lotSeq++), mainExpiry);
                movement(center, product, mainLot, "IN", initial, null, today.minusDays(58), manager);

                long remaining = switch (target) {
                    case OUT -> 0;
                    case LOW -> Math.max(1, Math.round(p.threshold() * 0.6));
                    default -> Math.round(p.threshold() * 2.2);
                };
                long toConsume = initial - remaining;
                int day = 55;
                while (toConsume > 0 && day > 0) {
                    long q = Math.min(toConsume, Math.max(1, p.threshold() / 6 + rnd.nextInt(Math.max(1, p.threshold() / 6))));
                    if (day <= 2) {
                        q = toConsume;
                    }
                    movement(center, product, mainLot, "OUT", -(int) q, null, today.minusDays(day), manager);
                    toConsume -= q;
                    day -= 2 + rnd.nextInt(2);
                }
                if (toConsume > 0) {
                    movement(center, product, mainLot, "OUT", -(int) toConsume, null, today.minusDays(1), manager);
                }
                if (target == Target.EXPIRED) {
                    UUID oldLot = lot(product, String.format("DEMO-LOT-%04d", lotSeq++), today.minusDays(12));
                    movement(center, product, oldLot, "IN", Math.max(5, p.threshold() / 10), null,
                            today.minusDays(200), manager);
                }
            }
            // Un ajustement motivé, pour montrer la traçabilité des corrections.
            movement(center, productIds.get(5), lotOf(center, productIds.get(5)), "ADJUSTMENT", -2,
                    "Inventaire de démonstration : 2 boîtes endommagées (fictif)", today.minusDays(4), manager);
        }

        // Demandes de réapprovisionnement à différents stades.
        UUID r1 = request(centers.get(0), managers.get(0), "SUBMITTED", "Réapprovisionnement mensuel (démo)",
                List.of(new UUID[] {productIds.get(1)}, new UUID[] {productIds.get(2)}), List.of(240, 150));
        history(r1, null, "DRAFT", managers.get(0), null, 3);
        history(r1, "DRAFT", "SUBMITTED", managers.get(0), "Stock faible sur deux produits (démo)", 2);

        UUID r2 = request(centers.get(0), managers.get(0), "DRAFT", "Brouillon de démonstration",
                List.<UUID[]>of(new UUID[] {productIds.get(6)}), List.of(400));
        history(r2, null, "DRAFT", managers.get(0), null, 1);

        UUID r3 = request(centers.get(2), managers.get(2), "APPROVED", "Commande trimestrielle (démo)",
                List.<UUID[]>of(new UUID[] {productIds.get(3)}), List.of(120));
        history(r3, null, "DRAFT", managers.get(2), null, 6);
        history(r3, "DRAFT", "SUBMITTED", managers.get(2), null, 5);
        UUID districtB = jdbc.sql("SELECT id FROM app_user WHERE username = 'district.b'").query(UUID.class).single();
        history(r3, "SUBMITTED", "APPROVED", districtB, "Approuvé (démo)", 4);
        jdbc.sql("UPDATE replenishment_line SET approved_quantity = requested_quantity WHERE request_id = :r")
                .param("r", r3).update();

        UUID r4 = request(centers.get(1), managers.get(1), "REJECTED", "Demande exploratoire (démo)",
                List.<UUID[]>of(new UUID[] {productIds.get(4)}), List.of(500));
        UUID districtA = jdbc.sql("SELECT id FROM app_user WHERE username = 'district.a'").query(UUID.class).single();
        history(r4, null, "DRAFT", managers.get(1), null, 9);
        history(r4, "DRAFT", "SUBMITTED", managers.get(1), null, 8);
        history(r4, "SUBMITTED", "REJECTED", districtA, "Quantité disproportionnée au regard du stock (démo)", 7);

        jdbc.sql("""
                        INSERT INTO anomaly_report (id, center_id, product_id, category, description, reported_by, reported_at)
                        VALUES (:id, :c, :p, 'DAMAGED', :d, :by, :at)""")
                .param("id", UUID.randomUUID()).param("c", centers.get(1)).param("p", productIds.get(5))
                .param("d", "Carton abîmé à la réception (exemple fictif)").param("by", managers.get(1))
                .param("at", Timestamp.from(clock.instant().minus(2, ChronoUnit.DAYS))).update();

        jdbc.sql("INSERT INTO audit_log (action, details) VALUES ('DEMO_DATA_SEEDED', 'Fictitious demo dataset created')")
                .update();
    }

    private UUID district(String code, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO district (id, code, name) VALUES (:id, :c, :n)")
                .param("id", id).param("c", code).param("n", name).update();
        return id;
    }

    private UUID center(String code, String name, UUID district, String locality) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO health_center (id, code, name, district_id, locality) VALUES (:id, :c, :n, :d, :l)")
                .param("id", id).param("c", code).param("n", name).param("d", district).param("l", locality)
                .update();
        return id;
    }

    private UUID user(String username, String display, String hash, String role, UUID center, UUID district) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO app_user (id, username, display_name, password_hash, role, center_id, district_id)
                        VALUES (:id, :u, :d, :h, :r, :c, :dist)""")
                .param("id", id).param("u", username).param("d", display).param("h", hash).param("r", role)
                .param("c", center).param("dist", district).update();
        return id;
    }

    private UUID lot(UUID product, String number, LocalDate expiry) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO lot (id, product_id, lot_number, expiry_date) VALUES (:id, :p, :n, :e)")
                .param("id", id).param("p", product).param("n", number).param("e", Date.valueOf(expiry)).update();
        return id;
    }

    private UUID lotOf(UUID center, UUID product) {
        return jdbc.sql("""
                        SELECT lot_id FROM stock_movement WHERE center_id = :c AND product_id = :p
                        GROUP BY lot_id HAVING SUM(quantity_delta) > 2 ORDER BY lot_id LIMIT 1""")
                .param("c", center).param("p", product).query(UUID.class).single();
    }

    private void movement(UUID center, UUID product, UUID lot, String type, int delta, String reason, LocalDate day,
                          UUID by) {
        Instant at = day.atTime(8 + Math.floorMod(delta, 9), 15).atZone(zone).toInstant();
        jdbc.sql("""
                        INSERT INTO stock_movement (id, client_request_id, center_id, product_id, lot_id, movement_type,
                            quantity_delta, reason, occurred_at, recorded_at, recorded_by)
                        VALUES (:id, :crid, :c, :p, :l, :t, :d, :r, :at, :at, :by)""")
                .param("id", UUID.randomUUID()).param("crid", UUID.randomUUID()).param("c", center)
                .param("p", product).param("l", lot).param("t", type).param("d", delta).param("r", reason)
                .param("at", Timestamp.from(at)).param("by", by).update();
    }

    private UUID request(UUID center, UUID by, String status, String note, List<UUID[]> products,
                         List<Integer> quantities) {
        UUID id = UUID.randomUUID();
        long seq = jdbc.sql("SELECT nextval('replenishment_reference_seq')").query(Long.class).single();
        String ref = "RQ-" + LocalDate.now(clock.withZone(zone)).getYear() + "-" + String.format("%04d", seq);
        jdbc.sql("""
                        INSERT INTO replenishment_request (id, client_request_id, reference, center_id, status, note, created_by)
                        VALUES (:id, :crid, :ref, :c, :s, :n, :by)""")
                .param("id", id).param("crid", UUID.randomUUID()).param("ref", ref).param("c", center)
                .param("s", status).param("n", note).param("by", by).update();
        for (int i = 0; i < products.size(); i++) {
            jdbc.sql("INSERT INTO replenishment_line (id, request_id, product_id, requested_quantity) VALUES (:id, :r, :p, :q)")
                    .param("id", UUID.randomUUID()).param("r", id).param("p", products.get(i)[0])
                    .param("q", quantities.get(i)).update();
        }
        return id;
    }

    private void history(UUID request, String from, String to, UUID actor, String comment, int daysAgo) {
        Instant at = clock.instant().minus(daysAgo, ChronoUnit.DAYS);
        jdbc.sql("""
                        INSERT INTO replenishment_status_history (id, request_id, from_status, to_status, actor_id, comment, changed_at)
                        VALUES (:id, :r, :f, :t, :a, :c, :at)""")
                .param("id", UUID.randomUUID()).param("r", request).param("f", from).param("t", to)
                .param("a", actor).param("c", comment).param("at", Timestamp.from(at)).update();
        // Les historiques sont insérés dans l'ordre chronologique : le dernier fixe la date de mise à jour.
        jdbc.sql("UPDATE replenishment_request SET updated_at = :at" + (from == null ? ", created_at = :at" : "")
                        + " WHERE id = :r")
                .param("at", Timestamp.from(at)).param("r", request).update();
    }

    private static String randomPassword() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            sb.append(PASSWORD_ALPHABET.charAt(r.nextInt(PASSWORD_ALPHABET.length())));
        }
        return sb.toString();
    }
}

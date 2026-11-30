package cm.mediflux.stock;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cm.mediflux.admin.SettingsService;
import cm.mediflux.common.ApiException;
import cm.mediflux.common.TimeConfig.BusinessCalendar;
import cm.mediflux.organization.OrganizationRepository;
import cm.mediflux.organization.OrganizationRepository.Center;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.stock.StockModels.Alert;
import cm.mediflux.stock.StockModels.AlertType;
import cm.mediflux.stock.StockModels.CenterSummary;
import cm.mediflux.stock.StockModels.Dashboard;
import cm.mediflux.stock.StockModels.ExpiryStatus;
import cm.mediflux.stock.StockModels.Kpis;
import cm.mediflux.stock.StockModels.LotBalance;
import cm.mediflux.stock.StockModels.ProductDetail;
import cm.mediflux.stock.StockModels.ProductStock;
import cm.mediflux.stock.StockModels.RiskItem;
import cm.mediflux.stock.StockModels.RiskLevel;
import cm.mediflux.stock.StockModels.StockStatus;

/** Lectures du stock : tout solde est recalculé à partir des mouvements (RM-11). */
@Service
@Transactional(readOnly = true)
public class StockQueryService {

    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final OrganizationRepository organization;
    private final SettingsService settings;
    private final BusinessCalendar calendar;

    public StockQueryService(JdbcClient jdbc, AccessPolicy access, OrganizationRepository organization,
                             SettingsService settings, BusinessCalendar calendar) {
        this.jdbc = jdbc;
        this.access = access;
        this.organization = organization;
        this.settings = settings;
        this.calendar = calendar;
    }

    public List<ProductStock> centerStock(CurrentUser user, UUID centerId) {
        access.requireRead(user, centerId);
        requireCenter(centerId);
        return stockOf(centerId, null);
    }

    public ProductDetail productDetail(CurrentUser user, UUID centerId, UUID productId) {
        access.requireRead(user, centerId);
        Center center = requireCenter(centerId);
        ProductStock stock = stockOf(centerId, productId).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Product"));
        return new ProductDetail(centerId, center.name(), stock, lots(centerId, productId));
    }

    /** Lots d'un produit présents dans le centre (y compris épuisés), expiration la plus proche d'abord. */
    public List<LotBalance> lots(UUID centerId, UUID productId) {
        LocalDate today = calendar.today();
        int warn = settings.get().expiryWarningDays();
        return jdbc.sql("""
                        SELECT l.id, l.lot_number, l.expiry_date, COALESCE(SUM(m.quantity_delta), 0) AS qty
                        FROM lot l JOIN stock_movement m ON m.lot_id = l.id AND m.center_id = :c
                        WHERE l.product_id = :p
                        GROUP BY l.id, l.lot_number, l.expiry_date
                        ORDER BY (COALESCE(SUM(m.quantity_delta), 0) > 0) DESC, l.expiry_date, l.lot_number""")
                .param("c", centerId).param("p", productId)
                .query((rs, i) -> {
                    LocalDate exp = rs.getDate("expiry_date").toLocalDate();
                    return new LotBalance(rs.getObject("id", UUID.class), rs.getString("lot_number"), exp,
                            rs.getLong("qty"), StockRules.expiry(exp, today, warn), StockRules.daysBetween(today, exp));
                })
                .list();
    }

    public List<Alert> alerts(CurrentUser user, UUID centerId, AlertType type) {
        List<Center> centers = scopedCenters(user, centerId);
        List<Alert> all = new ArrayList<>();
        for (Center c : centers) {
            all.addAll(alertsOf(c));
        }
        return all.stream().filter(a -> type == null || a.type() == type).sorted(ALERT_ORDER).toList();
    }

    public Dashboard dashboard(CurrentUser user, UUID centerId) {
        List<Center> centers = scopedCenters(user, centerId);
        var s = settings.get();
        List<Alert> alerts = new ArrayList<>();
        List<RiskItem> risks = new ArrayList<>();
        List<CenterSummary> summaries = new ArrayList<>();
        Map<UUID, Integer> submitted = countBy("""
                SELECT center_id, count(*) AS n FROM replenishment_request WHERE status = 'SUBMITTED' GROUP BY center_id""");
        Map<UUID, Integer> anomalies = countBy("""
                SELECT center_id, count(*) AS n FROM anomaly_report WHERE status = 'OPEN' GROUP BY center_id""");
        for (Center c : centers) {
            List<ProductStock> stock = stockOf(c.id(), null);
            List<Alert> centerAlerts = alertsFrom(c, stock);
            alerts.addAll(centerAlerts);
            stock.stream().filter(p -> p.risk() != null && p.risk().level() == RiskLevel.HIGH && p.quantity() > 0)
                    .forEach(p -> risks.add(new RiskItem(c.id(), c.name(), p.productId(), p.productName(), p.unit(),
                            p.quantity(), p.risk())));
            summaries.add(new CenterSummary(c.id(), c.code(), c.name(), c.districtId(), c.districtName(),
                    c.locality(),
                    count(centerAlerts, AlertType.OUT_OF_STOCK), count(centerAlerts, AlertType.LOW_STOCK),
                    count(centerAlerts, AlertType.EXPIRING_SOON), count(centerAlerts, AlertType.EXPIRED),
                    submitted.getOrDefault(c.id(), 0), anomalies.getOrDefault(c.id(), 0)));
        }
        alerts.sort(ALERT_ORDER);
        risks.sort(Comparator.comparing(r -> r.risk().daysOfCover()));
        Kpis kpis = new Kpis(centers.size(),
                summaries.stream().mapToInt(CenterSummary::outOfStock).sum(),
                summaries.stream().mapToInt(CenterSummary::lowStock).sum(),
                summaries.stream().mapToInt(CenterSummary::expiringLots).sum(),
                summaries.stream().mapToInt(CenterSummary::expiredLots).sum(),
                summaries.stream().mapToInt(CenterSummary::submittedRequests).sum(),
                summaries.stream().mapToInt(CenterSummary::openAnomalies).sum());
        return new Dashboard(kpis, alerts, risks, summaries, s.expiryWarningDays(), s.riskWindowDays());
    }

    /** Solde courant d'un lot dans un centre. */
    public long lotBalance(UUID centerId, UUID lotId) {
        return jdbc.sql("SELECT COALESCE(SUM(quantity_delta), 0) FROM stock_movement WHERE center_id = :c AND lot_id = :l")
                .param("c", centerId).param("l", lotId).query(Long.class).single();
    }

    public long productBalance(UUID centerId, UUID productId) {
        return jdbc.sql("SELECT COALESCE(SUM(quantity_delta), 0) FROM stock_movement WHERE center_id = :c AND product_id = :p")
                .param("c", centerId).param("p", productId).query(Long.class).single();
    }

    // ---------------------------------------------------------------------------------------------

    private static final Comparator<Alert> ALERT_ORDER = Comparator
            .comparing((Alert a) -> a.type().ordinal())
            .thenComparing(Alert::centerName)
            .thenComparing(Alert::productName);

    private List<Center> scopedCenters(CurrentUser user, UUID centerId) {
        if (centerId != null) {
            access.requireRead(user, centerId);
            return List.of(requireCenter(centerId));
        }
        return organization.centers(access.readableCenterIds(user)).stream().filter(Center::active).toList();
    }

    private Center requireCenter(UUID centerId) {
        return organization.center(centerId).orElseThrow(() -> ApiException.notFound("Center"));
    }

    private List<Alert> alertsOf(Center c) {
        return alertsFrom(c, stockOf(c.id(), null));
    }

    private List<Alert> alertsFrom(Center c, List<ProductStock> stock) {
        List<Alert> out = new ArrayList<>();
        for (ProductStock p : stock) {
            if (p.status() == StockStatus.OUT_OF_STOCK && (p.threshold() != null || hasHistory(c.id(), p.productId()))) {
                out.add(new Alert(AlertType.OUT_OF_STOCK, c.id(), c.name(), p.productId(), p.productCode(),
                        p.productName(), p.unit(), p.quantity(), p.threshold(), null, null, null, null));
            } else if (p.status() == StockStatus.LOW) {
                out.add(new Alert(AlertType.LOW_STOCK, c.id(), c.name(), p.productId(), p.productCode(),
                        p.productName(), p.unit(), p.quantity(), p.threshold(), null, null, null, null));
            }
        }
        LocalDate today = calendar.today();
        int warn = settings.get().expiryWarningDays();
        jdbc.sql("""
                        SELECT p.id AS product_id, p.code, p.name, p.unit, l.id AS lot_id, l.lot_number, l.expiry_date,
                               SUM(m.quantity_delta) AS qty
                        FROM stock_movement m JOIN lot l ON l.id = m.lot_id JOIN product p ON p.id = m.product_id
                        WHERE m.center_id = :c AND l.expiry_date <= :limit
                        GROUP BY p.id, p.code, p.name, p.unit, l.id, l.lot_number, l.expiry_date
                        HAVING SUM(m.quantity_delta) > 0""")
                .param("c", c.id()).param("limit", Date.valueOf(today.plusDays(warn)))
                .query((rs, i) -> {
                    LocalDate exp = rs.getDate("expiry_date").toLocalDate();
                    ExpiryStatus es = StockRules.expiry(exp, today, warn);
                    return new Alert(es == ExpiryStatus.EXPIRED ? AlertType.EXPIRED : AlertType.EXPIRING_SOON,
                            c.id(), c.name(), rs.getObject("product_id", UUID.class), rs.getString("code"),
                            rs.getString("name"), rs.getString("unit"), rs.getLong("qty"), null,
                            rs.getObject("lot_id", UUID.class), rs.getString("lot_number"), exp,
                            StockRules.daysBetween(today, exp));
                })
                .list().forEach(out::add);
        return out;
    }

    private boolean hasHistory(UUID centerId, UUID productId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM stock_movement WHERE center_id = :c AND product_id = :p)")
                .param("c", centerId).param("p", productId).query(Boolean.class).single();
    }

    private List<ProductStock> stockOf(UUID centerId, UUID productId) {
        LocalDate today = calendar.today();
        var s = settings.get();
        Instant since = today.minusDays(s.riskWindowDays()).atStartOfDay(calendar.zone()).toInstant();
        String productFilter = productId == null ? "p.active" : "p.id = :p";
        var spec = jdbc.sql("""
                WITH bal AS (
                    SELECT m.product_id, m.lot_id, SUM(m.quantity_delta) AS q
                    FROM stock_movement m WHERE m.center_id = :c GROUP BY m.product_id, m.lot_id),
                cons AS (
                    SELECT product_id, -SUM(quantity_delta) AS out_qty, count(*) AS out_count
                    FROM stock_movement
                    WHERE center_id = :c AND movement_type = 'OUT' AND occurred_at >= :since
                    GROUP BY product_id)
                SELECT p.id, p.code, p.name, p.category, p.unit, t.min_quantity,
                       COALESCE((SELECT SUM(q) FROM bal WHERE bal.product_id = p.id), 0) AS qty,
                       (SELECT count(*) FROM bal JOIN lot l ON l.id = bal.lot_id
                         WHERE bal.product_id = p.id AND bal.q > 0 AND l.expiry_date >= :today
                           AND l.expiry_date <= :warn) AS expiring,
                       (SELECT count(*) FROM bal JOIN lot l ON l.id = bal.lot_id
                         WHERE bal.product_id = p.id AND bal.q > 0 AND l.expiry_date < :today) AS expired,
                       (SELECT min(l.expiry_date) FROM bal JOIN lot l ON l.id = bal.lot_id
                         WHERE bal.product_id = p.id AND bal.q > 0) AS next_expiry,
                       COALESCE(cons.out_qty, 0) AS out_qty, COALESCE(cons.out_count, 0) AS out_count
                FROM product p
                LEFT JOIN stock_threshold t ON t.product_id = p.id AND t.center_id = :c
                LEFT JOIN cons ON cons.product_id = p.id
                WHERE\s""" + productFilter + " ORDER BY p.name")
                .param("c", centerId)
                .param("since", Timestamp.from(since))
                .param("today", Date.valueOf(today))
                .param("warn", Date.valueOf(today.plusDays(s.expiryWarningDays())));
        if (productId != null) {
            spec = spec.param("p", productId);
        }
        return spec.query((rs, i) -> {
            long qty = rs.getLong("qty");
            Integer threshold = (Integer) rs.getObject("min_quantity");
            Date next = rs.getDate("next_expiry");
            return new ProductStock(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                    rs.getString("category"), rs.getString("unit"), qty, threshold,
                    StockRules.status(qty, threshold), rs.getInt("expiring"), rs.getInt("expired"),
                    next == null ? null : next.toLocalDate(),
                    StockRules.estimate(qty, rs.getLong("out_qty"), rs.getInt("out_count"), s.riskWindowDays()));
        }).list();
    }

    private Map<UUID, Integer> countBy(String sql) {
        Map<UUID, Integer> m = new HashMap<>();
        jdbc.sql(sql).query(rs -> {
            m.put(rs.getObject("center_id", UUID.class), rs.getInt("n"));
        });
        return m;
    }

    private static int count(List<Alert> alerts, AlertType t) {
        return (int) alerts.stream().filter(a -> a.type() == t).count();
    }
}

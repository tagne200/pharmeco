package cm.mediflux.stock;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.audit.AuditService;
import cm.mediflux.catalog.ProductRepository;
import cm.mediflux.common.ApiException;
import cm.mediflux.organization.OrganizationRepository;
import cm.mediflux.organization.OrganizationRepository.Center;
import cm.mediflux.organization.OrganizationRepository.District;
import cm.mediflux.security.AccessPolicy;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.security.Role;
import cm.mediflux.stock.StockModels.Alert;
import cm.mediflux.stock.StockModels.AlertType;
import cm.mediflux.stock.StockModels.CenterSummary;
import cm.mediflux.stock.StockModels.Dashboard;
import cm.mediflux.stock.StockModels.ProductDetail;
import cm.mediflux.stock.StockModels.ProductStock;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api")
@Tag(name = "Centres, stock et alertes")
public class StockController {

    public record ThresholdRequest(@NotNull @Min(0) @Max(1_000_000) Integer minQuantity) {
    }

    private final StockQueryService stock;
    private final OrganizationRepository organization;
    private final ProductRepository products;
    private final AccessPolicy access;
    private final AuditService audit;
    private final JdbcClient jdbc;

    public StockController(StockQueryService stock, OrganizationRepository organization, ProductRepository products,
                           AccessPolicy access, AuditService audit, JdbcClient jdbc) {
        this.stock = stock;
        this.organization = organization;
        this.products = products;
        this.access = access;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @GetMapping("/districts")
    @Operation(summary = "Districts visibles")
    public List<District> districts(@AuthenticationPrincipal CurrentUser user) {
        var all = organization.districts();
        return switch (user.role()) {
            case ADMIN -> all;
            case DISTRICT_MANAGER -> all.stream().filter(d -> d.id().equals(user.districtId())).toList();
            case CENTER_MANAGER -> {
                UUID d = access.districtOf(user.centerId());
                yield all.stream().filter(x -> x.id().equals(d)).toList();
            }
        };
    }

    @GetMapping("/centers")
    @Operation(summary = "Centres accessibles, avec compteurs d'alertes")
    public List<CenterSummary> centers(@AuthenticationPrincipal CurrentUser user) {
        return stock.dashboard(user, null).centers();
    }

    @GetMapping("/centers/{id}")
    @Operation(summary = "Détail d'un centre")
    public Center center(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        access.requireRead(user, id);
        return organization.center(id).orElseThrow(() -> ApiException.notFound("Center"));
    }

    @GetMapping("/centers/{id}/stock")
    @Operation(summary = "Stock calculé par produit (quantité, seuil, statut, expiration, estimation)")
    public List<ProductStock> centerStock(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return stock.centerStock(user, id);
    }

    @GetMapping("/centers/{id}/products/{productId}")
    @Operation(summary = "Fiche produit dans un centre : lots et soldes")
    public ProductDetail product(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                                 @PathVariable UUID productId) {
        return stock.productDetail(user, id, productId);
    }

    @PutMapping("/centers/{id}/thresholds/{productId}")
    @Transactional
    @Operation(summary = "Définit le seuil d'alerte d'un produit dans un centre (district ou admin)")
    public ProductStock setThreshold(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                                     @PathVariable UUID productId, @Valid @RequestBody ThresholdRequest req) {
        access.requireThresholdEditor(user, id);
        products.find(productId).orElseThrow(() -> ApiException.notFound("Product"));
        jdbc.sql("""
                        INSERT INTO stock_threshold (center_id, product_id, min_quantity, updated_at, updated_by)
                        VALUES (:c, :p, :q, now(), :by)
                        ON CONFLICT (center_id, product_id)
                        DO UPDATE SET min_quantity = EXCLUDED.min_quantity, updated_at = now(), updated_by = EXCLUDED.updated_by""")
                .param("c", id).param("p", productId).param("q", req.minQuantity()).param("by", user.id()).update();
        audit.record(user, "THRESHOLD_UPDATED", "PRODUCT", productId, id, "minQuantity=" + req.minQuantity());
        return stock.productDetail(user, id, productId).stock();
    }

    @GetMapping("/products")
    @Operation(summary = "Produits de démonstration actifs")
    public List<ProductRepository.Product> products(@AuthenticationPrincipal CurrentUser user) {
        return products.all(!user.is(Role.ADMIN));
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Indicateurs, alertes et estimations du périmètre")
    public Dashboard dashboard(@AuthenticationPrincipal CurrentUser user,
                               @RequestParam(required = false) UUID centerId) {
        return stock.dashboard(user, centerId);
    }

    @GetMapping("/alerts")
    @Operation(summary = "Alertes du périmètre, filtrables par centre et type")
    public List<Alert> alerts(@AuthenticationPrincipal CurrentUser user,
                              @RequestParam(required = false) UUID centerId,
                              @RequestParam(required = false) AlertType type) {
        return stock.alerts(user, centerId, type);
    }
}

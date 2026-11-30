package cm.mediflux.admin;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.audit.AuditService;
import cm.mediflux.audit.AuditService.AuditEntry;
import cm.mediflux.catalog.ProductRepository;
import cm.mediflux.catalog.ProductRepository.Product;
import cm.mediflux.common.ApiException;
import cm.mediflux.common.PageResult;
import cm.mediflux.organization.OrganizationRepository;
import cm.mediflux.organization.OrganizationRepository.Center;
import cm.mediflux.organization.OrganizationRepository.District;
import cm.mediflux.security.CurrentUser;
import cm.mediflux.security.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Administration : comptes, référentiels, paramètres, audit.
 * L'accès est limité au rôle ADMIN par la configuration de sécurité (/api/admin/**).
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Administration")
public class AdminController {

    public record UserView(UUID id, String username, String displayName, Role role, UUID centerId,
                           String centerName, UUID districtId, String districtName, String preferredLocale,
                           boolean active, Instant createdAt) {
    }

    public record CreateUser(@NotBlank @Size(min = 3, max = 64) @Pattern(regexp = "[A-Za-z0-9._-]+") String username,
                             @NotBlank @Size(max = 120) String displayName, @NotNull Role role, UUID centerId,
                             UUID districtId, @Pattern(regexp = "fr|en") String preferredLocale,
                             @NotBlank @Size(min = 10, max = 128) String password) {
    }

    public record UpdateUser(@NotBlank @Size(max = 120) String displayName, @NotNull Role role, UUID centerId,
                             UUID districtId, @Pattern(regexp = "fr|en") String preferredLocale, @NotNull Boolean active) {
    }

    public record PasswordReset(@NotBlank @Size(min = 10, max = 128) String password) {
    }

    public record DistrictInput(@NotBlank @Size(max = 32) String code, @NotBlank @Size(max = 120) String name) {
    }

    public record CenterInput(@Size(max = 32) String code, @NotBlank @Size(max = 160) String name,
                              @NotNull UUID districtId, @Size(max = 120) String locality, Boolean active) {
    }

    public record ProductInput(@Size(max = 32) String code, @NotBlank @Size(max = 160) String name,
                               @NotBlank @Size(max = 64) String category, @NotBlank @Size(max = 32) String unit,
                               Boolean active) {
    }

    public record SettingsInput(@NotNull @Min(1) @Max(730) Integer expiryWarningDays,
                                @NotNull @Min(7) @Max(365) Integer riskWindowDays) {
    }

    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final OrganizationRepository organization;
    private final ProductRepository products;
    private final SettingsService settings;

    public AdminController(JdbcClient jdbc, PasswordEncoder passwordEncoder, AuditService audit,
                           OrganizationRepository organization, ProductRepository products, SettingsService settings) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.organization = organization;
        this.products = products;
        this.settings = settings;
    }

    // ---- Paramètres (lecture pour tous, écriture admin) ------------------------------------------

    @GetMapping("/settings")
    @Operation(summary = "Paramètres généraux (lecture)")
    public SettingsService.Settings getSettings() {
        return settings.get();
    }

    @PutMapping("/admin/settings")
    @Operation(summary = "Modifie les paramètres généraux")
    public SettingsService.Settings updateSettings(@AuthenticationPrincipal CurrentUser user,
                                                   @Valid @RequestBody SettingsInput in) {
        return settings.update(user, new SettingsService.Settings(in.expiryWarningDays(), in.riskWindowDays()));
    }

    // ---- Utilisateurs ----------------------------------------------------------------------------

    @GetMapping("/admin/users")
    @Transactional(readOnly = true)
    @Operation(summary = "Liste des comptes")
    public List<UserView> users() {
        return jdbc.sql(USER_SELECT + " ORDER BY u.role, u.username").query(this::mapUser).list();
    }

    @PostMapping("/admin/users")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Crée un compte")
    public UserView createUser(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody CreateUser in) {
        validateScope(in.role(), in.centerId(), in.districtId());
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO app_user (id, username, display_name, password_hash, role, center_id, district_id,
                            preferred_locale)
                        VALUES (:id, :u, :d, :h, :r, :c, :dist, :l)""")
                .param("id", id).param("u", in.username().trim().toLowerCase()).param("d", in.displayName().trim())
                .param("h", passwordEncoder.encode(in.password())).param("r", in.role().name())
                .param("c", scopedCenter(in.role(), in.centerId()))
                .param("dist", scopedDistrict(in.role(), in.districtId()))
                .param("l", in.preferredLocale() == null ? "fr" : in.preferredLocale()).update();
        audit.record(actor, "USER_CREATED", "USER", id, null, in.username() + " " + in.role());
        return user(id);
    }

    @PutMapping("/admin/users/{id}")
    @Transactional
    @Operation(summary = "Modifie un compte (rôle, rattachement, activation)")
    public UserView updateUser(@AuthenticationPrincipal CurrentUser actor, @PathVariable UUID id,
                               @Valid @RequestBody UpdateUser in) {
        user(id);
        validateScope(in.role(), in.centerId(), in.districtId());
        if (id.equals(actor.id()) && (!in.active() || in.role() != Role.ADMIN)) {
            throw ApiException.unprocessable("BUSINESS_RULE", "You cannot deactivate or demote your own account");
        }
        jdbc.sql("""
                        UPDATE app_user SET display_name = :d, role = :r, center_id = :c, district_id = :dist,
                            preferred_locale = :l, active = :a
                        WHERE id = :id""")
                .param("d", in.displayName().trim()).param("r", in.role().name())
                .param("c", scopedCenter(in.role(), in.centerId()))
                .param("dist", scopedDistrict(in.role(), in.districtId()))
                .param("l", in.preferredLocale() == null ? "fr" : in.preferredLocale())
                .param("a", in.active()).param("id", id).update();
        audit.record(actor, "USER_UPDATED", "USER", id, null, in.role() + " active=" + in.active());
        return user(id);
    }

    @PostMapping("/admin/users/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    @Operation(summary = "Réinitialise le mot de passe d'un compte")
    public void resetPassword(@AuthenticationPrincipal CurrentUser actor, @PathVariable UUID id,
                              @Valid @RequestBody PasswordReset in) {
        user(id);
        jdbc.sql("UPDATE app_user SET password_hash = :h WHERE id = :id")
                .param("h", passwordEncoder.encode(in.password())).param("id", id).update();
        audit.record(actor, "PASSWORD_RESET", "USER", id, null, null);
    }

    // ---- Référentiels ----------------------------------------------------------------------------

    @GetMapping("/admin/districts")
    @Operation(summary = "Tous les districts")
    public List<District> districts() {
        return organization.districts();
    }

    @PostMapping("/admin/districts")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Crée un district")
    public District createDistrict(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody DistrictInput in) {
        UUID id = UUID.randomUUID();
        organization.insertDistrict(id, in.code().trim().toUpperCase(), in.name().trim());
        audit.record(actor, "DISTRICT_CREATED", "DISTRICT", id, null, in.code());
        return new District(id, in.code().trim().toUpperCase(), in.name().trim());
    }

    @GetMapping("/admin/centers")
    @Operation(summary = "Tous les centres, actifs ou non")
    public List<Center> centers() {
        return organization.allCenters();
    }

    @PostMapping("/admin/centers")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Crée un centre")
    public Center createCenter(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody CenterInput in) {
        if (in.code() == null || in.code().isBlank()) {
            throw ApiException.badRequest("code is required");
        }
        UUID id = UUID.randomUUID();
        organization.insertCenter(id, in.code().trim().toUpperCase(), in.name().trim(), in.districtId(),
                in.locality());
        audit.record(actor, "CENTER_CREATED", "CENTER", id, id, in.code());
        return organization.center(id).orElseThrow();
    }

    @PutMapping("/admin/centers/{id}")
    @Transactional
    @Operation(summary = "Modifie un centre")
    public Center updateCenter(@AuthenticationPrincipal CurrentUser actor, @PathVariable UUID id,
                               @Valid @RequestBody CenterInput in) {
        if (organization.updateCenter(id, in.name().trim(), in.districtId(), in.locality(),
                in.active() == null || in.active()) == 0) {
            throw ApiException.notFound("Center");
        }
        audit.record(actor, "CENTER_UPDATED", "CENTER", id, id, null);
        return organization.center(id).orElseThrow();
    }

    @PostMapping("/admin/products")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "Crée un produit de démonstration")
    public Product createProduct(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody ProductInput in) {
        if (in.code() == null || in.code().isBlank()) {
            throw ApiException.badRequest("code is required");
        }
        UUID id = UUID.randomUUID();
        products.insert(id, in.code().trim().toUpperCase(), in.name().trim(), in.category().trim(), in.unit().trim());
        audit.record(actor, "PRODUCT_CREATED", "PRODUCT", id, null, in.code());
        return products.find(id).orElseThrow();
    }

    @PutMapping("/admin/products/{id}")
    @Transactional
    @Operation(summary = "Modifie un produit de démonstration")
    public Product updateProduct(@AuthenticationPrincipal CurrentUser actor, @PathVariable UUID id,
                                 @Valid @RequestBody ProductInput in) {
        if (products.update(id, in.name().trim(), in.category().trim(), in.unit().trim(),
                in.active() == null || in.active()) == 0) {
            throw ApiException.notFound("Product");
        }
        audit.record(actor, "PRODUCT_UPDATED", "PRODUCT", id, null, null);
        return products.find(id).orElseThrow();
    }

    // ---- Audit -----------------------------------------------------------------------------------

    @GetMapping("/admin/audit")
    @Operation(summary = "Journal d'audit paginé")
    public PageResult<AuditEntry> auditLog(@RequestParam(required = false) String action,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return audit.list(action, PageResult.clampPage(page), PageResult.clampSize(size));
    }

    // ---------------------------------------------------------------------------------------------

    private void validateScope(Role role, UUID centerId, UUID districtId) {
        switch (role) {
            case CENTER_MANAGER -> {
                if (centerId == null) {
                    throw ApiException.badRequest("A center manager must be attached to a center");
                }
                organization.center(centerId).orElseThrow(() -> ApiException.notFound("Center"));
            }
            case DISTRICT_MANAGER -> {
                if (districtId == null) {
                    throw ApiException.badRequest("A district manager must be attached to a district");
                }
                if (organization.districts().stream().noneMatch(d -> d.id().equals(districtId))) {
                    throw ApiException.notFound("District");
                }
            }
            case ADMIN -> {
            }
        }
    }

    private static UUID scopedCenter(Role role, UUID centerId) {
        return role == Role.CENTER_MANAGER ? centerId : null;
    }

    private static UUID scopedDistrict(Role role, UUID districtId) {
        return role == Role.DISTRICT_MANAGER ? districtId : null;
    }

    private static final String USER_SELECT = """
            SELECT u.id, u.username, u.display_name, u.role, u.center_id, c.name AS center_name, u.district_id,
                   d.name AS district_name, u.preferred_locale, u.active, u.created_at
            FROM app_user u
            LEFT JOIN health_center c ON c.id = u.center_id
            LEFT JOIN district d ON d.id = u.district_id""";

    private UserView user(UUID id) {
        return jdbc.sql(USER_SELECT + " WHERE u.id = :id").param("id", id).query(this::mapUser).optional()
                .orElseThrow(() -> ApiException.notFound("User"));
    }

    private UserView mapUser(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new UserView(rs.getObject("id", UUID.class), rs.getString("username"), rs.getString("display_name"),
                Role.valueOf(rs.getString("role")), rs.getObject("center_id", UUID.class),
                rs.getString("center_name"), rs.getObject("district_id", UUID.class), rs.getString("district_name"),
                rs.getString("preferred_locale"), rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant());
    }
}

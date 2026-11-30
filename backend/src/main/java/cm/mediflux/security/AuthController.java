package cm.mediflux.security;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cm.mediflux.audit.AuditService;
import cm.mediflux.common.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentification")
public class AuthController {

    public record LoginRequest(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 128) String password) {
    }

    public record LoginResponse(String token, Instant expiresAt, CurrentUser user) {
    }

    /** Empreinte factice : égalise le temps de réponse quand l'identifiant n'existe pas. */
    private final String dummyHash;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final SecurityProperties props;
    private final AuditService audit;
    private final Clock clock;

    public AuthController(UserRepository users, PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder,
                          SecurityProperties props, AuditService audit, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.props = props;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @PostMapping("/login")
    @Transactional
    @Operation(summary = "Connexion par identifiant et mot de passe ; renvoie un jeton Bearer")
    public LoginResponse login(@Valid @RequestBody LoginRequest req) {
        var row = users.findByUsername(req.username().trim());
        boolean ok = row.isPresent() && row.get().active()
                && passwordEncoder.matches(req.password(), row.get().passwordHash());
        if (row.isEmpty()) {
            passwordEncoder.matches(req.password(), dummyHash);
        }
        if (!ok) {
            audit.recordStandalone(row.map(UserRepository.UserRow::id).orElse(null),
                    req.username().trim(), "LOGIN_FAILED", null);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Invalid username or password");
        }
        var user = row.get().toCurrentUser();
        Instant now = clock.instant();
        Instant exp = now.plus(props.tokenTtl());
        var claims = JwtClaimsSet.builder()
                .issuer("mediflux")
                .subject(user.id().toString())
                .issuedAt(now)
                .expiresAt(exp)
                .id(UUID.randomUUID().toString())
                .claim("role", user.role().name())
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        audit.record(user, "LOGIN", "USER", user.id(), user.centerId(), null);
        return new LoginResponse(token, exp, user);
    }

    @GetMapping("/me")
    @Operation(summary = "Profil et périmètre de l'utilisateur connecté")
    public CurrentUser me(@AuthenticationPrincipal CurrentUser user) {
        return user;
    }
}

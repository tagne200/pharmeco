package cm.mediflux.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import java.util.UUID;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Converter<Jwt, AbstractAuthenticationToken> converter)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable()) // API sans cookie : jeton Bearer uniquement
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/api/admin/**").hasRole(Role.ADMIN.name())
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(entryPoint()))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint())
                        .accessDeniedHandler(accessDeniedHandler()))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'"))
                        .frameOptions(f -> f.deny()));
        return http.build();
    }

    /** Relit l'utilisateur en base : un compte désactivé perd l'accès immédiatement (RM-02). */
    @Bean
    Converter<Jwt, AbstractAuthenticationToken> jwtConverter(UserRepository users) {
        return jwt -> {
            UUID id = UUID.fromString(jwt.getSubject());
            var row = users.findById(id).filter(UserRepository.UserRow::active)
                    .orElseThrow(() -> new DisabledException("Account not found or disabled"));
            var principal = row.toCurrentUser();
            var auth = new UsernamePasswordAuthenticationToken(principal, jwt,
                    List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name())));
            return auth;
        };
    }

    @Bean
    SecretKey jwtKey(SecurityProperties props) {
        byte[] bytes;
        if (props.jwtSecret() == null || props.jwtSecret().isBlank()) {
            if (!props.allowEphemeralSecret()) {
                throw new IllegalStateException(
                        "MEDIFLUX_JWT_SECRET is required (Base64, >= 32 bytes). "
                                + "For local development only, set MEDIFLUX_ALLOW_EPHEMERAL_SECRET=true.");
            }
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            log.warn("No JWT secret configured: using an ephemeral key. Tokens will not survive a restart.");
        } else {
            bytes = decode(props.jwtSecret());
            if (bytes.length < 32) {
                throw new IllegalStateException("MEDIFLUX_JWT_SECRET must decode to at least 32 bytes");
            }
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    private static byte[] decode(String secret) {
        try {
            return Base64.getDecoder().decode(secret.trim());
        } catch (IllegalArgumentException e) {
            return secret.getBytes(StandardCharsets.UTF_8);
        }
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    private static AuthenticationEntryPoint entryPoint() {
        return (request, response, ex) -> writeProblem(response, 401, "Unauthorized", "UNAUTHENTICATED",
                "Authentication required or session expired");
    }

    private static AccessDeniedHandler accessDeniedHandler() {
        return (request, response, ex) -> writeProblem(response, 403, "Forbidden", "ACCESS_DENIED",
                "You do not have access to this resource");
    }

    private static void writeProblem(jakarta.servlet.http.HttpServletResponse response, int status, String title,
                                     String code, String detail) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"code\":\"" + code + "\",\"detail\":\"" + detail + "\"}");
    }
}

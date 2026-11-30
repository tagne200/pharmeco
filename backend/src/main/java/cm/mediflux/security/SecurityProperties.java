package cm.mediflux.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("mediflux.security")
public record SecurityProperties(String jwtSecret, boolean allowEphemeralSecret, Duration tokenTtl) {

    public SecurityProperties {
        if (tokenTtl == null) {
            tokenTtl = Duration.ofHours(2);
        }
    }
}

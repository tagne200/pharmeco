package cm.mediflux.common;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class TimeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Fournit la date « métier » du jour dans le fuseau Africa/Douala. */
    @Component
    public static class BusinessCalendar {
        private final Clock clock;
        private final ZoneId zone;

        public BusinessCalendar(Clock clock, @Value("${mediflux.zone:Africa/Douala}") String zone) {
            this.clock = clock;
            this.zone = ZoneId.of(zone);
        }

        public LocalDate today() {
            return LocalDate.now(clock.withZone(zone));
        }

        public ZoneId zone() {
            return zone;
        }

        public Clock clock() {
            return clock;
        }
    }
}

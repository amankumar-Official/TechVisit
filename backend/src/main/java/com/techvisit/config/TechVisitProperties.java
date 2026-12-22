package com.techvisit.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Strongly typed application properties under the {@code techvisit} prefix.
 */
@ConfigurationProperties(prefix = "techvisit")
@Validated
@Getter
@Setter
public class TechVisitProperties {

    @Valid
    @NotNull
    private Shop shop = new Shop();

    @Valid
    @NotNull
    private Pricing pricing = new Pricing();

    @Valid
    @NotNull
    private Jwt jwt = new Jwt();

    @Valid
    @NotNull
    private Cors cors = new Cors();

    @Valid
    @NotNull
    private RateLimit rateLimit = new RateLimit();

    @Valid
    @NotNull
    private Bootstrap bootstrap = new Bootstrap();

    @Valid
    @NotNull
    private Mail mail = new Mail();

    @Valid
    @NotNull
    private Visit visit = new Visit();

    @Valid
    @NotNull
    private Auth auth = new Auth();

    @Getter
    @Setter
    public static class Shop {

        @NotNull
        private ZoneId timeZone = ZoneId.of("Asia/Kolkata");
    }

    @Getter
    @Setter
    public static class Pricing {

        @NotNull
        @DecimalMin("0.00")
        @DecimalMax("100.00")
        private BigDecimal defaultTaxPercent = new BigDecimal("18.00");
    }

    @Getter
    @Setter
    public static class Jwt {

        @NotBlank
        private String secret;

        @NotBlank
        private String issuer = "techvisit-api";

        @Min(1)
        private long expirationMinutes = 120;
    }

    @Getter
    @Setter
    public static class Cors {

        @NotEmpty
        private List<String> allowedOrigins = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RateLimit {

        private boolean enabled = true;

        @Min(1)
        private int publicRequestsPerMinute = 20;

        @Min(1)
        private int publicTrackingPerMinute = 60;

        @Min(1)
        private int authLoginPerMinute = 15;
    }

    @Getter
    @Setter
    public static class Bootstrap {

        @Valid
        @NotNull
        private Admin admin = new Admin();

        @Getter
        @Setter
        public static class Admin {

            private String fullName = "TechVisit Admin";
            private String email;
            private String password;
        }
    }

    @Getter
    @Setter
    public static class Mail {

        private String from = "";
    }

    @Getter
    @Setter
    public static class Visit {

        @Min(0)
        private long earlyStartMinutes = 60;
    }

    @Getter
    @Setter
    public static class Auth {

        @Min(1)
        private long refreshExpirationDays = 7;

        @NotBlank
        private String refreshCookieName = "tv_refresh_token";

        @NotBlank
        private String refreshCookiePath = "/api/auth";

        private boolean refreshCookieSecure = false;

        @NotBlank
        private String refreshCookieSameSite = "Lax";
    }
}

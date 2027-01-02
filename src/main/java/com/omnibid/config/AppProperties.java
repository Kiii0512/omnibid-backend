package com.omnibid.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Order order = new Order();
    private Auction auction = new Auction();
    private Scheduler scheduler = new Scheduler();
    private Payment payment = new Payment();
    private Security security = new Security();
    private Cors cors = new Cors();
    private Mail mail = new Mail();
    private Otp otp = new Otp();
    private Moderation moderation = new Moderation();
    private Reputation reputation = new Reputation();
    private SavedSearch savedSearch = new SavedSearch();
    private Chat chat = new Chat();
    private Admin admin = new Admin();
    private String frontendUrl = "http://localhost:3000";

    @Getter
    @Setter
    public static class Order {
        @DurationUnit(ChronoUnit.HOURS)
        private Duration paymentDeadlineHours = Duration.ofHours(48);

        @DurationUnit(ChronoUnit.DAYS)
        private Duration confirmDeadlineDays = Duration.ofDays(7);
    }

    @Getter
    @Setter
    public static class Auction {
        @DurationUnit(ChronoUnit.MINUTES)
        private Duration minDurationMinutes = Duration.ofMinutes(60);

        @DurationUnit(ChronoUnit.DAYS)
        private Duration maxDurationDays = Duration.ofDays(30);

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration endingSoonMinutes = Duration.ofMinutes(30);

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration openingSoonMinutes = Duration.ofMinutes(15);

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration leaderEmailShortLeadMinutes = Duration.ofMinutes(3);

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration leaderEmailMediumLeadMinutes = Duration.ofMinutes(120);

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration leaderEmailLongLeadMinutes = Duration.ofMinutes(300);

        private int antiSnipeWindowSeconds = 120;

        private int antiSnipeExtendSeconds = 120;

        private int antiSnipeMaxExtensions = 10;

        private int priceHistoryMaxPoints = 200;
    }

    @Getter
    @Setter
    public static class Scheduler {
        @DurationUnit(ChronoUnit.SECONDS)
        private Duration intervalSeconds = Duration.ofSeconds(10);

        private int batchSize = 100;
    }

    @Getter
    @Setter
    public static class Payment {
        private boolean simulateEnabled = false;
    }

    @Getter
    @Setter
    public static class Security {
        private Login login = new Login();
        private RefreshToken refreshToken = new RefreshToken();
        private Cookie cookie = new Cookie();

        @Getter
        @Setter
        public static class Login {
            private int maxAttempts = 5;

            @DurationUnit(ChronoUnit.MINUTES)
            private Duration windowMinutes = Duration.ofMinutes(15);

            @DurationUnit(ChronoUnit.MINUTES)
            private Duration blockMinutes = Duration.ofMinutes(15);

            private int maxEntries = 50_000;

            private String trustedProxies = "";
        }

        @Getter
        @Setter
        public static class RefreshToken {
            @DurationUnit(ChronoUnit.DAYS)
            private Duration expirationDays = Duration.ofDays(7);
        }

        @Getter
        @Setter
        public static class Cookie {
            private String name = "omnibid_refresh_token";
            private boolean secure = false;
            private String sameSite = "Lax";
            private String path = "/api/v1/auth";
        }
    }

    @Getter
    @Setter
    public static class Cors {
        private String allowedOrigins = "http://localhost:3000";
    }

    @Getter
    @Setter
    public static class Mail {
        private String mode = "log";
        private String from = "OmniBid <no-reply@omnibid.local>";
    }

    @Getter
    @Setter
    public static class Otp {
        private String hmacSecret = "";

        @DurationUnit(ChronoUnit.MINUTES)
        private Duration ttlMinutes = Duration.ofMinutes(10);

        private int maxAttempts = 5;

        @DurationUnit(ChronoUnit.SECONDS)
        private Duration resendCooldownSeconds = Duration.ofSeconds(60);

        private int maxPerHour = 5;
    }

    @Getter
    @Setter
    public static class Moderation {
        private int maxWarningsBeforeBan = 3;
    }

    @Getter
    @Setter
    public static class Reputation {
        private int bayesianMinVotes = 5;
        private double bayesianPrior = 4.0;
        private int reviewEditWindowDays = 7;
    }

    @Getter
    @Setter
    public static class SavedSearch {
        private int maxPerUser = 10;
    }

    @Getter
    @Setter
    public static class Chat {
        private int maxMessageLength = 1000;
        private int defaultPageSize = 50;
        private int maxPageSize = 100;
        private int maxConversations = 50;
        private Image image = new Image();

        @Getter
        @Setter
        public static class Image {
            private long maxSizeBytes = 10_485_760L;
            private int maxPerMessage = 5;
        }
    }

    @Getter
    @Setter
    public static class Admin {
        private Dashboard dashboard = new Dashboard();
        private Export export = new Export();

        @Getter
        @Setter
        public static class Dashboard {
            private int maxRangeDays = 180;
        }

        @Getter
        @Setter
        public static class Export {
            private int maxRows = 5000;
        }
    }
}

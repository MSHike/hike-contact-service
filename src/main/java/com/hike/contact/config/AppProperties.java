package com.hike.contact.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "contact-service")
public class AppProperties {

    @Valid
    private Sync sync = new Sync();

    @Valid
    private Cache cache = new Cache();

    @Valid
    private Kafka kafka = new Kafka();

    @Getter
    @Setter
    public static class Sync {
        @Positive
        private int maxContactsPerRequest = 5000;

        @Min(1)
        private int batchSize = 500;

        @Positive
        private int asyncThreshold = 5000;
    }

    @Getter
    @Setter
    public static class Cache {
        @Positive
        private int phoneHashTtlHours = 2;

        @Positive
        private int tenantConfigTtlMinutes = 5;
    }

    @Getter
    @Setter
    public static class Kafka {
        @Valid
        private KafkaTopic topic = new KafkaTopic();
    }

    @Getter
    @Setter
    public static class KafkaTopic {
        @NotBlank
        private String userRegistered = "user-registered";

        @NotBlank
        private String contactEvents = "contact-events";
    }
}

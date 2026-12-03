package com.example.waitlist.config;

import java.util.List;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The one course offering this service manages, read from application.yml.
 */
@ConfigurationProperties(prefix = "offering")
public record OfferingProperties(String code, int capacity, List<String> prerequisites) {

    public OfferingProperties {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("offering.code is required");
        }
        if (capacity < 1) {
            throw new IllegalArgumentException("offering.capacity must be at least 1");
        }
        // course codes are compared in upper case everywhere
        prerequisites = prerequisites == null
                ? List.of()
                : prerequisites.stream().map(c -> c.trim().toUpperCase(Locale.ROOT)).toList();
    }
}

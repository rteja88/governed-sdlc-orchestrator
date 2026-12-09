package com.example.shortener.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public class ShortLinkModels {

    public record CreateLinkRequest(
            @NotBlank(message = "longUrl is required")
            String longUrl,

            @Size(min = 3, max = 32, message = "customAlias must be between 3 and 32 characters")
            @Pattern(regexp = "^[a-zA-Z0-9_-]*$", message = "customAlias must be alphanumeric, underscore, or hyphen")
            String customAlias,

            @Min(value = 1, message = "ttlSeconds must be positive")
            Long ttlSeconds
    ) {}

    public record ShortLinkResponse(
            String code,
            String shortUrl,
            String longUrl,
            Instant createdAt,
            Instant expiresAt,
            long clickCount,
            Instant lastAccessedAt
    ) {}

    public static class LinkEntity {
        public final String code;
        public final String longUrl;
        public final Instant createdAt;
        public Instant expiresAt;
        public long clickCount;
        public Instant lastAccessedAt;

        public LinkEntity(String code, String longUrl, Instant createdAt, Instant expiresAt) {
            this.code = code;
            this.longUrl = longUrl;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
            this.clickCount = 0L;
        }
    }
}

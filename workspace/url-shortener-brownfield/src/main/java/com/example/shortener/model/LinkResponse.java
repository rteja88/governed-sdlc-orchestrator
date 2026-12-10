package com.example.shortener.model;

import java.time.Instant;

public record LinkResponse(
        String code,
        String shortUrl,
        String longUrl,
        Instant createdAt,
        Instant expiresAt,
        long clickCount,
        Instant lastAccessedAt
) {}

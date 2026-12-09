package com.example.shortener.service;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class UrlShortenerService {
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
    private final Map<String, LinkRecord> store = new ConcurrentHashMap<>();

    public LinkRecord createLink(String code, String rawUrl, Instant createdAt, Instant expiresAt) {
        URI uri = URI.create(rawUrl.trim());
        if (uri.getScheme() == null || !ALLOWED_SCHEMES.contains(uri.getScheme().toLowerCase())) {
            throw new IllegalArgumentException("Unsafe URL scheme: " + rawUrl);
        }
        LinkRecord rec = new LinkRecord(code, rawUrl.trim(), createdAt, expiresAt);
        if (store.putIfAbsent(code, rec) != null) {
            throw new IllegalStateException("Duplicate alias: " + code);
        }
        return rec;
    }

    public String resolve(String code, Instant now) {
        LinkRecord entity = store.get(code);
        if (entity == null) throw new NoSuchElementException("Not found: " + code);
        if (entity.expiresAt != null && !entity.expiresAt.isAfter(now)) {
            throw new IllegalStateException("Expired link (410 Gone): " + code);
        }
        entity.clickCount++;
        entity.lastAccessedAt = now;
        return entity.longUrl;
    }

    public LinkRecord stats(String code) {
        return store.get(code);
    }

    public static class LinkRecord {
        public final String code;
        public final String longUrl;
        public final Instant createdAt;
        public final Instant expiresAt;
        public long clickCount;
        public Instant lastAccessedAt;

        public LinkRecord(String code, String longUrl, Instant createdAt, Instant expiresAt) {
            this.code = code;
            this.longUrl = longUrl;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
        }
    }
}

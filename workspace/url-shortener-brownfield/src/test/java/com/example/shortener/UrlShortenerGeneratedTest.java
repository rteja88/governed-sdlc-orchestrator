package com.example.shortener;

import com.example.shortener.service.UrlShortenerService;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class UrlShortenerGeneratedTest {

    @Test
    void createsResolvesAndTracksClicks() {
        UrlShortenerService svc = new UrlShortenerService();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        svc.createLink("abc123", "https://example.com/docs", t0, null);
        assertEquals("https://example.com/docs", svc.resolve("abc123", t0.plusSeconds(1)));
        assertEquals(1L, svc.stats("abc123").clickCount);
    }

    @Test
    void rejectsUnsafeSchemes() {
        UrlShortenerService svc = new UrlShortenerService();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        assertThrows(IllegalArgumentException.class, () ->
                svc.createLink("bad1", "javascript:alert(1)", t0, null));
    }

    @Test
    void expiresExactlyAtBoundary() {
        UrlShortenerService svc = new UrlShortenerService();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        svc.createLink("ttl1", "https://example.com/ttl", t0, t0.plusSeconds(10));
        assertThrows(IllegalStateException.class, () ->
                svc.resolve("ttl1", t0.plusSeconds(10)));
    }
}

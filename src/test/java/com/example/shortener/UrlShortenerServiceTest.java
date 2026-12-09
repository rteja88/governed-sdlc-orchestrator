package com.example.shortener;

import com.example.shortener.model.ShortLinkModels.CreateLinkRequest;
import com.example.shortener.model.ShortLinkModels.ShortLinkResponse;
import com.example.shortener.service.UrlShortenerService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class UrlShortenerServiceTest {

    @Test
    void createRedirectAndTrackAnalytics() {
        UrlShortenerService svc = new UrlShortenerService();
        ShortLinkResponse created = svc.createLink(
                new CreateLinkRequest("https://example.com/spring", "sp1", null),
                "http://localhost:8080"
        );
        assertEquals("sp1", created.code());

        String target = svc.resolveAndRecordClick("sp1");
        assertEquals("https://example.com/spring", target);
        assertEquals(1L, svc.getStats("sp1", "http://localhost:8080").clickCount());
    }

    @Test
    void blocksUnsafeSchemes() {
        UrlShortenerService svc = new UrlShortenerService();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                svc.createLink(new CreateLinkRequest("javascript:alert(1)", null, null), "http://localhost:8080")
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void expiredLinkReturns410Gone() {
        UrlShortenerService svc = new UrlShortenerService();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        svc.setClock(Clock.fixed(t0, ZoneOffset.UTC));
        svc.createLink(new CreateLinkRequest("https://example.com/ttl", "ttl1", 10L), "http://localhost:8080");

        svc.setClock(Clock.fixed(t0.plusSeconds(10), ZoneOffset.UTC));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> svc.resolveAndRecordClick("ttl1"));
        assertEquals(HttpStatus.GONE, ex.getStatusCode());
    }
}

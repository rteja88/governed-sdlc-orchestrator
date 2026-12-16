package com.example.shortener;

import com.example.shortener.model.ShortLinkModels.CreateLinkRequest;
import com.example.shortener.model.ShortLinkModels.ShortLinkResponse;
import com.example.shortener.persistence.LinkEntityRepository;
import com.example.shortener.service.UrlShortenerService;
import com.example.orchestrator.OrchestratorApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:shortener-tests;DB_CLOSE_DELAY=-1",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ContextConfiguration(classes = OrchestratorApplication.class)
@Import(UrlShortenerService.class)
class UrlShortenerServiceTest {

    @Autowired
    private UrlShortenerService svc;

    @Autowired
    private LinkEntityRepository repository;

    @BeforeEach
    void clearLinks() {
        repository.deleteAll();
        svc.setClock(Clock.systemUTC());
    }

    @Test
    void createRedirectAndTrackAnalytics() {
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
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                svc.createLink(new CreateLinkRequest("javascript:alert(1)", null, null), "http://localhost:8080")
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void expiredLinkReturns410Gone() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        svc.setClock(Clock.fixed(t0, ZoneOffset.UTC));
        svc.createLink(new CreateLinkRequest("https://example.com/ttl", "ttl1", 10L), "http://localhost:8080");

        svc.setClock(Clock.fixed(t0.plusSeconds(10), ZoneOffset.UTC));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> svc.resolveAndRecordClick("ttl1"));
        assertEquals(HttpStatus.GONE, ex.getStatusCode());
    }
}

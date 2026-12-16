package com.example.shortener.service;

import com.example.shortener.model.ShortLinkModels.CreateLinkRequest;
import com.example.shortener.model.ShortLinkModels.ShortLinkResponse;
import com.example.shortener.persistence.LinkEntity;
import com.example.shortener.persistence.LinkEntityRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;

@Service
public class UrlShortenerService {

    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
    private static final int CODE_LENGTH = 6;
    private static final int MAX_COLLISION_RETRIES = 5;

    private final LinkEntityRepository repository;
    private final SecureRandom random = new SecureRandom();
    private Clock clock = Clock.systemUTC();

    public UrlShortenerService(LinkEntityRepository repository) {
        this.repository = repository;
    }

    public void setClock(Clock clock) {
        this.clock = clock;
    }

    public ShortLinkResponse createLink(CreateLinkRequest req, String baseUrl) {
        String cleanUrl = validateUrl(req.longUrl());
        Instant now = Instant.now(clock);
        Instant expiresAt = req.ttlSeconds() != null ? now.plusSeconds(req.ttlSeconds()) : null;

        String code;
        if (req.customAlias() != null && !req.customAlias().isBlank()) {
            code = req.customAlias().trim();
            LinkEntity entity = new LinkEntity(code, cleanUrl, now, expiresAt);
            try {
                repository.saveAndFlush(entity);
            } catch (DataIntegrityViolationException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Custom alias already exists: " + code);
            }
            return toResponse(entity, baseUrl);
        }

        for (int attempt = 0; attempt < MAX_COLLISION_RETRIES; attempt++) {
            code = randomCode();
            LinkEntity entity = new LinkEntity(code, cleanUrl, now, expiresAt);
            try {
                repository.saveAndFlush(entity);
                return toResponse(entity, baseUrl);
            } catch (DataIntegrityViolationException ex) {
                continue;
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not allocate unique short code");
    }

    public String resolveAndRecordClick(String code) {
        LinkEntity entity = repository.findById(code).orElse(null);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found: " + code);
        }
        Instant now = Instant.now(clock);
        if (entity.expiresAt != null && !entity.expiresAt.isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Short link has expired: " + code);
        }
        if (repository.recordClick(code, now) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found: " + code);
        }
        return entity.longUrl;
    }

    public ShortLinkResponse getStats(String code, String baseUrl) {
        LinkEntity entity = repository.findById(code).orElse(null);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found: " + code);
        }
        return toResponse(entity, baseUrl);
    }

    public String validateUrl(String raw) {
        try {
            String trimmed = raw == null ? "" : raw.trim();
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!ALLOWED_SCHEMES.contains(scheme) || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only valid http/https URLs are allowed");
            }
            return trimmed;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed URL: " + raw);
        }
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private ShortLinkResponse toResponse(LinkEntity e, String baseUrl) {
        return new ShortLinkResponse(
                e.code,
                baseUrl + "/s/" + e.code,
                e.longUrl,
                e.createdAt,
                e.expiresAt,
                e.clickCount,
                e.lastAccessedAt
        );
    }
}

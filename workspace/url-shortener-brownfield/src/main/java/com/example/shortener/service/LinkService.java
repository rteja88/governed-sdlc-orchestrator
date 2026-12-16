package com.example.shortener.service;

import com.example.shortener.model.CreateLinkRequest;
import com.example.shortener.model.LinkEntity;
import com.example.shortener.model.LinkResponse;
import com.example.shortener.repository.LinkRepository;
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
public class LinkService {

    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
    private static final int CODE_LENGTH = 6;
    private static final int MAX_COLLISION_RETRIES = 5;

    private final LinkRepository repository;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public LinkService(LinkRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public LinkResponse create(CreateLinkRequest request, String baseUrl) {
        String longUrl = validateUrl(request.longUrl());
        Instant now = Instant.now(clock);
        Instant expiresAt = request.ttlSeconds() == null ? null : now.plusSeconds(request.ttlSeconds());
        if (request.customAlias() != null && !request.customAlias().isBlank()) {
            LinkEntity entity = new LinkEntity(request.customAlias().trim(), longUrl, now, expiresAt);
            try {
                repository.saveAndFlush(entity);
            } catch (DataIntegrityViolationException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Custom alias already exists.");
            }
            return response(entity, baseUrl);
        }
        for (int attempt = 0; attempt < MAX_COLLISION_RETRIES; attempt++) {
            LinkEntity entity = new LinkEntity(randomCode(), longUrl, now, expiresAt);
            try {
                repository.saveAndFlush(entity);
                return response(entity, baseUrl);
            } catch (DataIntegrityViolationException ex) {
                // Retry only short-code collisions.
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not allocate a unique short code.");
    }

    public String resolve(String code) {
        LinkEntity entity = repository.findById(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found."));
        Instant now = Instant.now(clock);
        if (entity.expiresAt != null && !entity.expiresAt.isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Short link has expired.");
        }
        if (repository.recordClick(code, now) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found.");
        }
        return entity.longUrl;
    }

    public LinkResponse stats(String code, String baseUrl) {
        LinkEntity entity = repository.findById(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Short link not found."));
        return response(entity, baseUrl);
    }

    private static String validateUrl(String rawUrl) {
        try {
            String value = rawUrl == null ? "" : rawUrl.trim();
            URI uri = URI.create(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!ALLOWED_SCHEMES.contains(scheme) || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only valid http/https URLs are allowed.");
            }
            return value;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed URL.");
        }
    }

    private String randomCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private static LinkResponse response(LinkEntity entity, String baseUrl) {
        return new LinkResponse(
                entity.code,
                baseUrl + "/s/" + entity.code,
                entity.longUrl,
                entity.createdAt,
                entity.expiresAt,
                entity.clickCount,
                entity.lastAccessedAt
        );
    }
}

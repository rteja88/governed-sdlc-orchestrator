package com.example.shortener.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "short_links")
public class LinkEntity {

    @Id
    @Column(name = "code", nullable = false, length = 32)
    public String code;

    @Column(name = "long_url", nullable = false, columnDefinition = "text")
    public String longUrl;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "click_count", nullable = false)
    public long clickCount;

    @Column(name = "last_accessed_at")
    public Instant lastAccessedAt;

    protected LinkEntity() {}

    public LinkEntity(String code, String longUrl, Instant createdAt, Instant expiresAt) {
        this.code = code;
        this.longUrl = longUrl;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }
}

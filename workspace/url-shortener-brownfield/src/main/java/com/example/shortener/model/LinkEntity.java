package com.example.shortener.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "short_links")
public class LinkEntity {

    @Id
    @Column(length = 32)
    public String code;

    @Column(nullable = false, columnDefinition = "text")
    public String longUrl;

    @Column(nullable = false)
    public Instant createdAt;

    public Instant expiresAt;

    @Column(nullable = false)
    public long clickCount;

    public Instant lastAccessedAt;

    protected LinkEntity() {}

    public LinkEntity(String code, String longUrl, Instant createdAt, Instant expiresAt) {
        this.code = code;
        this.longUrl = longUrl;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }
}

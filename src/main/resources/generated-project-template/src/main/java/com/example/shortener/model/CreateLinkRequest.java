package com.example.shortener.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateLinkRequest(
        @NotBlank String longUrl,
        @Size(min = 3, max = 32)
        @Pattern(regexp = "^[a-zA-Z0-9_-]*$")
        String customAlias,
        @Min(1) Long ttlSeconds
) {}

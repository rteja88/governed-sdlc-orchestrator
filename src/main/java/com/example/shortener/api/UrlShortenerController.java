package com.example.shortener.api;

import com.example.shortener.model.ShortLinkModels.CreateLinkRequest;
import com.example.shortener.model.ShortLinkModels.ShortLinkResponse;
import com.example.shortener.service.UrlShortenerService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
public class UrlShortenerController {

    private final UrlShortenerService service;

    public UrlShortenerController(UrlShortenerService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/links")
    public ResponseEntity<ShortLinkResponse> createLink(
            @Valid @RequestBody CreateLinkRequest request,
            HttpServletRequest httpRequest
    ) {
        String baseUrl = httpRequest.getScheme() + "://" + httpRequest.getServerName() + ":" + httpRequest.getServerPort();
        ShortLinkResponse created = service.createLink(request, baseUrl);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/s/{code}")
    public ResponseEntity<Void> redirect(@PathVariable("code") String code) {
        String targetUrl = service.resolveAndRecordClick(code);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(targetUrl).toString())
                .build();
    }

    @GetMapping("/api/v1/links/{code}/stats")
    public ResponseEntity<ShortLinkResponse> stats(
            @PathVariable("code") String code,
            HttpServletRequest httpRequest
    ) {
        String baseUrl = httpRequest.getScheme() + "://" + httpRequest.getServerName() + ":" + httpRequest.getServerPort();
        return ResponseEntity.ok(service.getStats(code, baseUrl));
    }
}

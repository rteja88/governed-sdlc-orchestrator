package com.example.shortener;

import com.example.shortener.repository.LinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "shortener.security.username=test-stats",
        "shortener.security.password=test-stats-password"
})
@AutoConfigureMockMvc
class LinkApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LinkRepository repository;

    @BeforeEach
    void clearLinks() {
        repository.deleteAll();
    }

    @Test
    void createsRedirectsAndTracksAnalytics() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"longUrl":"https://example.com/docs","customAlias":"docs-link","ttlSeconds":3600}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("docs-link"));

        mockMvc.perform(get("/s/docs-link"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/docs"));

        mockMvc.perform(get("/api/v1/links/docs-link/stats"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/links/docs-link/stats")
                        .with(httpBasic("test-stats", "test-stats-password")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clickCount").value(1));
    }

    @Test
    void rejectsUnsafeUrlSchemes() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"longUrl":"javascript:alert(1)"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiresLinksAtTheExactExpiryInstant() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"longUrl":"https://example.com/ttl","customAlias":"ttl-link","ttlSeconds":1}
                                """))
                .andExpect(status().isCreated());

        Thread.sleep(1100);
        mockMvc.perform(get("/s/ttl-link"))
                .andExpect(status().isGone());
    }
}

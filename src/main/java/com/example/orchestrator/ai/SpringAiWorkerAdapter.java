package com.example.orchestrator.ai;

import com.example.orchestrator.model.ContractAndState.AmbiguityItem;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.Scenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class SpringAiWorkerAdapter {

    private static final Logger log = LoggerFactory.getLogger(SpringAiWorkerAdapter.class);

    private final ChatClient chatClient;
    private final String apiKey;

    public SpringAiWorkerAdapter(
            ChatClient.Builder builder,
            @Value("${spring.ai.openai.api-key:}") String apiKey
    ) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.chatClient = builder
                .defaultSystem("""
                        You are a disciplined Java 21 / Spring Boot SDLC worker inside a governed DAG orchestrator.
                        Follow the JSON contract strictly. Surface ambiguities when scope is underspecified.
                        Never allow unsafe URL schemes (javascript:, file:, data:, vbscript:).
                        """)
                .build();
    }

    public record RequirementsOutput(
            Map<String, Object> normalizedSpec,
            List<AmbiguityItem> ambiguities,
            List<String> assumptions
    ) {}

    public record CodeBundleOutput(
            String rationale,
            Map<String, String> files
    ) {}

    private boolean hasLiveKey() {
        return !apiKey.isBlank() && !"demo-mode-fallback".equalsIgnoreCase(apiKey);
    }

    public RequirementsOutput analyzeRequirements(RequirementContract contract, Map<String, String> clarifications) {
        if (hasLiveKey()) {
            try {
                return chatClient.prompt()
                        .user(u -> u.text("""
                                Contract: {contract}
                                Clarifications: {clarifications}
                                Produce normalizedSpec, ambiguities, and assumptions for this Spring Boot URL shortener run.
                                """)
                                .param("contract", contract.toString())
                                .param("clarifications", clarifications.toString()))
                        .call()
                        .entity(RequirementsOutput.class);
            } catch (Exception ex) {
                log.warn("Spring AI call fell back to deterministic mode: {}", ex.getMessage());
            }
        }

        List<AmbiguityItem> ambiguities = new ArrayList<>();
        if (contract.scenario() == Scenario.AMBIGUOUS && clarifications.isEmpty()) {
            ambiguities.add(new AmbiguityItem(
                    "AMB-1",
                    "Does 'track usage' require aggregate clickCount + lastAccessedAt only, or per-click referrer/user-agent events?",
                    "Aggregate clickCount and lastAccessedAt per short code."
            ));
            ambiguities.add(new AmbiguityItem(
                    "AMB-2",
                    "Should duplicate long URLs return an existing code (idempotent) or create a new short code?",
                    "Create a new short code unless customAlias is provided."
            ));
        }

        List<String> assumptions = new ArrayList<>();
        clarifications.forEach((k, v) -> assumptions.add(k + " (Clarified): " + v));
        if (contract.allowProvisionalDefaults()) {
            ambiguities.forEach(a -> assumptions.add(a.id() + " (Default): " + a.defaultAssumption()));
        }

        boolean ttlEnabled = contract.scenario() == Scenario.BROWNFIELD
                || contract.requirementSummary().toLowerCase(Locale.ROOT).contains("ttl")
                || contract.requirementSummary().toLowerCase(Locale.ROOT).contains("expir");

        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("service", contract.targetService());
        spec.put("targetStack", "Java 21 / Spring Boot");
        spec.put("apis", List.of("POST /api/v1/links", "GET /s/{code}", "GET /api/v1/links/{code}/stats", "GET /actuator/health"));
        spec.put("ttlExpiration", ttlEnabled);
        spec.put("allowedSchemes", List.of("http", "https"));
        spec.put("analytics", List.of("clickCount", "lastAccessedAt"));

        return new RequirementsOutput(spec, ambiguities, assumptions);
    }

    public CodeBundleOutput generateSpringBootShortenerArtifacts(
            RequirementContract contract,
            Map<String, Object> normalizedSpec,
            int attempt,
            String retryFeedback
    ) {
        if (hasLiveKey()) {
            try {
                return chatClient.prompt()
                        .user(u -> u.text("""
                                Generate a complete standalone Maven Spring Boot URL Shortener project
                                (pom.xml, UrlShortenerService.java, UrlShortenerServiceTest.java) for contract: {contract}
                                Normalized Spec: {spec}
                                Attempt: {attempt}, Retry Feedback: {feedback}
                                """)
                                .param("contract", contract.toString())
                                .param("spec", normalizedSpec.toString())
                                .param("attempt", attempt)
                                .param("feedback", retryFeedback == null ? "NONE" : retryFeedback))
                        .call()
                        .entity(CodeBundleOutput.class);
            } catch (Exception ex) {
                log.warn("Spring AI codegen fell back to deterministic template: {}", ex.getMessage());
            }
        }

        boolean simulateFirstAttemptDefect = (contract.scenario() == Scenario.BROWNFIELD && attempt == 1 && contract.maxRetries() > 0);
        String expiryCondition = simulateFirstAttemptDefect
                ? "        if (entity.expiresAt != null && entity.expiresAt.isBefore(now)) {"
                : "        if (entity.expiresAt != null && !entity.expiresAt.isAfter(now)) {";

        String pomXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>generated-url-shortener</artifactId>
                    <version>1.0.0</version>
                    <properties>
                        <maven.compiler.source>21</maven.compiler.source>
                        <maven.compiler.target>21</maven.compiler.target>
                    </properties>
                    <dependencies>
                        <dependency>
                            <groupId>org.junit.jupiter</groupId>
                            <artifactId>junit-jupiter</artifactId>
                            <version>5.11.4</version>
                            <scope>test</scope>
                        </dependency>
                        <dependency>
                            <groupId>org.junit.platform</groupId>
                            <artifactId>junit-platform-launcher</artifactId>
                            <version>1.11.4</version>
                            <scope>test</scope>
                        </dependency>
                    </dependencies>
                    <build>
                        <plugins>
                            <plugin>
                                <groupId>org.apache.maven.plugins</groupId>
                                <artifactId>maven-surefire-plugin</artifactId>
                                <version>3.5.4</version>
                            </plugin>
                        </plugins>
                    </build>
                </project>
                """;

        String javaServiceCode = """
                package com.example.shortener.service;

                import java.net.URI;
                import java.time.Instant;
                import java.util.Map;
                import java.util.NoSuchElementException;
                import java.util.Set;
                import java.util.concurrent.ConcurrentHashMap;

                public class UrlShortenerService {
                    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
                    private final Map<String, LinkRecord> store = new ConcurrentHashMap<>();

                    public LinkRecord createLink(String code, String rawUrl, Instant createdAt, Instant expiresAt) {
                        URI uri = URI.create(rawUrl.trim());
                        if (uri.getScheme() == null || !ALLOWED_SCHEMES.contains(uri.getScheme().toLowerCase())) {
                            throw new IllegalArgumentException("Unsafe URL scheme: " + rawUrl);
                        }
                        LinkRecord rec = new LinkRecord(code, rawUrl.trim(), createdAt, expiresAt);
                        if (store.putIfAbsent(code, rec) != null) {
                            throw new IllegalStateException("Duplicate alias: " + code);
                        }
                        return rec;
                    }

                    public String resolve(String code, Instant now) {
                        LinkRecord entity = store.get(code);
                        if (entity == null) throw new NoSuchElementException("Not found: " + code);
                %s
                            throw new IllegalStateException("Expired link (410 Gone): " + code);
                        }
                        entity.clickCount++;
                        entity.lastAccessedAt = now;
                        return entity.longUrl;
                    }

                    public LinkRecord stats(String code) {
                        return store.get(code);
                    }

                    public static class LinkRecord {
                        public final String code;
                        public final String longUrl;
                        public final Instant createdAt;
                        public final Instant expiresAt;
                        public long clickCount;
                        public Instant lastAccessedAt;

                        public LinkRecord(String code, String longUrl, Instant createdAt, Instant expiresAt) {
                            this.code = code;
                            this.longUrl = longUrl;
                            this.createdAt = createdAt;
                            this.expiresAt = expiresAt;
                        }
                    }
                }
                """.formatted(expiryCondition);

        String javaTestCode = """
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
                """;

        Map<String, String> generated = new LinkedHashMap<>();
        generated.put("pom.xml", pomXml);
        generated.put("src/main/java/com/example/shortener/service/UrlShortenerService.java", javaServiceCode);
        generated.put("src/test/java/com/example/shortener/UrlShortenerGeneratedTest.java", javaTestCode);

        return new CodeBundleOutput(
                "Generated standalone Maven Java 21 URL Shortener project and JUnit 5 verification suite.",
                generated
        );
    }
}

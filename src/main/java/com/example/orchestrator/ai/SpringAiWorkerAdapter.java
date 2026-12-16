package com.example.orchestrator.ai;

import com.example.orchestrator.model.ContractAndState.AmbiguityItem;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.Scenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class SpringAiWorkerAdapter {

    private static final Logger log = LoggerFactory.getLogger(SpringAiWorkerAdapter.class);
    private static final Set<String> REQUIRED_PROJECT_FILES = Set.of(
            "pom.xml",
            ".env.example",
            "src/main/java/com/example/shortener/UrlShortenerApplication.java",
            "src/main/java/com/example/shortener/api/LinkController.java",
            "src/main/java/com/example/shortener/model/CreateLinkRequest.java",
            "src/main/java/com/example/shortener/model/LinkEntity.java",
            "src/main/java/com/example/shortener/model/LinkResponse.java",
            "src/main/java/com/example/shortener/repository/LinkRepository.java",
            "src/main/java/com/example/shortener/service/LinkService.java",
            "src/main/resources/application.yml",
            "src/test/java/com/example/shortener/LinkApiIntegrationTest.java",
            "README.md",
            "ENGINEERING_REPORT.md"
    );
    private static final Set<String> AUTHENTICATION_MARKERS = Set.of(
            "spring-boot-starter-security",
            "securityfilterchain",
            "httpbasic(",
            "userdetailsservice",
            "authorizehttprequests"
    );

    private final ChatClient chatClient;
    private final String apiKey;
    private final RunnableProjectGenerator projectGenerator = new RunnableProjectGenerator();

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
                RequirementsOutput output = chatClient.prompt()
                        .user(u -> u.text("""
                                Contract: {contract}
                                Clarifications: {clarifications}
                                Return normalizedSpec, ambiguities, and assumptions as JSON.
                                Do not omit unresolved ambiguity items.
                                """)
                                .param("contract", contract.toString())
                                .param("clarifications", clarifications.toString()))
                        .call()
                        .entity(RequirementsOutput.class);
                if (output != null && output.normalizedSpec() != null
                        && output.ambiguities() != null && output.assumptions() != null) {
                    return output;
                }
                log.warn("Spring AI returned an incomplete requirements result; using deterministic analysis.");
            } catch (Exception ex) {
                log.warn("Spring AI requirements analysis fell back to deterministic mode: {}", ex.getMessage());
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
        clarifications.forEach((key, value) -> assumptions.add(key + " (Clarified): " + value));
        if (contract.allowProvisionalDefaults()) {
            ambiguities.forEach(item -> assumptions.add(item.id() + " (Default): " + item.defaultAssumption()));
        }

        String requirement = contract.requirementSummary().toLowerCase(Locale.ROOT);
        boolean ttlEnabled = contract.scenario() == Scenario.BROWNFIELD
                || requirement.contains("ttl")
                || requirement.contains("expir");
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("service", contract.targetService());
        spec.put("targetStack", "Java 21 / Spring Boot 3.4.3");
        spec.put("apis", List.of(
                "POST /api/v1/links",
                "GET /s/{code}",
                "GET /api/v1/links/{code}/stats",
                "GET /actuator/health"
        ));
        spec.put("ttlExpiration", ttlEnabled);
        spec.put("allowedSchemes", List.of("http", "https"));
        spec.put("analytics", List.of("clickCount", "lastAccessedAt"));
        spec.put("persistence", "H2 demo profile and PostgreSQL profile");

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
                CodeBundleOutput output = chatClient.prompt()
                        .user(u -> u.text("""
                                Generate a complete runnable Java 21 / Spring Boot 3.4.3 URL shortener project.
                                Include all required files at the exact relative paths:
                                {requiredFiles}
                                Implement POST /api/v1/links, GET /s/{code}, GET /api/v1/links/{code}/stats,
                                HTTP/HTTPS validation, public persistent click analytics, and TTL expiry.
                                Do not add authentication or security configuration. The integration test must check those routes and the expiry boundary without credentials.
                                Contract: {contract}
                                Normalized requirements: {spec}
                                Attempt: {attempt}
                                Retry feedback: {feedback}
                                """)
                                .param("requiredFiles", REQUIRED_PROJECT_FILES)
                                .param("contract", contract.toString())
                                .param("spec", normalizedSpec.toString())
                                .param("attempt", attempt)
                                .param("feedback", retryFeedback == null ? "NONE" : retryFeedback))
                        .call()
                        .entity(CodeBundleOutput.class);
                if (isCompleteProject(output)) {
                    return output;
                }
                log.warn("Spring AI project output was incomplete; using the verified deterministic scaffold.");
            } catch (Exception ex) {
                log.warn("Spring AI project generation fell back to the deterministic scaffold: {}", ex.getMessage());
            }
        }

        return new CodeBundleOutput(
                "Generated a complete Spring Boot 3.4.3 application with API, relational persistence, integration tests, and run documentation.",
                projectGenerator.generate(contract)
        );
    }

    private static boolean isCompleteProject(CodeBundleOutput output) {
        if (output == null || output.files() == null
                || !REQUIRED_PROJECT_FILES.stream().allMatch(path -> {
                    String content = output.files().get(path);
                    return content != null && !content.isBlank();
                })) {
            return false;
        }
        return output.files().entrySet().stream().noneMatch(entry -> {
            String path = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
            String content = entry.getValue() == null ? "" : entry.getValue().toLowerCase(Locale.ROOT);
            return path.contains("/security/")
                    || AUTHENTICATION_MARKERS.stream().anyMatch(content::contains);
        });
    }
}

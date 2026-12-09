package com.example.orchestrator.ai;

import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.Scenario;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class RunnableProjectGenerator {

    private static final List<String> TEMPLATE_FILES = List.of(
            "pom.xml",
            "Dockerfile",
            "docker-compose.yml",
            ".gitignore",
            ".env.example",
            "README.md",
            "ENGINEERING_REPORT.md",
            "src/main/java/com/example/shortener/UrlShortenerApplication.java",
            "src/main/java/com/example/shortener/api/LinkController.java",
            "src/main/java/com/example/shortener/model/CreateLinkRequest.java",
            "src/main/java/com/example/shortener/model/LinkEntity.java",
            "src/main/java/com/example/shortener/model/LinkResponse.java",
            "src/main/java/com/example/shortener/repository/LinkRepository.java",
            "src/main/java/com/example/shortener/security/SecurityConfiguration.java",
            "src/main/java/com/example/shortener/service/LinkService.java",
            "src/main/resources/application.yml",
            "src/main/resources/application-postgres.yml",
            "src/test/java/com/example/shortener/LinkApiIntegrationTest.java"
    );

    public Map<String, String> generate(RequirementContract contract) {
        Map<String, String> files = new LinkedHashMap<>();
        for (String path : TEMPLATE_FILES) {
            files.put(path, readTemplate(path));
        }

        String artifactId = contract.targetService().toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (artifactId.isBlank()) {
            artifactId = "generated-url-shortener";
        }
        String requirement = contract.requirementSummary().replace("\r", " ").replace("\n", " ").trim();
        Map<String, String> replacements = Map.of(
                "{{SERVICE_NAME}}", contract.targetService(),
                "{{ARTIFACT_ID}}", artifactId,
                "{{SCENARIO}}", contract.scenario().name(),
                "{{REQUIREMENT_SUMMARY}}", requirement,
                "@EXPIRY_CONDITION@", "!entity.expiresAt.isAfter(now)"
        );
        files.replaceAll((path, content) -> replace(content, replacements));
        return files;
    }

    private static String readTemplate(String path) {
        ClassPathResource resource = new ClassPathResource("generated-project-template/" + path);
        try (InputStream input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not load generated project template: " + path, ex);
        }
    }

    private static String replace(String content, Map<String, String> replacements) {
        String result = content;
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            result = result.replace(replacement.getKey(), replacement.getValue());
        }
        return result;
    }
}

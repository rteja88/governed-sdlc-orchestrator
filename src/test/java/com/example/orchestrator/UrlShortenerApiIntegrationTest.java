package com.example.orchestrator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "orchestrator.run-real-maven-tests=false",
        "orchestrator.snapshot-root=./target/agent-mode-test-snapshots",
        "orchestrator.runs-dir=./target/agent-mode-test-runs"
})
@AutoConfigureMockMvc
class UrlShortenerApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void servesTheShortenerUiAtTheHomePage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("forward:index.html"));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Long link.")))
                .andExpect(content().string(containsString("Agent conversation")))
                .andExpect(content().string(containsString("dag-graph")));
    }

    @Test
    void uploadsAmbiguousTemplateAndReturnsClarificationCheckpoint() throws Exception {
        String template = """
                SCENARIO: AMBIGUOUS
                TARGET_SERVICE: ui-test-shortener
                REPO_PATH: ./target/agent-mode-test-workspace/%s
                REQUIREMENT_SUMMARY: Track link usage.
                POLICY_MAX_RETRIES: 1
                ALLOW_PROVISIONAL_DEFAULTS: false
                HITL_GATES: RELEASE_READINESS
                """.formatted(UUID.randomUUID());
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "requirement.txt",
                MediaType.TEXT_PLAIN_VALUE,
                template.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/from-template").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value(startsWith("RUN-")))
                .andExpect(jsonPath("$.contract.scenario").value("AMBIGUOUS"))
                .andExpect(jsonPath("$.status").value("PAUSED_FOR_CLARIFICATION"))
                .andExpect(jsonPath("$.pendingHitlCheckpoint.checkpoint").value("AMBIGUITY_CLARIFICATION"))
                .andExpect(jsonPath("$.pendingHitlCheckpoint.ambiguities.length()").value(2));

    }

    @Test
    void validatesAnUploadedTemplateBeforeStartingAndReportsMissingFields() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "incomplete.txt",
                MediaType.TEXT_PLAIN_VALUE,
                "TARGET_SERVICE: preview-test\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/validate-template").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.contract.runId").doesNotExist())
                .andExpect(jsonPath("$.warnings.length()").value(3))
                .andExpect(jsonPath("$.contract.targetService").value("preview-test"));
    }

    @Test
    void rejectsUnsupportedTemplateTypesWithAUsefulValidationError() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "requirements.csv",
                MediaType.TEXT_PLAIN_VALUE,
                "SCENARIO: GREENFIELD".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/validate-template").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("DOCX, PDF, or TXT")));
    }

    @Test
    void generatesAuditRunIdWhenContractOmitsIt() throws Exception {
        mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scenario": "GREENFIELD",
                                  "targetService": "id-test",
                                  "repoPath": "./target/agent-mode-test-workspace/no-input-run-id",
                                  "requirementSummary": "Generate an audit run ID.",
                                  "maxRetries": 0,
                                  "allowProvisionalDefaults": false,
                                  "requireHumanApprovalBefore": ["RELEASE_READINESS"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value(startsWith("RUN-")))
                .andExpect(jsonPath("$.contract.runId").doesNotExist())
                .andExpect(jsonPath("$.status").value("PAUSED_FOR_HUMAN_APPROVAL"));
    }

    @Test
    void createsRedirectsAndTracksShortLinks() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "longUrl": "https://example.com/integration-test",
                                  "customAlias": "integration-test",
                                  "ttlSeconds": 3600
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("integration-test"));

        mockMvc.perform(get("/s/integration-test"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/integration-test"));

        mockMvc.perform(get("/api/v1/links/integration-test/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clickCount").value(1));
    }
}

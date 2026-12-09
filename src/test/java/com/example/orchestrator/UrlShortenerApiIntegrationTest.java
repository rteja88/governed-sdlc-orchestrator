package com.example.orchestrator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.orchestrator.ai.SpringAiWorkerAdapter;
import com.example.orchestrator.analysis.DeterministicWorkspaceAnalyzer;
import com.example.orchestrator.governance.WorkspaceGovernanceManager;
import com.example.orchestrator.persistence.RunRecordRepository;
import com.example.orchestrator.service.GovernedDagService;
import com.example.orchestrator.service.ProjectArtifactPackager;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "orchestrator.run-real-maven-tests=false",
        "orchestrator.snapshot-root=./target/agent-mode-test-snapshots",
        "orchestrator.runs-dir=./target/agent-mode-test-runs",
        "spring.datasource.url=jdbc:h2:mem:orchestrator-tests;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "ORCHESTRATOR_VIEWER_USERNAME=test-viewer",
        "ORCHESTRATOR_VIEWER_PASSWORD=test-viewer-password",
        "ORCHESTRATOR_OPERATOR_USERNAME=test-operator",
        "ORCHESTRATOR_OPERATOR_PASSWORD=test-operator-password",
        "ORCHESTRATOR_APPROVER_USERNAME=test-approver",
        "ORCHESTRATOR_APPROVER_PASSWORD=test-approver-password"
})
@AutoConfigureMockMvc
class UrlShortenerApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RunRecordRepository runRecordRepository;

    @Autowired
    private SpringAiWorkerAdapter aiWorker;

    @Autowired
    private DeterministicWorkspaceAnalyzer workspaceAnalyzer;

    @Autowired
    private WorkspaceGovernanceManager workspaceManager;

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
                .andExpect(content().string(containsString("Sign in")))
                .andExpect(content().string(containsString("dag-graph")))
                .andExpect(content().string(containsString("run-validations")))
                .andExpect(content().string(containsString("download-project-button")));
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

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/from-template").file(file)
                        .with(httpBasic("test-operator", "test-operator-password")))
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

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/validate-template").file(file)
                        .with(httpBasic("test-operator", "test-operator-password")))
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

        mockMvc.perform(multipart("/api/v1/orchestrator/runs/validate-template").file(file)
                        .with(httpBasic("test-operator", "test-operator-password")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("DOCX, PDF, or TXT")));
    }

    @Test
    void generatesAuditRunIdWhenContractOmitsIt() throws Exception {
        mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .with(httpBasic("test-operator", "test-operator-password"))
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

        mockMvc.perform(get("/api/v1/links/integration-test/stats")
                        .with(httpBasic("test-viewer", "test-viewer-password")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clickCount").value(1));
    }

    @Test
    void protectsOrchestrationAndStatsButLeavesPublicLinkCreationAndRedirects() throws Exception {
        mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .with(httpBasic("test-viewer", "test-viewer-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/links/not-created/stats"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/s/not-created"))
                .andExpect(status().isNotFound());
    }

    @Test
    void restrictsApprovalToApproversAndRecordsTheAuthenticatedActor() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .with(httpBasic("test-operator", "test-operator-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scenario": "GREENFIELD",
                                  "targetService": "approval-test",
                                  "repoPath": "./target/agent-mode-test-workspace/approval-test",
                                  "requirementSummary": "Test authenticated approvals.",
                                  "maxRetries": 0,
                                  "allowProvisionalDefaults": false,
                                  "requireHumanApprovalBefore": ["RELEASE_READINESS"]
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String runId = new ObjectMapper().readTree(response).get("runId").asText();

        mockMvc.perform(post("/api/v1/orchestrator/runs/{runId}/hitl/approve", runId)
                        .with(httpBasic("test-viewer", "test-viewer-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"checkpoint\":\"RELEASE_READINESS\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/orchestrator/runs/{runId}/hitl/approve", runId)
                        .with(httpBasic("test-approver", "test-approver-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"checkpoint\":\"BREAKING_CHANGE_OR_SCHEMA\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/orchestrator/runs/{runId}/hitl/approve", runId)
                        .with(httpBasic("test-approver", "test-approver-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"checkpoint\":\"RELEASE_READINESS\"}"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"actor\":\"test-approver\"")));

        var archive = mockMvc.perform(get("/api/v1/orchestrator/runs/{runId}/project", runId)
                        .with(httpBasic("test-viewer", "test-viewer-password")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(header().string("Content-Disposition", containsString(runId + ".zip")))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        assertTrue(archive.length > 0);

        mockMvc.perform(get("/api/v1/orchestrator/reliability-metrics"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/orchestrator/reliability-metrics")
                        .with(httpBasic("test-viewer", "test-viewer-password")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRuns").isNumber())
                .andExpect(jsonPath("$.successfulRuns").isNumber())
                .andExpect(jsonPath("$.meanEndToEndLatencyMs").isNumber());
    }

    @Test
    void reloadsPersistedRunWhenTheServiceCacheIsEmpty() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orchestrator/runs/from-contract")
                        .with(httpBasic("test-operator", "test-operator-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scenario": "GREENFIELD",
                                  "targetService": "persistence-test",
                                  "repoPath": "./target/agent-mode-test-workspace/persistence-test",
                                  "requirementSummary": "Verify run persistence.",
                                  "maxRetries": 0,
                                  "allowProvisionalDefaults": false,
                                  "requireHumanApprovalBefore": ["RELEASE_READINESS"]
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String runId = new ObjectMapper().readTree(response).get("runId").asText();

        assertTrue(runRecordRepository.findById(runId).isPresent());
        GovernedDagService restartedService = new GovernedDagService(
                aiWorker,
                workspaceAnalyzer,
                workspaceManager,
                runRecordRepository,
                new ProjectArtifactPackager(),
                ".",
                "./workspace/generated",
                "./workspace/artifacts",
                "./target/restarted-service-snapshots",
                "./target/restarted-service-runs",
                false
        );
        assertEquals("persistence-test", restartedService.getRun(runId).contract.targetService());
    }
}

package com.example.orchestrator;

import com.example.orchestrator.ai.SpringAiWorkerAdapter;
import com.example.orchestrator.analysis.DeterministicWorkspaceAnalyzer;
import com.example.orchestrator.governance.WorkspaceGovernanceManager;
import com.example.orchestrator.intake.TemplateContractParser;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.RunState;
import com.example.orchestrator.model.ContractAndState.RunStatus;
import com.example.orchestrator.model.ContractAndState.Scenario;
import com.example.orchestrator.persistence.RunRecordRepository;
import com.example.orchestrator.service.GovernedDagService;
import com.example.orchestrator.service.ProjectArtifactPackager;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import static org.mockito.Mockito.mock;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.io.TempDir;

class OrchestratorScenariosTest {

    private GovernedDagService newService() {
        return newService(".");
    }

    private GovernedDagService newService(String workspaceRoot) {
        ChatModel dummyModel = (Prompt prompt) -> new ChatResponse(List.of());
        ChatClient.Builder builder = ChatClient.builder(dummyModel);
        SpringAiWorkerAdapter adapter = new SpringAiWorkerAdapter(builder, "");
        WorkspaceGovernanceManager gov = new WorkspaceGovernanceManager();
        return new GovernedDagService(adapter, new DeterministicWorkspaceAnalyzer(), gov,
                mock(RunRecordRepository.class), new ProjectArtifactPackager(),
                workspaceRoot, "target/test-generated", "target/test-artifacts",
                "./target/test-snapshots", "./target/test-runs", false);
    }

    private static void assertRunnableOutput(RunState run) throws IOException {
        Path project = Path.of(run.generatedProjectSourcePath);
        assertTrue(Files.isRegularFile(project.resolve("pom.xml")));
        assertTrue(Files.isRegularFile(project.resolve(".env.example")));
        assertTrue(Files.isRegularFile(project.resolve("README.md")));
        assertTrue(Files.isRegularFile(project.resolve("src/test/java/com/example/shortener/LinkApiIntegrationTest.java")));
        assertTrue(Files.isRegularFile(project.resolve("src/main/java/com/example/shortener/security/SecurityConfiguration.java")));
        assertTrue(Files.isRegularFile(Path.of(run.projectArchivePath)));
        assertTrue(Files.isRegularFile(Path.of(run.generatedProjectPath, "RUN_REPORT.json")));
        assertTrue(run.finalSummary.containsKey("validationResults"));
        try (ZipFile archive = new ZipFile(run.projectArchivePath)) {
            assertNotNull(archive.getEntry("project/pom.xml"));
            assertNotNull(archive.getEntry("RUN_REPORT.json"));
        }
    }

    @Test
    void planningUsesObservedWorkspaceInventoryInsteadOfFixedModuleNames(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java/example"));
        Files.createDirectories(workspace.resolve("src/test/java/example"));
        Files.writeString(workspace.resolve(".env"), "SAMPLE_SECRET=do-not-copy");
        Files.writeString(workspace.resolve("id_rsa"), "PRIVATE KEY PLACEHOLDER");
        Files.writeString(workspace.resolve("pom.xml"), "<project/>");
        Files.writeString(workspace.resolve("src/main/java/example/ExistingService.java"), "class ExistingService {}");
        Files.writeString(workspace.resolve("src/test/java/example/ExistingServiceTest.java"), "class ExistingServiceTest {}");

        RequirementContract contract = new RequirementContract(
                Scenario.BROWNFIELD,
                "existing-service",
                workspace.toString(),
                "Inspect the existing service before planning.",
                0,
                false,
                List.of("RELEASE_READINESS")
        );

        GovernedDagService dag = newService(workspace.toAbsolutePath().getParent().toString());
        RunState run = dag.startRun(contract);

        assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, run.status);
        assertEquals("deterministic_workspace_inventory", run.codebaseImpactMap.get("analysisMode"));
        assertEquals("Inventory evidence only; affected components are not inferred.",
                run.codebaseImpactMap.get("impactAssessment"));
        Map<?, ?> inventory = (Map<?, ?>) run.codebaseImpactMap.get("workspaceInventory");
        assertEquals("PROJECT_FOUND", inventory.get("workspaceState"));
        assertEquals(List.of("src/main/java/example/ExistingService.java",
                        "src/test/java/example/ExistingServiceTest.java"),
                inventory.get("sourceFiles"));
        assertEquals(List.of("src/test/java/example/ExistingServiceTest.java"), inventory.get("testFiles"));
        RunState completed = dag.approveAndResume(run.runId, "RELEASE_READINESS", Map.of(), "scenario-approver");
        assertEquals(RunStatus.COMPLETED, completed.status);
        assertRunnableOutput(completed);
        assertTrue(Files.isRegularFile(Path.of(completed.generatedProjectPath, "source-baseline", "pom.xml")));
        assertFalse(Files.exists(Path.of(completed.generatedProjectPath, "source-baseline", ".env")));
        assertFalse(Files.exists(Path.of(completed.generatedProjectPath, "source-baseline", "id_rsa")));
        assertTrue(Files.isRegularFile(workspace.resolve("pom.xml")));
    }

    @Test
    void parsesReadymadeDocxAndRunsGreenfieldHitl() throws Exception {
        TemplateContractParser parser = new TemplateContractParser();
        Path docxPath = Path.of("sample-templates/01-greenfield-url-shortener.docx");
        try (FileInputStream fis = new FileInputStream(docxPath.toFile())) {
            RequirementContract contract = parser.parse(fis, docxPath.getFileName().toString());
            GovernedDagService dag = newService();
            RunState paused = dag.startRun(contract);
            assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, paused.status);

            RunState completed = dag.approveAndResume(paused.runId, "RELEASE_READINESS", Map.of(), "scenario-approver");
            assertEquals(RunStatus.COMPLETED, completed.status);
            assertRunnableOutput(completed);
        }
    }

    @Test
    void parsesReadymadePdfAndCreatesAnIsolatedBrownfieldProject() throws Exception {
        TemplateContractParser parser = new TemplateContractParser();
        Path pdfPath = Path.of("sample-templates/02-brownfield-ttl-fix.pdf");
        try (FileInputStream fis = new FileInputStream(pdfPath.toFile())) {
            RequirementContract contract = parser.parse(fis, pdfPath.getFileName().toString());
            Path originalSource = Path.of(contract.repoPath(),
                    "src/main/java/com/example/shortener/service/UrlShortenerService.java");
            String originalSourceContent = Files.readString(originalSource);
            GovernedDagService dag = newService();
            RunState paused = dag.startRun(contract);
            assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, paused.status);

            RunState completed = dag.approveAndResume(paused.runId, "RELEASE_READINESS", Map.of(), "scenario-approver");
            assertEquals(RunStatus.COMPLETED, completed.status);
            assertRunnableOutput(completed);
            assertTrue(Files.isRegularFile(Path.of(completed.generatedProjectPath, "source-baseline", "pom.xml")));
            assertEquals(originalSourceContent, Files.readString(originalSource));
            assertEquals(originalSourceContent, Files.readString(Path.of(completed.generatedProjectPath,
                    "source-baseline", "src/main/java/com/example/shortener/service/UrlShortenerService.java")));
        }
    }

    @Test
    void parsesReadymadeAmbiguousDocxAndResumesAfterClarification() throws Exception {
        TemplateContractParser parser = new TemplateContractParser();
        Path docxPath = Path.of("sample-templates/03-ambiguous-usage-tracking.docx");
        try (FileInputStream fis = new FileInputStream(docxPath.toFile())) {
            RequirementContract contract = parser.parse(fis, docxPath.getFileName().toString());
            GovernedDagService dag = newService();
            RunState paused = dag.startRun(contract);
            assertEquals(RunStatus.PAUSED_FOR_CLARIFICATION, paused.status);
            assertFalse(paused.ambiguities.isEmpty());

            RunState releasePaused = dag.approveAndResume(
                    paused.runId,
                    "AMBIGUITY_CLARIFICATION",
                    Map.of(
                            "AMB-1", "Aggregate clickCount and lastAccessedAt",
                            "AMB-2", "Create a new short code unless customAlias is supplied"
                    ),
                    "scenario-approver"
            );
            assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, releasePaused.status);

            RunState completed = dag.approveAndResume(paused.runId, "RELEASE_READINESS", Map.of(), "scenario-approver");
            assertEquals(RunStatus.COMPLETED, completed.status);
            assertRunnableOutput(completed);
        }
    }
}

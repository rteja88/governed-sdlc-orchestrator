package com.example.orchestrator;

import com.example.orchestrator.ai.SpringAiWorkerAdapter;
import com.example.orchestrator.governance.WorkspaceGovernanceManager;
import com.example.orchestrator.intake.TemplateContractParser;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.RunState;
import com.example.orchestrator.model.ContractAndState.RunStatus;
import com.example.orchestrator.model.ContractAndState.Scenario;
import com.example.orchestrator.service.GovernedDagService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.io.FileInputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OrchestratorScenariosTest {

    private GovernedDagService newService() {
        ChatModel dummyModel = (Prompt prompt) -> new ChatResponse(List.of());
        ChatClient.Builder builder = ChatClient.builder(dummyModel);
        SpringAiWorkerAdapter adapter = new SpringAiWorkerAdapter(builder, "");
        WorkspaceGovernanceManager gov = new WorkspaceGovernanceManager();
        return new GovernedDagService(adapter, gov, "./target/test-snapshots", "./target/test-runs", false);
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

            RunState completed = dag.approveAndResume(contract.runId(), "RELEASE_READINESS", Map.of());
            assertEquals(RunStatus.COMPLETED, completed.status);
        }
    }

    @Test
    void parsesReadymadePdfAndRecoversBrownfieldViaBoundedRetry() throws Exception {
        TemplateContractParser parser = new TemplateContractParser();
        Path pdfPath = Path.of("sample-templates/02-brownfield-ttl-fix.pdf");
        try (FileInputStream fis = new FileInputStream(pdfPath.toFile())) {
            RequirementContract contract = parser.parse(fis, pdfPath.getFileName().toString());
            GovernedDagService dag = newService();
            RunState paused = dag.startRun(contract);
            assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, paused.status);

            RunState completed = dag.approveAndResume(contract.runId(), "RELEASE_READINESS", Map.of());
            assertEquals(RunStatus.COMPLETED, completed.status);
            assertTrue(completed.retries >= 1);
            assertTrue(completed.replanCount >= 1);
            assertNotNull(completed.mttrSeconds);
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
                    contract.runId(),
                    "AMBIGUITY_CLARIFICATION",
                    Map.of("AMB-1", "Aggregate clickCount and lastAccessedAt")
            );
            assertEquals(RunStatus.PAUSED_FOR_HUMAN_APPROVAL, releasePaused.status);

            RunState completed = dag.approveAndResume(contract.runId(), "RELEASE_READINESS", Map.of());
            assertEquals(RunStatus.COMPLETED, completed.status);
        }
    }
}

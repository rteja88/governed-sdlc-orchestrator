package com.example.orchestrator.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.*;

public class ContractAndState {

    public enum Scenario {
        GREENFIELD, BROWNFIELD, AMBIGUOUS
    }

    public enum RunStatus {
        RUNNING,
        PAUSED_FOR_CLARIFICATION,
        PAUSED_FOR_HUMAN_APPROVAL,
        REPLANNING,
        ROLLING_BACK,
        SAFE_STOPPED,
        COMPLETED,
        FAILED
    }

    public enum TaskStatus {
        PENDING, RUNNING, PASSED, FAILED, ROLLED_BACK
    }

    public record RequirementContract(
            @NotNull Scenario scenario,
            @NotBlank String targetService,
            @NotBlank String repoPath,
            @NotBlank String requirementSummary,
            @Min(0) int maxRetries,
            boolean allowProvisionalDefaults,
            List<String> requireHumanApprovalBefore
    ) {}

    public record AmbiguityItem(String id, String question, String defaultAssumption) {}

    public record GateRecord(
            Instant timestamp,
            String taskId,
            String gateName,
            String gateType,
            String verdict,
            String actor,
            String reason
    ) {}

    public record TaskNode(
            String id,
            String stage,
            List<String> dependsOn,
            String parallelGroup,
            TaskStatus status,
            int attempt,
            String upstreamHash,
            String lastMessage
    ) {}

    public static class RunState {
        public String runId;
        public Instant startedAt;
        public RequirementContract contract;
        public RunStatus status = RunStatus.RUNNING;
        public Map<String, Object> normalizedSpec = new LinkedHashMap<>();
        public List<AmbiguityItem> ambiguities = new ArrayList<>();
        public Map<String, String> clarifications = new LinkedHashMap<>();
        public List<String> assumptions = new ArrayList<>();
        public Map<String, Object> codebaseImpactMap = new LinkedHashMap<>();
        public List<TaskNode> taskGraph = new ArrayList<>();
        public List<String> artifactsTouched = new ArrayList<>();
        public String generatedProjectPath;
        public String generatedProjectSourcePath;
        public String projectArchivePath;
        public List<GateRecord> gateLedger = new ArrayList<>();
        public List<Map<String, Object>> decisionLineage = new ArrayList<>();
        public List<Map<String, Object>> validationResults = new ArrayList<>();
        public List<String> risks = new ArrayList<>();
        public List<String> tradeoffs = new ArrayList<>();
        public List<String> limitations = new ArrayList<>();
        public Map<String, Object> pendingHitlCheckpoint;
        public Set<String> approvedCheckpoints = new HashSet<>();
        public String snapshotPath;
        public int retries = 0;
        public int rollbacks = 0;
        public int replanCount = 0;
        public Instant failureStartedAt;
        public Double mttrSeconds;
        public long endToEndLatencyMs = 0;
        public Map<String, Object> finalSummary = new LinkedHashMap<>();
        public List<String> validationWarnings = new ArrayList<>();
        public String lastRetryFeedback;
    }
}

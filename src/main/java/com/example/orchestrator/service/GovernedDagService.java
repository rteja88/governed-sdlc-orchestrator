package com.example.orchestrator.service;

import com.example.orchestrator.ai.SpringAiWorkerAdapter;
import com.example.orchestrator.analysis.DeterministicWorkspaceAnalyzer;
import com.example.orchestrator.governance.WorkspaceGovernanceManager;
import com.example.orchestrator.model.ContractAndState.*;
import com.example.orchestrator.persistence.RunRecord;
import com.example.orchestrator.persistence.RunRecordRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class GovernedDagService {

    public record ReliabilityMetrics(
            long totalRuns,
            long terminalRuns,
            long successfulRuns,
            Double successRate,
            long runsWithRetries,
            Double retryFrequency,
            long totalRetries,
            long runsWithRollbacks,
            Double rollbackFrequency,
            long totalRollbacks,
            Double meanMttrSeconds,
            Double meanEndToEndLatencyMs
    ) {}

    private final SpringAiWorkerAdapter aiWorker;
    private final DeterministicWorkspaceAnalyzer workspaceAnalyzer;
    private final WorkspaceGovernanceManager workspaceManager;
    private final RunRecordRepository runRecordRepository;
    private final ProjectArtifactPackager artifactPackager;
    private final Path workspaceRoot;
    private final Path artifactsRoot;
    private final String snapshotRoot;
    private final Path runsDir;
    private final boolean runRealMavenTests;
    private final ObjectMapper objectMapper;
    private final Map<String, RunState> runs = new ConcurrentHashMap<>();

    public GovernedDagService(
            SpringAiWorkerAdapter aiWorker,
            DeterministicWorkspaceAnalyzer workspaceAnalyzer,
            WorkspaceGovernanceManager workspaceManager,
            RunRecordRepository runRecordRepository,
            ProjectArtifactPackager artifactPackager,
            @Value("${orchestrator.workspace-root:.}") String workspaceRoot,
            @Value("${orchestrator.artifacts-root:./workspace/artifacts}") String artifactsRoot,
            @Value("${orchestrator.snapshot-root:./.snapshots}") String snapshotRoot,
            @Value("${orchestrator.runs-dir:./runs}") String runsDir,
            @Value("${orchestrator.run-real-maven-tests:true}") boolean runRealMavenTests
    ) {
        this.aiWorker = aiWorker;
        this.workspaceAnalyzer = workspaceAnalyzer;
        this.workspaceManager = workspaceManager;
        this.runRecordRepository = runRecordRepository;
        this.artifactPackager = artifactPackager;
        this.workspaceRoot = Paths.get(workspaceRoot).toAbsolutePath().normalize();
        this.artifactsRoot = this.workspaceRoot.resolve(Paths.get(artifactsRoot).normalize()).normalize();
        this.workspaceManager.resolveWithinRoot(this.workspaceRoot.toString(), this.artifactsRoot.toString());
        this.snapshotRoot = snapshotRoot;
        this.runsDir = Paths.get(runsDir);
        this.runRealMavenTests = runRealMavenTests;
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .enable(SerializationFeature.INDENT_OUTPUT);
    }

    public RunState startRun(RequirementContract contract) {
        return startRun(contract, List.of());
    }

    public RunState startRun(RequirementContract contract, List<String> validationWarnings) {
        String runId = "RUN-" + UUID.randomUUID().toString().substring(0, 8);
        RunState state = new RunState();
        state.runId = runId;
        state.startedAt = Instant.now();
        state.contract = contract;
        state.validationWarnings = new ArrayList<>(validationWarnings);
        state.taskGraph = defaultDag();
        Path outputPath = workspaceManager.resolveWithinRoot(workspaceRoot.toString(), contract.repoPath());
        if (outputPath.equals(workspaceRoot)) {
            throw new SecurityException("REPO_PATH must be a child directory of the configured workspace root.");
        }
        state.generatedProjectPath = outputPath.toString();
        state.generatedProjectSourcePath = outputPath.toString();
        runs.put(state.runId, state);
        persistRun(state);
        return executeDag(state);
    }

    public RunState getRun(String runId) {
        RunState state = runs.get(runId);
        if (state == null) {
            RunRecord record = runRecordRepository.findById(runId)
                    .orElseThrow(() -> new NoSuchElementException("Run not found: " + runId));
            try {
                state = objectMapper.readValue(record.getStateJson(), RunState.class);
            } catch (IOException ex) {
                throw new IllegalStateException("Could not deserialize persisted run: " + runId, ex);
            }
            runs.put(runId, state);
        }
        return state;
    }

    public Path getProjectArchivePath(String runId) {
        RunState state = getRun(runId);
        if (state.status != RunStatus.COMPLETED || state.projectArchivePath == null) {
            throw new NoSuchElementException("The runnable project archive is not available for run: " + runId);
        }
        Path archive = Paths.get(state.projectArchivePath).toAbsolutePath().normalize();
        if (!archive.startsWith(artifactsRoot)) {
            throw new SecurityException("Project archive path is outside the configured artifacts directory.");
        }
        if (!Files.isRegularFile(archive)) {
            throw new NoSuchElementException("The runnable project archive is missing for run: " + runId);
        }
        return archive;
    }

    public ReliabilityMetrics getReliabilityMetrics() {
        List<RunRecord> records = runRecordRepository.findAll();
        long terminalRuns = 0;
        long successfulRuns = 0;
        long runsWithRetries = 0;
        long runsWithRollbacks = 0;
        long totalRetries = 0;
        long totalRollbacks = 0;
        long recoveredRuns = 0;
        double totalMttrSeconds = 0;
        double totalLatencyMs = 0;

        for (RunRecord record : records) {
            RunState state;
            try {
                state = objectMapper.readValue(record.getStateJson(), RunState.class);
            } catch (IOException ex) {
                throw new IllegalStateException("Could not read run metrics for " + record.getRunId(), ex);
            }
            if (state.retries > 0) runsWithRetries++;
            if (state.rollbacks > 0) runsWithRollbacks++;
            totalRetries += state.retries;
            totalRollbacks += state.rollbacks;
            if (state.mttrSeconds != null) {
                recoveredRuns++;
                totalMttrSeconds += state.mttrSeconds;
            }
            if (state.status == RunStatus.COMPLETED
                    || state.status == RunStatus.FAILED
                    || state.status == RunStatus.SAFE_STOPPED) {
                terminalRuns++;
                if (state.status == RunStatus.COMPLETED) successfulRuns++;
                totalLatencyMs += state.endToEndLatencyMs;
            }
        }

        return new ReliabilityMetrics(
                records.size(),
                terminalRuns,
                successfulRuns,
                ratio(successfulRuns, terminalRuns),
                runsWithRetries,
                ratio(runsWithRetries, records.size()),
                totalRetries,
                runsWithRollbacks,
                ratio(runsWithRollbacks, records.size()),
                totalRollbacks,
                recoveredRuns == 0 ? null : totalMttrSeconds / recoveredRuns,
                terminalRuns == 0 ? null : totalLatencyMs / terminalRuns
        );
    }

    private static Double ratio(long numerator, long denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }

    public RunState approveAndResume(
            String runId,
            String checkpoint,
            Map<String, String> clarifications,
            String actor
    ) {
        RunState state = getRun(runId);
        requirePendingCheckpoint(state, checkpoint);
        if (clarifications != null && !clarifications.isEmpty()) {
            state.clarifications.putAll(clarifications);
        }
        if ("AMBIGUITY_CLARIFICATION".equalsIgnoreCase(checkpoint)) {
            List<String> unanswered = state.ambiguities.stream()
                    .map(AmbiguityItem::id)
                    .filter(id -> !state.clarifications.containsKey(id)
                            || state.clarifications.get(id).isBlank())
                    .toList();
            if (!unanswered.isEmpty()) {
                throw new IllegalArgumentException("Clarifications are required for: " + String.join(", ", unanswered));
            }
            state.contract = new RequirementContract(
                    state.contract.scenario(),
                    state.contract.targetService(),
                    state.contract.repoPath(),
                    state.contract.requirementSummary(),
                    state.contract.maxRetries(),
                    state.contract.allowProvisionalDefaults(),
                    state.contract.requireHumanApprovalBefore()
            );
            TaskNode t1 = findTask(state, "T1_REQ");
            if (t1 != null) {
                updateTask(state, "T1_REQ", TaskStatus.PENDING, t1.attempt(), null, "Resumed after clarification");
            }
        } else {
            state.approvedCheckpoints.add(checkpoint.toUpperCase(Locale.ROOT));
        }
        state.gateLedger.add(new GateRecord(
                Instant.now(),
                state.pendingHitlCheckpoint != null ? String.valueOf(state.pendingHitlCheckpoint.get("taskId")) : "HITL",
                checkpoint,
                "HITL",
                "APPROVED",
                actor,
                "Approved via control-plane API."
        ));
        state.decisionLineage.add(Map.of(
                "timestamp", Instant.now().toString(),
                "event", "HUMAN_APPROVAL",
                "checkpoint", checkpoint,
                "actor", actor,
                "clarifications", state.clarifications
        ));
        state.pendingHitlCheckpoint = null;
        state.status = RunStatus.RUNNING;
        return executeDag(state);
    }

    public RunState rejectAndSafeStop(String runId, String checkpoint, String reason, String actor) {
        RunState state = getRun(runId);
        requirePendingCheckpoint(state, checkpoint);
        state.status = RunStatus.SAFE_STOPPED;
        state.pendingHitlCheckpoint = null;
        state.gateLedger.add(new GateRecord(
                Instant.now(),
                "HITL_GATE",
                checkpoint,
                "HITL",
                "REJECTED",
                actor,
                reason == null ? "Rejected by human operator; safe-stopped." : reason
        ));
        state.decisionLineage.add(Map.of(
                "timestamp", Instant.now().toString(),
                "event", "HUMAN_REJECTION",
                "checkpoint", checkpoint,
                "actor", actor,
                "reason", reason == null ? "Rejected by human reviewer." : reason
        ));
        persistRun(state);
        return state;
    }

    private static void requirePendingCheckpoint(RunState state, String checkpoint) {
        if (state.pendingHitlCheckpoint == null
                || !checkpoint.equalsIgnoreCase(String.valueOf(state.pendingHitlCheckpoint.get("checkpoint")))) {
            throw new IllegalArgumentException("The requested checkpoint is not pending for this run.");
        }
    }

    private List<TaskNode> defaultDag() {
        return new ArrayList<>(List.of(
                new TaskNode("T1_REQ", "requirements", List.of(), null, TaskStatus.PENDING, 0, null, ""),
                new TaskNode("T2_PLAN", "planning", List.of("T1_REQ"), null, TaskStatus.PENDING, 0, null, ""),
                new TaskNode("T3_ARCH_IMPL", "implementation", List.of("T2_PLAN"), null, TaskStatus.PENDING, 0, null, ""),
                new TaskNode("T4_TESTS", "tests", List.of("T3_ARCH_IMPL"), "verify", TaskStatus.PENDING, 0, null, ""),
                new TaskNode("T5_DOCS_RISK", "docs_risk", List.of("T3_ARCH_IMPL"), "verify", TaskStatus.PENDING, 0, null, ""),
                new TaskNode("T6_RELEASE", "release", List.of("T4_TESTS", "T5_DOCS_RISK"), null, TaskStatus.PENDING, 0, null, "")
        ));
    }

    private TaskNode findTask(RunState state, String id) {
        return state.taskGraph.stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
    }

    private void updateTask(RunState state, String id, TaskStatus status, int attempt, String hash, String msg) {
        for (int i = 0; i < state.taskGraph.size(); i++) {
            TaskNode n = state.taskGraph.get(i);
            if (n.id().equals(id)) {
                state.taskGraph.set(i, new TaskNode(n.id(), n.stage(), n.dependsOn(), n.parallelGroup(), status, attempt, hash, msg));
                return;
            }
        }
    }

    private RunState executeDag(RunState state) {
        if (state.startedAt == null) {
            state.startedAt = Instant.now();
        }
        state.status = RunStatus.RUNNING;

        try {
            while (true) {
                List<TaskNode> ready = state.taskGraph.stream()
                        .filter(n -> n.status() == TaskStatus.PENDING)
                        .filter(n -> n.dependsOn().stream().allMatch(depId -> {
                            TaskNode dep = findTask(state, depId);
                            return dep != null && dep.status() == TaskStatus.PASSED;
                        }))
                        .toList();

                if (ready.isEmpty()) {
                    if (state.taskGraph.stream().allMatch(n -> n.status() == TaskStatus.PASSED)) {
                        state.status = RunStatus.COMPLETED;
                    }
                    break;
                }

                for (TaskNode task : ready) {
                    String requiredGate = switch (task.id()) {
                        case "T3_ARCH_IMPL" -> "BREAKING_CHANGE_OR_SCHEMA";
                        case "T6_RELEASE" -> "RELEASE_READINESS";
                        default -> null;
                    };
                    if (requiredGate != null
                            && state.contract.requireHumanApprovalBefore().contains(requiredGate)
                            && !state.approvedCheckpoints.contains(requiredGate)) {
                        state.status = RunStatus.PAUSED_FOR_HUMAN_APPROVAL;
                        state.pendingHitlCheckpoint = Map.of(
                                "taskId", task.id(),
                                "checkpoint", requiredGate,
                                "message", "Human approval required before " + task.id()
                        );
                        state.gateLedger.add(new GateRecord(
                                Instant.now(), task.id(), requiredGate, "HITL", "HELD_HITL", "POLICY_ENGINE",
                                "Paused at HITL checkpoint: " + requiredGate
                        ));
                        updateEndToEndLatency(state);
                        persistRun(state);
                        return state;
                    }
                }

                if (ready.stream().anyMatch(t -> "T3_ARCH_IMPL".equals(t.id())) && state.snapshotPath == null) {
                    Path generatedRoot = Paths.get(state.generatedProjectPath).toAbsolutePath().normalize();
                    Files.createDirectories(generatedRoot);
                    state.snapshotPath = workspaceManager.createSnapshot(snapshotRoot, state.runId, generatedRoot.toString());
                    persistRun(state);
                }

                ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, ready.size()));
                List<Future<TaskResult>> futures = new ArrayList<>();
                for (TaskNode t : ready) {
                    int nextAttempt = t.attempt() + 1;
                    updateTask(state, t.id(), TaskStatus.RUNNING, nextAttempt, t.upstreamHash(), "Running");
                    futures.add(pool.submit(() -> runTaskWorker(state, t.id(), nextAttempt)));
                }
                pool.shutdown();

                List<TaskResult> results = new ArrayList<>();
                for (Future<TaskResult> f : futures) {
                    results.add(f.get());
                }

                for (TaskResult res : results) {
                    if (res.ok()) {
                        String hash = res.hash() != null ? res.hash() :
                                (findTask(state, "T3_ARCH_IMPL") != null ? findTask(state, "T3_ARCH_IMPL").upstreamHash() : null);
                        updateTask(state, res.taskId(), TaskStatus.PASSED, res.attempt(), hash, res.message());
                        state.gateLedger.add(new GateRecord(
                                Instant.now(), res.taskId(), "EXIT_" + res.taskId(), "EXIT", "PASSED", "SYSTEM", res.message()
                        ));
                        state.decisionLineage.add(Map.of(
                                "timestamp", Instant.now().toString(),
                                "taskId", res.taskId(),
                                "attempt", res.attempt(),
                                "outcome", "PASSED",
                                "detail", res.message()
                        ));

                        if ("T4_TESTS".equals(res.taskId()) && state.failureStartedAt != null) {
                            state.mttrSeconds = Duration.between(state.failureStartedAt, Instant.now()).toMillis() / 1000.0;
                            state.failureStartedAt = null;
                        }

                        if ("T3_ARCH_IMPL".equals(res.taskId()) && res.attempt() > 1) {
                            triggerReplan(state, res.taskId(), hash);
                        }
                        if ("T3_ARCH_IMPL".equals(res.taskId())) {
                            state.lastRetryFeedback = null;
                        }
                    } else {
                        updateTask(state, res.taskId(), TaskStatus.FAILED, res.attempt(), null, res.message());
                        state.gateLedger.add(new GateRecord(
                                Instant.now(), res.taskId(), "EXIT_" + res.taskId(), "EXIT", "FAILED", "SYSTEM", res.message()
                        ));

                        if ("T1_REQ".equals(res.taskId()) && !state.ambiguities.isEmpty()) {
                            state.status = RunStatus.PAUSED_FOR_CLARIFICATION;
                            state.pendingHitlCheckpoint = Map.of(
                                    "taskId", "T1_REQ",
                                    "checkpoint", "AMBIGUITY_CLARIFICATION",
                                    "ambiguities", state.ambiguities
                            );
                            updateEndToEndLatency(state);
                            persistRun(state);
                            return state;
                        }

                        String retryId = "T4_TESTS".equals(res.taskId()) ? "T3_ARCH_IMPL" : res.taskId();
                        TaskNode retryNode = findTask(state, retryId);
                        int currentAttempts = retryNode != null ? retryNode.attempt() : res.attempt();

                        if (currentAttempts <= state.contract.maxRetries()) {
                            state.retries++;
                            state.lastRetryFeedback = res.message();
                            if (state.failureStartedAt == null) {
                                state.failureStartedAt = Instant.now();
                            }
                            updateTask(state, retryId, TaskStatus.PENDING, currentAttempts, null, "Queued for bounded retry");
                            if (!retryId.equals(res.taskId())) {
                                updateTask(state, res.taskId(), TaskStatus.PENDING, 0, null, "Reset downstream of retry");
                            }
                            state.decisionLineage.add(Map.of(
                                    "timestamp", Instant.now().toString(),
                                    "event", "BOUNDED_RETRY",
                                    "failedTask", res.taskId(),
                                    "retryTarget", retryId,
                                    "reason", res.message()
                            ));
                        } else {
                            state.status = RunStatus.ROLLING_BACK;
                            workspaceManager.restoreSnapshot(state.snapshotPath, state.generatedProjectPath);
                            state.rollbacks++;
                            updateTask(state, res.taskId(), TaskStatus.ROLLED_BACK, currentAttempts, null, "Rolled back after max retries");
                            state.status = RunStatus.FAILED;
                            updateEndToEndLatency(state);
                            persistRun(state);
                            return state;
                        }
                    }
                }
            }
            if (state.status == RunStatus.COMPLETED) {
                finalizeRelease(state);
            }
        } catch (SecurityException se) {
            state.status = RunStatus.SAFE_STOPPED;
            state.gateLedger.add(new GateRecord(
                    Instant.now(), "POLICY_GUARD", "WORKSPACE_BOUNDARY", "POLICY", "REJECTED", "POLICY_ENGINE", se.getMessage()
            ));
        } catch (Exception ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof SecurityException securityException) {
                state.status = RunStatus.SAFE_STOPPED;
                state.gateLedger.add(new GateRecord(
                        Instant.now(), "POLICY_GUARD", "WORKSPACE_BOUNDARY", "POLICY", "REJECTED",
                        "POLICY_ENGINE", securityException.getMessage()
                ));
            } else {
                state.status = RunStatus.FAILED;
                String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                state.decisionLineage.add(Map.of("timestamp", Instant.now().toString(), "error", message));
            }
        }

        updateEndToEndLatency(state);
        persistRun(state);
        return state;
    }

    private static void updateEndToEndLatency(RunState state) {
        state.endToEndLatencyMs = Duration.between(state.startedAt, Instant.now()).toMillis();
    }

    private void triggerReplan(RunState state, String changedTaskId, String newHash) {
        state.status = RunStatus.REPLANNING;
        state.replanCount++;
        List<String> invalidated = new ArrayList<>();
        for (TaskNode n : state.taskGraph) {
            if (n.dependsOn().contains(changedTaskId) || n.dependsOn().stream().anyMatch(invalidated::contains)) {
                updateTask(state, n.id(), TaskStatus.PENDING, 0, null, "Invalidated due to upstream re-plan");
                invalidated.add(n.id());
            }
        }
        state.decisionLineage.add(Map.of(
                "timestamp", Instant.now().toString(),
                "event", "DYNAMIC_REPLAN",
                "triggerTask", changedTaskId,
                "newHash", newHash == null ? "" : newHash,
                "invalidated", invalidated
        ));
        state.status = RunStatus.RUNNING;
    }

    private record TaskResult(String taskId, int attempt, boolean ok, String hash, String message) {}

    private TaskResult runTaskWorker(RunState state, String taskId, int attempt) {
        try {
            return switch (taskId) {
                case "T1_REQ" -> {
                    var out = aiWorker.analyzeRequirements(state.contract, state.clarifications);
                    state.normalizedSpec = out.normalizedSpec();
                    state.ambiguities = out.ambiguities();
                    state.assumptions = out.assumptions();
                    if (!state.ambiguities.isEmpty() && !state.contract.allowProvisionalDefaults()) {
                        yield new TaskResult(taskId, attempt, false, null, "Ambiguities require clarification.");
                    }
                    yield new TaskResult(taskId, attempt, true, WorkspaceGovernanceManager.sha256Short(state.normalizedSpec.toString()), "Requirements normalized.");
                }
                case "T2_PLAN" -> {
                    Map<String, Object> inventory = workspaceAnalyzer.analyze(state.contract.repoPath());
                    if (state.contract.scenario() == Scenario.BROWNFIELD
                            && !Boolean.TRUE.equals(inventory.get("projectDetected"))) {
                        yield new TaskResult(taskId, attempt, false, null,
                                "Brownfield analysis found no supported build manifest in the supplied repository.");
                    }
                    state.codebaseImpactMap = Map.of(
                            "scenario", state.contract.scenario().name(),
                            "targetService", state.contract.targetService(),
                            "requirementSummary", state.contract.requirementSummary(),
                            "analysisMode", "deterministic_workspace_inventory",
                            "impactAssessment", "Inventory evidence only; affected components are not inferred.",
                            "workspaceInventory", inventory
                    );
                    yield new TaskResult(taskId, attempt, true,
                            WorkspaceGovernanceManager.sha256Short(state.codebaseImpactMap.toString()),
                            "Deterministic workspace inventory captured.");
                }
                case "T3_ARCH_IMPL" -> {
                    var bundle = aiWorker.generateSpringBootShortenerArtifacts(
                            state.contract, state.normalizedSpec, attempt, state.lastRetryFeedback);
                    Path obsoleteSecurityConfiguration = workspaceManager.resolveSafePath(
                            state.generatedProjectSourcePath,
                            "src/main/java/com/example/shortener/security/SecurityConfiguration.java"
                    );
                    Files.deleteIfExists(obsoleteSecurityConfiguration);
                    List<String> written = new ArrayList<>();
                    for (Map.Entry<String, String> entry : bundle.files().entrySet()) {
                        Path target = workspaceManager.resolveSafePath(state.generatedProjectSourcePath, entry.getKey());
                        Files.writeString(target, entry.getValue());
                        written.add(target.toString());
                    }
                    state.artifactsTouched = written;
                    yield new TaskResult(taskId, attempt, true, WorkspaceGovernanceManager.sha256Short(bundle.files().toString()), bundle.rationale());
                }
                case "T4_TESTS" -> {
                    Path projectRoot = Paths.get(state.generatedProjectSourcePath).toAbsolutePath().normalize();
                    Path logPath = Paths.get(state.generatedProjectPath, "maven-verify.log");
                    if (runRealMavenTests) {
                        ProcessBuilder pb = new ProcessBuilder(mavenTestCommand());
                        pb.directory(projectRoot.toFile());
                        pb.redirectErrorStream(true);
                        pb.redirectOutput(logPath.toFile());
                        Process proc = pb.start();
                        boolean finished = proc.waitFor(300, TimeUnit.SECONDS);
                        if (!finished) {
                            proc.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
                            proc.destroyForcibly();
                            proc.waitFor();
                            String output = Files.exists(logPath) ? Files.readString(logPath) : "No Maven output captured.";
                            recordValidation(state, "generated_project_maven_verify", "FAIL",
                                    "Maven verification timed out after 300 seconds.");
                            yield new TaskResult(taskId, attempt, false, null,
                                    "Generated project Maven verification timed out after 300s: " + tail(output, 4000));
                        }
                        if (proc.exitValue() != 0) {
                            String output = Files.exists(logPath) ? Files.readString(logPath) : "No Maven output captured.";
                            String details = output.length() > 4000 ? output.substring(output.length() - 4000) : output;
                            recordValidation(state, "generated_project_maven_verify", "FAIL",
                                    "Maven verification exited with code " + proc.exitValue() + ".");
                            yield new TaskResult(
                                    taskId,
                                    attempt,
                                    false,
                                    null,
                                    "Generated project Maven verification failed with exit code " + proc.exitValue() + ": " + details.strip()
                            );
                        }
                        recordValidation(state, "generated_project_maven_verify", "PASS",
                                "Generated Spring Boot project passed Maven verify.");
                        yield new TaskResult(taskId, attempt, true, null,
                                "Generated Spring Boot project passed Maven verify.");
                    } else {
                        Path serviceFile = workspaceManager.resolveSafePath(projectRoot.toString(),
                                "src/main/java/com/example/shortener/service/LinkService.java");
                        String content = Files.readString(serviceFile);
                        boolean ttlEnabled = Boolean.TRUE.equals(state.normalizedSpec.get("ttlExpiration"));
                        if (ttlEnabled && content.contains("entity.expiresAt.isBefore(now)")) {
                            recordValidation(state, "generated_project_static_verify", "FAIL",
                                    "TTL expiry comparison does not reject the exact expiry instant.");
                            yield new TaskResult(taskId, attempt, false, null, "Boundary defect: expired link check uses isBefore(now).");
                        }
                        recordValidation(state, "generated_project_static_verify", "PASS",
                                "Generated project source structure and expiry boundary passed static checks.");
                        yield new TaskResult(taskId, attempt, true, null, "Generated project static verification passed.");
                    }
                }
                case "T5_DOCS_RISK" -> {
                    Path projectRoot = Paths.get(state.generatedProjectSourcePath).toAbsolutePath().normalize();
                    Path serviceFile = workspaceManager.resolveSafePath(projectRoot.toString(),
                            "src/main/java/com/example/shortener/service/LinkService.java");
                    String content = Files.readString(serviceFile);
                    if (!content.contains("Set.of(\"http\", \"https\")")) {
                        recordValidation(state, "security_allowlist", "FAIL", "Generated service is missing the http/https scheme allowlist.");
                        yield new TaskResult(taskId, attempt, false, null, "Security guardrail failed: missing http/https allowlist.");
                    }
                    Path securityFile = workspaceManager.resolveSafePath(projectRoot.toString(),
                            "src/main/java/com/example/shortener/security/SecurityConfiguration.java");
                    if (Files.exists(securityFile)) {
                        recordValidation(state, "public_api_access", "FAIL",
                                "Generated application still contains an authentication configuration.");
                        yield new TaskResult(taskId, attempt, false, null,
                                "Generated application authentication configuration must be removed.");
                    }
                    Path projectPom = workspaceManager.resolveSafePath(projectRoot.toString(), "pom.xml");
                    if (Files.readString(projectPom).contains("spring-boot-starter-security")) {
                        recordValidation(state, "public_api_access", "FAIL",
                                "Generated application still includes the Spring Security starter.");
                        yield new TaskResult(taskId, attempt, false, null,
                                "Generated application must not include Spring Security.");
                    }
                    Path testPath = workspaceManager.resolveSafePath(projectRoot.toString(),
                            "src/test/java/com/example/shortener/LinkApiIntegrationTest.java");
                    if (!Files.isRegularFile(testPath)) {
                        recordValidation(state, "generated_integration_test_presence", "FAIL",
                                "Generated project integration test file is missing.");
                        yield new TaskResult(taskId, attempt, false, null, "Generated project integration test file is missing.");
                    }
                    state.risks = new ArrayList<>(List.of(
                            "Generated code requires human review before deployment.",
                            "The bundled project uses in-memory H2 by default; PostgreSQL is available through the production profile.",
                            "Maven verification runs generated build and test code in the orchestrator process; production should use a constrained ephemeral build worker.",
                            "The prototype has no application authentication; do not expose it to untrusted networks."
                    ));
                    state.tradeoffs = new ArrayList<>(List.of(
                            "A deterministic template guarantees a complete runnable output when no AI provider is configured.",
                            "Brownfield output is written to the supplied REPO_PATH; rollback snapshots preserve the pre-run state."
                    ));
                    state.limitations = new ArrayList<>(List.of(
                            "Requirement interpretation and impact mapping are evidence-based but not a substitute for domain-owner review.",
                            "The generated project is a starter service, not a production deployment configuration.",
                            "Release archives omit common local credential and private-key file patterns; this is not a general secret scanner."
                    ));
                    Path reportPath = workspaceManager.resolveSafePath(projectRoot.toString(), "ENGINEERING_REPORT.md");
                    Files.writeString(reportPath, buildEngineeringReport(state));
                    if (state.contract.scenario() == Scenario.BROWNFIELD) {
                        Path impactPath = workspaceManager.resolveSafePath(state.generatedProjectPath, "BROWNFIELD_IMPACT.json");
                        objectMapper.writeValue(impactPath.toFile(), state.codebaseImpactMap);
                        state.artifactsTouched.add(impactPath.toString());
                    }
                    state.artifactsTouched.add(reportPath.toString());
                    recordValidation(state, "security_allowlist", "PASS", "Only http and https URL schemes are accepted.");
                    recordValidation(state, "public_api_access", "PASS",
                            "Application endpoints are available without authentication.");
                    recordValidation(state, "generated_integration_test_presence", "PASS",
                            "Generated API integration tests are included.");
                    yield new TaskResult(taskId, attempt, true, null, "Documentation, risk, and safety checks passed.");
                }
                case "T6_RELEASE" -> {
                    yield new TaskResult(taskId, attempt, true, null, "Release readiness gate passed.");
                }
                default -> new TaskResult(taskId, attempt, false, null, "Unknown task: " + taskId);
            };
        } catch (SecurityException se) {
            throw se;
        } catch (Exception e) {
            return new TaskResult(taskId, attempt, false, null, "Task error: " + e.getMessage());
        }
    }

    private void finalizeRelease(RunState state) throws IOException {
        updateEndToEndLatency(state);
        state.projectArchivePath = artifactsRoot.resolve(state.runId + ".zip").toString();
        Path summaryPath = Paths.get(state.generatedProjectPath, "RUN_REPORT.json");
        Path markdownPath = Paths.get(state.generatedProjectPath, "RUN_REPORT.md");
        state.artifactsTouched.add(summaryPath.toString());
        state.artifactsTouched.add(markdownPath.toString());
        state.artifactsTouched.add(state.projectArchivePath);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("runId", state.runId);
        summary.put("status", state.status.name());
        summary.put("scenario", state.contract.scenario().name());
        summary.put("normalizedSpec", state.normalizedSpec);
        summary.put("assumptions", state.assumptions);
        summary.put("clarifications", state.clarifications);
        summary.put("codebaseImpact", state.codebaseImpactMap);
        summary.put("validationResults", state.validationResults);
        summary.put("taskGraph", state.taskGraph);
        summary.put("gateLedger", state.gateLedger);
        summary.put("decisionLineage", state.decisionLineage);
        summary.put("artifacts", List.copyOf(state.artifactsTouched));
        summary.put("generatedProjectPath", state.generatedProjectPath);
        summary.put("projectArchivePath", state.projectArchivePath);
        summary.put("projectDownloadEndpoint", "/api/v1/orchestrator/runs/" + state.runId + "/project");
        summary.put("retries", state.retries);
        summary.put("rollbacks", state.rollbacks);
        summary.put("replanCount", state.replanCount);
        summary.put("mttrSeconds", state.mttrSeconds);
        summary.put("latencyMs", state.endToEndLatencyMs);
        summary.put("risks", state.risks);
        summary.put("tradeoffs", state.tradeoffs);
        summary.put("limitations", state.limitations);
        summary.put("validationWarnings", state.validationWarnings);
        state.finalSummary = summary;
        objectMapper.writeValue(summaryPath.toFile(), summary);
        Files.writeString(markdownPath, buildRunReport(state));
        artifactPackager.createZip(Paths.get(state.generatedProjectPath), Paths.get(state.projectArchivePath));
    }

    private static List<String> mavenTestCommand() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (osName.startsWith("windows")) {
            String commandInterpreter = System.getenv().getOrDefault("ComSpec", "cmd.exe");
            return List.of(commandInterpreter, "/c", "mvn.cmd", "-B", "verify");
        }
        return List.of("mvn", "-B", "verify");
    }

    private static String tail(String value, int maxLength) {
        return value.length() <= maxLength ? value.strip() : value.substring(value.length() - maxLength).strip();
    }

    private static void recordValidation(RunState state, String check, String result, String details) {
        synchronized (state.validationResults) {
            state.validationResults.add(Map.of(
                    "timestamp", Instant.now().toString(),
                    "check", check,
                    "result", result,
                    "details", details
            ));
        }
    }

    private String buildEngineeringReport(RunState state) throws IOException {
        return "# Engineering Report\n\n"
                + "- Scenario: " + state.contract.scenario() + "\n"
                + "- Target: " + state.contract.targetService() + "\n"
                + "- Requirement: " + state.contract.requirementSummary() + "\n"
                + "- Normalized requirement: `" + objectMapper.writeValueAsString(state.normalizedSpec) + "`\n\n"
                + "## Assumptions\n" + markdownList(state.assumptions) + "\n"
                + "## Risks\n" + markdownList(state.risks) + "\n"
                + "## Trade-offs\n" + markdownList(state.tradeoffs) + "\n"
                + "## Limitations\n" + markdownList(state.limitations) + "\n"
                + "## Security\nThe prototype has no application authentication. Only HTTP and HTTPS destination URLs are accepted.\n\n"
                + "## Validation\nSee `RUN_REPORT.json` for the workflow gates, runtime verification, and validation evidence.\n";
    }

    private String buildRunReport(RunState state) throws IOException {
        return "# Run Report: " + state.runId + "\n\n"
                + "- Scenario: " + state.contract.scenario() + "\n"
                + "- Status: " + state.status + "\n"
                + "- Application output: `" + state.contract.repoPath() + "`\n"
                + "- Project archive: `" + state.projectArchivePath + "`\n"
                + "- Download endpoint: `/api/v1/orchestrator/runs/" + state.runId + "/project`\n"
                + "- Bounded retries: " + state.retries + "\n"
                + "- Rollbacks: " + state.rollbacks + "\n"
                + "- Dynamic replans: " + state.replanCount + "\n"
                + "- End-to-end latency so far: " + state.endToEndLatencyMs + " ms\n"
                + "- Validation results: `" + objectMapper.writeValueAsString(state.validationResults) + "`\n\n"
                + "## Requirement Summary\n" + state.contract.requirementSummary() + "\n\n"
                + "## Assumptions\n" + markdownList(state.assumptions) + "\n"
                + "## Clarifications\n" + markdownMap(state.clarifications) + "\n"
                + "## Risks\n" + markdownList(state.risks) + "\n"
                + "## Trade-offs\n" + markdownList(state.tradeoffs) + "\n"
                + "## Limitations\n" + markdownList(state.limitations) + "\n"
                + "## Gates\n`" + objectMapper.writeValueAsString(state.gateLedger) + "`\n\n"
                + "## Decision lineage\n`" + objectMapper.writeValueAsString(state.decisionLineage) + "`\n\n"
                + "## Artifacts\n" + markdownList(state.artifactsTouched) + "\n";
    }

    private static String markdownList(List<String> values) {
        return values.isEmpty() ? "- None recorded.\n" : values.stream().map(value -> "- " + value + "\n").reduce("", String::concat);
    }

    private static String markdownMap(Map<String, String> values) {
        return values.isEmpty()
                ? "- None.\n"
                : values.entrySet().stream().map(entry -> "- " + entry.getKey() + ": " + entry.getValue() + "\n").reduce("", String::concat);
    }

    private void persistRun(RunState state) {
        try {
            String stateJson = objectMapper.writeValueAsString(state);
            RunRecord record = runRecordRepository.findById(state.runId)
                    .orElseGet(() -> new RunRecord(state.runId, state.status.name(), stateJson));
            record.update(state.status.name(), stateJson);
            runRecordRepository.save(record);
            Files.createDirectories(runsDir);
            Path out = runsDir.resolve(state.runId + ".json");
            objectMapper.writeValue(out.toFile(), state);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not persist run artifacts for " + state.runId, ex);
        }
    }
}

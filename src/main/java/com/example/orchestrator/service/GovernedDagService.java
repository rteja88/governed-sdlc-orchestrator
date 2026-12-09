package com.example.orchestrator.service;

import com.example.orchestrator.ai.SpringAiWorkerAdapter;
import com.example.orchestrator.governance.WorkspaceGovernanceManager;
import com.example.orchestrator.model.ContractAndState.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class GovernedDagService {

    private final SpringAiWorkerAdapter aiWorker;
    private final WorkspaceGovernanceManager workspaceManager;
    private final String snapshotRoot;
    private final Path runsDir;
    private final boolean runRealMavenTests;
    private final ObjectMapper objectMapper;
    private final Map<String, RunState> runs = new ConcurrentHashMap<>();

    public GovernedDagService(
            SpringAiWorkerAdapter aiWorker,
            WorkspaceGovernanceManager workspaceManager,
            @Value("${orchestrator.snapshot-root:./.snapshots}") String snapshotRoot,
            @Value("${orchestrator.runs-dir:./runs}") String runsDir,
            @Value("${orchestrator.run-real-maven-tests:true}") boolean runRealMavenTests
    ) {
        this.aiWorker = aiWorker;
        this.workspaceManager = workspaceManager;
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
        state.contract = contract;
        state.validationWarnings = new ArrayList<>(validationWarnings);
        state.taskGraph = defaultDag();
        runs.put(state.runId, state);
        return executeDag(state);
    }

    public RunState getRun(String runId) {
        RunState state = runs.get(runId);
        if (state == null) {
            throw new NoSuchElementException("Run not found: " + runId);
        }
        return state;
    }

    public RunState approveAndResume(String runId, String checkpoint, Map<String, String> clarifications) {
        RunState state = getRun(runId);
        if (clarifications != null && !clarifications.isEmpty()) {
            state.clarifications.putAll(clarifications);
        }
        if ("AMBIGUITY_CLARIFICATION".equalsIgnoreCase(checkpoint)) {
            state.contract = new RequirementContract(
                    state.contract.scenario(),
                    state.contract.targetService(),
                    state.contract.repoPath(),
                    state.contract.requirementSummary(),
                    state.contract.maxRetries(),
                    true,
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
                "HUMAN",
                "Approved via control-plane API."
        ));
        state.pendingHitlCheckpoint = null;
        state.status = RunStatus.RUNNING;
        return executeDag(state);
    }

    public RunState rejectAndSafeStop(String runId, String checkpoint, String reason) {
        RunState state = getRun(runId);
        state.status = RunStatus.SAFE_STOPPED;
        state.pendingHitlCheckpoint = null;
        state.gateLedger.add(new GateRecord(
                Instant.now(),
                "HITL_GATE",
                checkpoint,
                "HITL",
                "REJECTED",
                "HUMAN",
                reason == null ? "Rejected by human operator; safe-stopped." : reason
        ));
        persistRun(state);
        return state;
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
        long startNano = System.nanoTime();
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
                        state.endToEndLatencyMs += Duration.ofNanos(System.nanoTime() - startNano).toMillis();
                        persistRun(state);
                        return state;
                    }
                }

                if (ready.stream().anyMatch(t -> "T3_ARCH_IMPL".equals(t.id())) && state.snapshotPath == null) {
                    state.snapshotPath = workspaceManager.createSnapshot(snapshotRoot, state.runId, state.contract.repoPath());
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
                            state.endToEndLatencyMs += Duration.ofNanos(System.nanoTime() - startNano).toMillis();
                            persistRun(state);
                            return state;
                        }

                        String retryId = "T4_TESTS".equals(res.taskId()) ? "T3_ARCH_IMPL" : res.taskId();
                        TaskNode retryNode = findTask(state, retryId);
                        int currentAttempts = retryNode != null ? retryNode.attempt() : res.attempt();

                        if (currentAttempts <= state.contract.maxRetries()) {
                            state.retries++;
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
                            workspaceManager.restoreSnapshot(state.snapshotPath, state.contract.repoPath());
                            state.rollbacks++;
                            updateTask(state, res.taskId(), TaskStatus.ROLLED_BACK, currentAttempts, null, "Rolled back after max retries");
                            state.status = RunStatus.FAILED;
                            state.endToEndLatencyMs += Duration.ofNanos(System.nanoTime() - startNano).toMillis();
                            persistRun(state);
                            return state;
                        }
                    }
                }
            }
        } catch (SecurityException se) {
            state.status = RunStatus.SAFE_STOPPED;
            state.gateLedger.add(new GateRecord(
                    Instant.now(), "POLICY_GUARD", "WORKSPACE_BOUNDARY", "POLICY", "REJECTED", "POLICY_ENGINE", se.getMessage()
            ));
        } catch (Exception ex) {
            state.status = RunStatus.FAILED;
            state.decisionLineage.add(Map.of("timestamp", Instant.now().toString(), "error", ex.getMessage()));
        }

        state.endToEndLatencyMs += Duration.ofNanos(System.nanoTime() - startNano).toMillis();
        persistRun(state);
        return state;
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
                    state.codebaseImpactMap = Map.of(
                            "scenario", state.contract.scenario().name(),
                            "targetService", state.contract.targetService(),
                            "targetStack", "Java 21 / Spring Boot",
                            "plannedModules", List.of("pom.xml", "UrlShortenerService.java", "UrlShortenerGeneratedTest.java")
                    );
                    yield new TaskResult(taskId, attempt, true, WorkspaceGovernanceManager.sha256Short(state.codebaseImpactMap.toString()), "Spring Boot impact map ready.");
                }
                case "T3_ARCH_IMPL" -> {
                    var bundle = aiWorker.generateSpringBootShortenerArtifacts(state.contract, state.normalizedSpec, attempt, null);
                    List<String> written = new ArrayList<>();
                    for (Map.Entry<String, String> entry : bundle.files().entrySet()) {
                        Path target = workspaceManager.resolveSafePath(state.contract.repoPath(), entry.getKey());
                        Files.writeString(target, entry.getValue());
                        written.add(target.toString());
                    }
                    state.artifactsTouched = written;
                    yield new TaskResult(taskId, attempt, true, WorkspaceGovernanceManager.sha256Short(bundle.files().toString()), bundle.rationale());
                }
                case "T4_TESTS" -> {
                    Path workspaceRoot = Paths.get(state.contract.repoPath()).toAbsolutePath().normalize();
                    if (runRealMavenTests) {
                        ProcessBuilder pb = new ProcessBuilder(mavenTestCommand());
                        pb.directory(workspaceRoot.toFile());
                        pb.redirectErrorStream(true);
                        Process proc = pb.start();
                        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                        boolean finished = proc.waitFor(90, TimeUnit.SECONDS);
                        if (!finished) {
                            proc.destroyForcibly();
                            yield new TaskResult(taskId, attempt, false, null, "Real Maven test timed out after 90s.");
                        }
                        if (proc.exitValue() != 0) {
                            String details = output.length() > 4000 ? output.substring(output.length() - 4000) : output;
                            yield new TaskResult(
                                    taskId,
                                    attempt,
                                    false,
                                    null,
                                    "Real Maven test suite failed with exit code " + proc.exitValue() + ": " + details.strip()
                            );
                        }
                        yield new TaskResult(taskId, attempt, true, null, "Real Maven JUnit 5 verification passed in workspace.");
                    } else {
                        Path serviceFile = workspaceManager.resolveSafePath(
                                state.contract.repoPath(),
                                "src/main/java/com/example/shortener/service/UrlShortenerService.java"
                        );
                        String content = Files.readString(serviceFile);
                        boolean ttlEnabled = Boolean.TRUE.equals(state.normalizedSpec.get("ttlExpiration"));
                        if (ttlEnabled && content.contains("isBefore(now)") && !content.contains("!entity.expiresAt.isAfter(now)")) {
                            yield new TaskResult(taskId, attempt, false, null, "Boundary defect: expired link check uses isBefore(now).");
                        }
                        yield new TaskResult(taskId, attempt, true, null, "Static & contract verification passed.");
                    }
                }
                case "T5_DOCS_RISK" -> {
                    Path serviceFile = workspaceManager.resolveSafePath(
                            state.contract.repoPath(),
                            "src/main/java/com/example/shortener/service/UrlShortenerService.java"
                    );
                    String content = Files.readString(serviceFile);
                    if (!content.contains("\"http\"") || !content.contains("\"https\"")) {
                        yield new TaskResult(taskId, attempt, false, null, "Security guardrail failed: missing http/https allowlist.");
                    }
                    Path docPath = workspaceManager.resolveSafePath(state.contract.repoPath(), "README_GENERATED.md");
                    Files.writeString(docPath, "# " + state.contract.targetService() + " (Spring Boot)\n\nGenerated by Governed SDLC Orchestrator.\n");
                    yield new TaskResult(taskId, attempt, true, null, "Documentation & security guardrails passed.");
                }
                case "T6_RELEASE" -> {
                    Map<String, Object> summary = new LinkedHashMap<>();
                    summary.put("runId", state.runId);
                    summary.put("scenario", state.contract.scenario().name());
                    summary.put("artifacts", state.artifactsTouched);
                    summary.put("assumptions", state.assumptions);
                    summary.put("retries", state.retries);
                    summary.put("rollbacks", state.rollbacks);
                    summary.put("replanCount", state.replanCount);
                    summary.put("mttrSeconds", state.mttrSeconds);
                    summary.put("latencyMs", state.endToEndLatencyMs);
                    state.finalSummary = summary;
                    yield new TaskResult(taskId, attempt, true, null, "Release summary compiled.");
                }
                default -> new TaskResult(taskId, attempt, false, null, "Unknown task: " + taskId);
            };
        } catch (SecurityException se) {
            throw se;
        } catch (Exception e) {
            return new TaskResult(taskId, attempt, false, null, "Task error: " + e.getMessage());
        }
    }

    private static List<String> mavenTestCommand() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (osName.startsWith("windows")) {
            String commandInterpreter = System.getenv().getOrDefault("ComSpec", "cmd.exe");
            return List.of(commandInterpreter, "/c", "mvn.cmd", "-B", "-o", "test");
        }
        return List.of("mvn", "-B", "-o", "test");
    }

    private void persistRun(RunState state) {
        try {
            Files.createDirectories(runsDir);
            Path out = runsDir.resolve(state.runId + ".json");
            objectMapper.writeValue(out.toFile(), state);
        } catch (IOException ignored) {
        }
    }
}

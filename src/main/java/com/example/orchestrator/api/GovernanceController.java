package com.example.orchestrator.api;

import com.example.orchestrator.intake.TemplateContractParser;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.RunState;
import com.example.orchestrator.service.GovernedDagService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orchestrator")
public class GovernanceController {

    private final TemplateContractParser parser;
    private final GovernedDagService dagService;

    public GovernanceController(TemplateContractParser parser, GovernedDagService dagService) {
        this.parser = parser;
        this.dagService = dagService;
    }

    @PostMapping(value = "/runs/from-template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<RunState> startFromTemplate(@RequestParam("file") MultipartFile file) throws IOException {
        RequirementContract contract = parser.parse(file.getInputStream(), file.getOriginalFilename());
        return ResponseEntity.ok(dagService.startRun(contract));
    }

    @PostMapping("/runs/from-contract")
    public ResponseEntity<RunState> startFromContract(@Valid @RequestBody RequirementContract contract) {
        return ResponseEntity.ok(dagService.startRun(contract));
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<RunState> getRun(@PathVariable("runId") String runId) {
        return ResponseEntity.ok(dagService.getRun(runId));
    }

    @PostMapping("/runs/{runId}/hitl/approve")
    public ResponseEntity<RunState> approveHitl(
            @PathVariable("runId") String runId,
            @RequestBody Map<String, Object> payload
    ) {
        String checkpoint = String.valueOf(payload.getOrDefault("checkpoint", "RELEASE_READINESS"));
        @SuppressWarnings("unchecked")
        Map<String, String> clarifications = (Map<String, String>) payload.getOrDefault("clarifications", Map.of());
        return ResponseEntity.ok(dagService.approveAndResume(runId, checkpoint, clarifications));
    }

    @PostMapping("/runs/{runId}/hitl/reject")
    public ResponseEntity<RunState> rejectHitl(
            @PathVariable("runId") String runId,
            @RequestBody Map<String, Object> payload
    ) {
        String checkpoint = String.valueOf(payload.getOrDefault("checkpoint", "RELEASE_READINESS"));
        String reason = String.valueOf(payload.getOrDefault("reason", "Rejected by human reviewer."));
        return ResponseEntity.ok(dagService.rejectAndSafeStop(runId, checkpoint, reason));
    }
}

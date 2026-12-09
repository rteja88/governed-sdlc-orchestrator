package com.example.orchestrator.api;

import com.example.orchestrator.intake.TemplateContractParser;
import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.RunState;
import com.example.orchestrator.service.GovernedDagService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ContentDisposition;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/v1/orchestrator")
public class GovernanceController {

    private final TemplateContractParser parser;
    private final GovernedDagService dagService;

    public GovernanceController(TemplateContractParser parser, GovernedDagService dagService) {
        this.parser = parser;
        this.dagService = dagService;
    }

    public record TemplateValidationResponse(
            boolean valid,
            List<String> warnings,
            RequirementContract contract
    ) {}

    public record ApiError(String message) {}

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleResponseStatusException(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode())
                .body(new ApiError(exception.getReason() == null ? "Request could not be completed." : exception.getReason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleIllegalArgumentException(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ApiError(exception.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiError> handleNotFound(NoSuchElementException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(exception.getMessage()));
    }

    @PostMapping(value = "/runs/validate-template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TemplateValidationResponse> validateTemplate(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is empty.");
        }
        try {
            TemplateContractParser.ParseResult result = parser.parseWithValidation(file.getInputStream(), file.getOriginalFilename());
            return ResponseEntity.ok(new TemplateValidationResponse(true, result.warnings(), result.contract()));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded document could not be read.", ex);
        }
    }

    @PostMapping(value = "/runs/from-template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<RunState> startFromTemplate(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is empty.");
        }
        try {
            TemplateContractParser.ParseResult result = parser.parseWithValidation(file.getInputStream(), file.getOriginalFilename());
            return ResponseEntity.ok(dagService.startRun(result.contract(), result.warnings()));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded document could not be read.", ex);
        }
    }

    @PostMapping("/runs/from-contract")
    public ResponseEntity<RunState> startFromContract(@Valid @RequestBody RequirementContract contract) {
        return ResponseEntity.ok(dagService.startRun(contract));
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<RunState> getRun(@PathVariable("runId") String runId) {
        return ResponseEntity.ok(dagService.getRun(runId));
    }

    @GetMapping("/reliability-metrics")
    public ResponseEntity<GovernedDagService.ReliabilityMetrics> getReliabilityMetrics() {
        return ResponseEntity.ok(dagService.getReliabilityMetrics());
    }

    @GetMapping(value = "/runs/{runId}/project", produces = "application/zip")
    public ResponseEntity<FileSystemResource> downloadProject(@PathVariable("runId") String runId) {
        Path archive = dagService.getProjectArchivePath(runId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(runId + ".zip").build().toString())
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(new FileSystemResource(archive));
    }

    @PostMapping("/runs/{runId}/hitl/approve")
    public ResponseEntity<RunState> approveHitl(
            @PathVariable("runId") String runId,
            @RequestBody Map<String, Object> payload,
            Principal principal
    ) {
        String checkpoint = String.valueOf(payload.getOrDefault("checkpoint", "RELEASE_READINESS"));
        @SuppressWarnings("unchecked")
        Map<String, String> clarifications = (Map<String, String>) payload.getOrDefault("clarifications", Map.of());
        return ResponseEntity.ok(dagService.approveAndResume(runId, checkpoint, clarifications, principal.getName()));
    }

    @PostMapping("/runs/{runId}/hitl/reject")
    public ResponseEntity<RunState> rejectHitl(
            @PathVariable("runId") String runId,
            @RequestBody Map<String, Object> payload,
            Principal principal
    ) {
        String checkpoint = String.valueOf(payload.getOrDefault("checkpoint", "RELEASE_READINESS"));
        String reason = String.valueOf(payload.getOrDefault("reason", "Rejected by human reviewer."));
        return ResponseEntity.ok(dagService.rejectAndSafeStop(runId, checkpoint, reason, principal.getName()));
    }
}

package com.example.orchestrator.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "orchestrator_runs")
public class RunRecord {

    @Id
    @Column(name = "run_id", nullable = false, length = 32)
    private String runId;

    @Column(name = "run_status", nullable = false, length = 64)
    private String status;

    @Column(name = "state_json", nullable = false, columnDefinition = "text")
    private String stateJson;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected RunRecord() {}

    public RunRecord(String runId, String status, String stateJson) {
        this.runId = runId;
        this.status = status;
        this.stateJson = stateJson;
        this.updatedAt = Instant.now();
    }

    public void update(String status, String stateJson) {
        this.status = status;
        this.stateJson = stateJson;
    }

    @PrePersist
    @PreUpdate
    void updateTimestamp() {
        updatedAt = Instant.now();
    }

    public String getRunId() {
        return runId;
    }

    public String getStatus() {
        return status;
    }

    public String getStateJson() {
        return stateJson;
    }
}

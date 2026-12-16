CREATE TABLE orchestrator_runs (
    run_id VARCHAR(32) PRIMARY KEY,
    run_status VARCHAR(64) NOT NULL,
    state_json TEXT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_orchestrator_runs_status_updated
    ON orchestrator_runs (run_status, updated_at);

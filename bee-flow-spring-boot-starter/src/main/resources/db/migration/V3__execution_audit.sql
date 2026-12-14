CREATE TABLE workflow_execution_audit (
  id               BIGSERIAL PRIMARY KEY,
  transaction_id   VARCHAR(128) NOT NULL,
  workflow_id      VARCHAR(128) NOT NULL,
  workflow_version VARCHAR(32)  NOT NULL,
  caller_id        VARCHAR(128),
  status           VARCHAR(16)  NOT NULL,
  duration_ms      BIGINT       NOT NULL,
  started_at       TIMESTAMPTZ  NOT NULL,
  finished_at      TIMESTAMPTZ  NOT NULL,
  error_message    TEXT,
  audit_trail      JSONB        NOT NULL
);

CREATE INDEX idx_exec_audit_wf_started
  ON workflow_execution_audit (workflow_id, started_at DESC);

CREATE INDEX idx_exec_audit_tx
  ON workflow_execution_audit (transaction_id);

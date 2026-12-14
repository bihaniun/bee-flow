ALTER TABLE workflow_definition
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED',
  ADD COLUMN updated_by VARCHAR(128);

ALTER TABLE camel_route_definition
  ADD COLUMN updated_by VARCHAR(128);

ALTER TABLE mapping_definition
  ADD COLUMN updated_by VARCHAR(128);

ALTER TABLE external_credential
  ADD COLUMN updated_by VARCHAR(128);

CREATE TABLE workflow_revision (
  id          BIGSERIAL PRIMARY KEY,
  workflow_id VARCHAR(128) NOT NULL,
  version     VARCHAR(32)  NOT NULL,
  revision_no INT          NOT NULL,
  status      VARCHAR(16)  NOT NULL,
  el_chain    TEXT         NOT NULL,
  json_schema JSONB,
  ui_model    JSONB,
  updated_by  VARCHAR(128),
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  UNIQUE (workflow_id, version, revision_no)
);

CREATE INDEX idx_wf_revision_lookup
  ON workflow_revision (workflow_id, version, revision_no DESC);

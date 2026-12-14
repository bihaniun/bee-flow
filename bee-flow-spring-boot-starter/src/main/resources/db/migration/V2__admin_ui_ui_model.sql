ALTER TABLE workflow_definition
  ADD COLUMN ui_model JSONB;

ALTER TABLE external_credential
  ADD COLUMN metadata JSONB;

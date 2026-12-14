CREATE TABLE imf_schema_definition (
  schema_key   VARCHAR(64)  PRIMARY KEY,
  schema_json  JSONB        NOT NULL,
  description  TEXT,
  revision_no  INT          NOT NULL DEFAULT 1,
  updated_by   VARCHAR(128),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE imf_schema_revision (
  id           BIGSERIAL    PRIMARY KEY,
  schema_key   VARCHAR(64)  NOT NULL,
  revision_no  INT          NOT NULL,
  schema_json  JSONB        NOT NULL,
  description  TEXT,
  updated_by   VARCHAR(128),
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  UNIQUE (schema_key, revision_no)
);

CREATE INDEX idx_imf_schema_rev_lookup
  ON imf_schema_revision (schema_key, revision_no DESC);

CREATE TABLE workflow_definition (
  id            BIGSERIAL PRIMARY KEY,
  workflow_id   VARCHAR(128) NOT NULL,
  version       VARCHAR(32)  NOT NULL,
  el_chain      TEXT         NOT NULL,
  json_schema   JSONB,
  enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  UNIQUE (workflow_id, version)
);

CREATE TABLE camel_route_definition (
  id            BIGSERIAL PRIMARY KEY,
  node_id       VARCHAR(128) NOT NULL UNIQUE,
  route_yaml    TEXT         NOT NULL,
  enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE mapping_definition (
  id            BIGSERIAL PRIMARY KEY,
  mapping_id    VARCHAR(128) NOT NULL UNIQUE,
  direction     VARCHAR(8)   NOT NULL CHECK (direction IN ('TO','FROM')),
  engine        VARCHAR(32)  NOT NULL,
  spec          TEXT         NOT NULL,
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE external_credential (
  id            BIGSERIAL PRIMARY KEY,
  alias         VARCHAR(128) NOT NULL UNIQUE,
  ciphertext    TEXT         NOT NULL,
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

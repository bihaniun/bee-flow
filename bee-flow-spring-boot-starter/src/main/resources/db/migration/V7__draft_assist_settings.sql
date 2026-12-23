CREATE TABLE draft_assist_settings (
  id              SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  system_overlay  TEXT,
  prefs_json      JSONB NOT NULL DEFAULT '{}',
  few_shots_json  JSONB,
  updated_by      VARCHAR(128),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO draft_assist_settings (id) VALUES (1);

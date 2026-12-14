ALTER TABLE camel_route_definition
  ADD COLUMN IF NOT EXISTS auth_config JSONB NULL;

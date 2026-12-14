# BeeFlow Engine

Metadata-driven workflow and integration engine on **Spring Boot + LiteFlow + Apache Camel 4**, with an operator Admin UI.

Workflows, Camel routes, mappings, and credentials live in PostgreSQL and **hot-reload** — no app redeploy for routine config. Four planes · one IMF · one `nodeId`.

## Modules

| Module | Role |
|--------|------|
| `bee-flow-core` | Framework-agnostic core: `ImfContext`, SPIs, rule expression, EL compiler, JOLT, JSON Schema |
| `bee-flow-spring-boot-starter` | Auto-config, LiteFlow↔Camel bridge, hot-reload, Flyway, security filters |
| `bee-flow-server` | Runnable server: workflow + admin APIs, OpenAPI, optional bundled UI (`-Pbundle-ui`) |
| `bee-flow-admin-ui` | Operator Admin UI: decision matrix, integrations catalog, write-only credential vault |

## Quick start

```bash
# Infra (PostgreSQL + Redis)
export BEEFLOW_DB_PASSWORD=changeme
export JASYPT_ENCRYPTOR_PASSWORD=dev-master-key
export BEEFLOW_JWT_HMAC_SECRET='dev-only-jwt-hmac-secret-32bytes!!'
docker compose up -d postgres redis

# Server
mvn -pl bee-flow-server spring-boot:run

# Operator Admin UI (sign in with a ROLE_ADMIN Bearer JWT)
cd bee-flow-admin-ui && npm install && npm run dev
```

Full stack (server `:8080`, UI `:3000`):

```bash
export BEEFLOW_DB_PASSWORD=changeme
export BEEFLOW_JWT_HMAC_SECRET='dev-only-jwt-hmac-secret-32bytes!!'
export JASYPT_ENCRYPTOR_PASSWORD=dev-master-key
docker compose up -d --build
```

- OpenAPI UI: http://localhost:8080/swagger-ui.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs
- Tests: `mvn test` (Docker required for `bee-flow-server` ITs)

Optional env overrides: `BEEFLOW_DB_URL`, `BEEFLOW_DB_USER`, `BEEFLOW_REDIS_HOST`, `BEEFLOW_REDIS_PORT`, `BEEFLOW_CORS_ALLOWED_ORIGINS`.

## Docs

| Doc | Use when |
|-----|----------|
| [docs/developer-guide.md](docs/developer-guide.md) | Setup, authoring, SPIs, security ops, API reference |
| [docs/arch.md](docs/arch.md) | Four planes, IMF, LiteFlow, Camel, security, hot-reload |
| [docs/goals-and-scope.md](docs/goals-and-scope.md) | Goals, non-goals, in/out of scope |

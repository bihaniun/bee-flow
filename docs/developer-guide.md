# BeeFlow Developer Guide

Practical reference for running and extending BeeFlow (`org.ubee.beeflow`): Java 21, Spring Boot 3.4, LiteFlow, Apache Camel 4.

Architecture: [`arch.md`](./arch.md) · Goals: [`goals-and-scope.md`](./goals-and-scope.md)

Config (workflows, routes, mappings, credentials) lives in PostgreSQL and hot-reloads — no redeploy for routine changes.

---

## 1. Mental model

Four planes, one envelope, one join key:

| Plane | Owns |
|-------|------|
| **Guardrails** | JWT/RBAC, rate limit, idempotency, JSON Schema |
| **Control (LiteFlow)** | EL topology (`THEN` / `WHEN` / `IF`), `RuleEvalNode` |
| **Transport (Camel)** | TO map → auth → connector → FROM map |
| **Config** | PostgreSQL definitions + Redis sessions / pub-sub / limits |

**IMF (`ImfContext`):** `header` · immutable `requestData` · concurrent `enrichedData` · `auditTrail`. Tasks normalize into `enrichedData`; they never pass raw vendor payloads to peers. Parallel branches must write **disjoint** keys (scores convention: `enrichedData.scores.<key>`).

**`nodeId`:** joins LiteFlow node ↔ `camel_route_definition` ↔ `direct:<nodeId>`.

**Authoring tiers**

| Tier | Mechanism | Redeploy? |
|------|-----------|-----------|
| 1 | Global IMF schema + JOLT + `ImfRuleExpression` | No |
| 2 | Extra `MappingEngine` (JSONata, FreeMarker, …) | Engine bean once; specs hot-reload |
| 3 | Allowlisted Java (`MappingEngine` `"JAVA"`, `ImfPredicate`) | Yes |

**Invocation:** every published workflow is `POST /api/v1/workflows/{workflowId}/execute` with scope `workflow:{workflowId}:execute`. Host apps can also call `WorkflowExecutor` from their own controllers via the starter.

---

## 2. Modules

| Module | Responsibility |
|--------|----------------|
| `bee-flow-core` | `ImfContext`, SPIs, `ImfRuleExpression`, EL compiler/validator, JOLT, JSON Schema |
| `bee-flow-spring-boot-starter` | Auto-config, Camel bridge, hot-reload, Flyway, security filters, observability |
| `bee-flow-server` | Workflow + admin APIs, OpenAPI, optional bundled UI (`-Pbundle-ui`) |
| `bee-flow-admin-ui` | Decision matrix, integrations catalog, write-only vault, audit viewer |

---

## 3. Local setup

### Prerequisites

Java 21 · Maven 3.9+ · Node 20+ (Admin UI) · Docker (Postgres/Redis + server ITs)

### Environment

`JasyptConfig` and `SecurityConfig` fail fast if required secrets are missing.

| Env / property | Default | Notes |
|----------------|---------|-------|
| `BEEFLOW_DB_URL` | `jdbc:postgresql://localhost:5432/beeflow` | |
| `BEEFLOW_DB_USER` | `beeflow` | |
| `BEEFLOW_DB_PASSWORD` | *(required)* | |
| `BEEFLOW_REDIS_HOST` / `_PORT` | `localhost` / `6379` | |
| `JASYPT_ENCRYPTOR_PASSWORD` | *(required)* | Master key for credential ciphertext |
| `BEEFLOW_JWT_HMAC_SECRET` | *(required unless issuer-uri)* | ≥32 bytes HS256 |
| `BEEFLOW_CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | |
| `BEEFLOW_RATE_LIMIT_CAPACITY` / `_WINDOW_SECONDS` | `20` / `60` | Per client + workflow |
| `BEEFLOW_IDEMPOTENCY_TTL_SECONDS` | `86400` | Cached 2xx TTL |
| `beeflow.workflow.execute-timeout` | `30s` | Controller wait on executor future |
| `beeflow.workflow.executor-pool-size` / `.executor-queue-capacity` | `32` / `128` | Saturation → `503` |
| `beeflow.reload-ms` | `5000` | Hot-reload poll fallback |
| `beeflow.reload-pubsub.enabled` | `true` | |
| `beeflow.audit.persist` | `true` | `false` → no-op sink |
| `beeflow.imf.validate-enriched` | `false` | Opt-in FROM-patch schema check |

### Run

```bash
export BEEFLOW_DB_PASSWORD=changeme
export JASYPT_ENCRYPTOR_PASSWORD=dev-master-key
export BEEFLOW_JWT_HMAC_SECRET='dev-only-jwt-hmac-secret-32bytes!!'

docker compose up -d postgres redis
mvn -pl bee-flow-core,bee-flow-spring-boot-starter install -DskipTests
mvn -pl bee-flow-server spring-boot:run

# Admin UI (second terminal)
cd bee-flow-admin-ui && npm install && npm run dev
```

Full stack (server `:8080`, UI `:3000`): `docker compose up -d --build` (same env vars).

Bundled UI JAR:

```bash
cd bee-flow-admin-ui && npm run build && cd ..
mvn package -Pbundle-ui -DskipTests
```

### Tests

```bash
mvn -pl bee-flow-core,bee-flow-spring-boot-starter test   # no Docker
mvn test                                                   # Docker for server ITs
cd bee-flow-admin-ui && npm run lint && npm test && npm run build
```

---

## 4. Authoring

All admin calls need Bearer JWT with `ROLE_ADMIN` in `roles` (`ROLE_` prefix added if omitted).

### Credentials (write-only)

Stored as raw Jasypt ciphertext (no `ENC(...)` wrapper). API never returns plaintext or ciphertext. Rotation bumps `updated_at` → hot-reload of routes using `{{cred:<alias>}}` and eviction of related Redis tokens.

Vault ciphertext shapes: OAuth2 `{"clientId","clientSecret"}` · custom login `{"username","password"}` · static `{"token"}` or legacy raw string.

```bash
curl -X PUT http://localhost:8080/api/v1/admin/credentials/bureau-api-key \
  -H "Authorization: Bearer $ADMIN_JWT" \
  -H "Content-Type: application/json" \
  -d '{"plaintext":"live-secret-token","metadata":"{\"type\":\"apiKey\"}"}'

curl http://localhost:8080/api/v1/admin/credentials/bureau-api-key/used-by \
  -H "Authorization: Bearer $ADMIN_JWT"
```

### Outbound auth operations

Set `camel_route_definition.auth_config` (`authType`, `credentialAlias`, token/login URIs, skew, header/prefix). Auth route YAML is typically `direct:<authNodeId>` → `authEnsureProcessor`. Vendor routes use `Authorization: Bearer {{oauth:<authNodeId>}}`. List: `GET /api/v1/admin/auth-operations`.

### JOLT mappings

```bash
curl -X PUT http://localhost:8080/api/v1/admin/mappings/from-bureau \
  -H "Authorization: Bearer $ADMIN_JWT" \
  -H "Content-Type: application/json" \
  -d '{
    "direction": "FROM",
    "engine": "JOLT",
    "spec": "[{\"operation\":\"shift\",\"spec\":{\"creditScore\":\"bureau.score\"}}]"
  }'
```

### Camel YAML routes

Exactly one route consuming `direct:<nodeId>`. Custom YAML `id`, if set, must equal `nodeId`. Final body must be `Map<String,Object>` (or `null` → empty patch).

```yaml
- route:
    from:
      uri: direct:fetch_bureau
      steps:
        - setHeader:
            name: X-Api-Key
            constant: "{{cred:bureau-api-key}}"
        - setHeader:
            name: CamelHttpMethod
            constant: GET
        - to:
            uri: "https://bureau.internal/score?connectTimeout=2000&responseTimeout=5000"
        - unmarshal:
            json: {}
        - setHeader:
            name: beeflowMappingId
            constant: from-bureau
        - bean:
            ref: mappingTransformProcessors
            method: fromTransform
```

```bash
curl -X PUT http://localhost:8080/api/v1/admin/routes/fetch_bureau \
  -H "Authorization: Bearer $ADMIN_JWT" \
  -H "Content-Type: application/json" \
  -d '{"enabled":true,"routeYaml":"- route:\n    from:\n      uri: direct:fetch_bureau\n      steps:\n        - setBody:\n            constant: \"{\\\"bureau\\\":{\\\"score\\\":740}}\"\n        - unmarshal:\n            json: {}\n"}'
```

Always set Camel timeouts on outbound endpoints — controller `execute-timeout` only cancels the wait future; it does not abort a blocked socket.

### Workflows and lifecycle

Author with raw `elChain` or structured `uiModel` (validated then compiled to EL). Node IDs: `^[A-Za-z_][A-Za-z0-9_]*$`. Rules: `requestData.*` / `enrichedData.*` with `== != > >= < <= && || !` and parentheses.

```bash
# Save DRAFT
curl -X PUT http://localhost:8080/api/v1/admin/workflows/loan/versions/1 \
  -H "Authorization: Bearer $ADMIN_JWT" \
  -H "Content-Type: application/json" \
  -d '{
    "enabled": true,
    "status": "DRAFT",
    "jsonSchema": "{\"type\":\"object\",\"required\":[\"amount\"],\"properties\":{\"amount\":{\"type\":\"number\"}}}",
    "uiModel": {
      "stages": [
        {
          "type": "parallel",
          "tasks": [
            { "nodeId": "fetch_customer", "type": "integration", "scoreOutputPath": "enrichedData.customer.score" },
            { "nodeId": "fetch_bureau", "type": "integration", "scoreOutputPath": "enrichedData.bureau.score" }
          ]
        },
        {
          "type": "matrix",
          "rows": [
            { "path": "enrichedData.bureau.score", "op": "gte", "value": 700, "goto": "approve_loan" },
            { "op": "default", "goto": "reject_loan" }
          ]
        }
      ]
    }
  }'

curl -X POST http://localhost:8080/api/v1/admin/workflows/loan/versions/1/publish \
  -H "Authorization: Bearer $ADMIN_JWT"

curl http://localhost:8080/api/v1/admin/workflows/loan/versions/1/revisions \
  -H "Authorization: Bearer $ADMIN_JWT"

curl -X POST http://localhost:8080/api/v1/admin/workflows/loan/versions/1/rollback/1 \
  -H "Authorization: Bearer $ADMIN_JWT"
```

Among multiple `PUBLISHED` enabled versions, hot-reload activates the latest by `updatedAt`, then numeric-aware version compare.

Admin writes validate before persist (EL, `uiModel`, JSON Schema, Camel YAML, mappings), refresh locally, and publish Redis `beeflow:config:reload`. Routes reload before workflows.

---

## 5. Extending (SPIs)

Defaults register with `@ConditionalOnMissingBean`. Provide a `@Bean` of the SPI interface to replace or extend.

| SPI | Default | How to customize |
|-----|---------|------------------|
| `MappingEngine` | `JoltMappingEngine` (`JOLT`), `JavaBeanMappingEngine` (`JAVA`) | Add engines to the list; for `JAVA`, allowlist `ImfTransformer` beans referenced as `{"bean":"..."}` in mapping spec |
| `RuleEvaluator` | Composite → `bean:<name>` predicates, else `ImfRuleExpression` | Register `ImfPredicate` beans, or replace the evaluator |
| `SecretProvider` | `CredentialService` (Postgres + Jasypt) | Replace for Vault / cloud KMS |
| `AuditSink` | `JpaAuditSink` (or no-op) | Replace for Kafka / custom telemetry |

**JAVA mapping (sketch):** register an allowlisted transformer bean and a `MappingEngine` with `engineName() == "JAVA"` that compiles `{"bean":"ibanNormalizer"}` to that bean. Operators set `engine: "JAVA"` on the mapping; route YAML stays unchanged.

**JAVA rule (sketch):** `IF(rule.data('{"expr":"bean:debtToIncomeEligible"}'), approve, reject)` with an `ImfPredicate` bean. Prefer projecting IMF slices to records via Jackson (`FAIL_ON_UNKNOWN_PROPERTIES=false`) instead of unchecked map casts.

**TO note:** Camel exchange body starts as `ImfContext`. Declarative engines need a Map view (`header` / `requestData` / `enrichedData`) — use the route or `mappingTransformProcessors.toTransform` to convert first.

Discover registered engines/transformers/predicates: `GET /api/v1/admin/extensions`.

---

## 6. Security and operations

### Authz

- Public: actuator health, OpenAPI, Admin UI static/SPA
- `/api/v1/admin/**` → `ROLE_ADMIN`
- Workflow execute → scope `workflow:{workflowId}:execute`
- Other `/api/**` → authenticated; everything else denied

Production: prefer `spring.security.oauth2.resourceserver.jwt.issuer-uri` over HMAC secret.

Admin UI stores JWT in `sessionStorage` (`beeflow.admin.token`); cleared on `401`. Never baked at build time.

### Rate limit & idempotency

Order after auth: `RateLimitFilter` → `IdempotencyFilter`.

| Behavior | Result |
|----------|--------|
| Rate exhausted | `429` |
| First request with `Idempotency-Key` | Run; cache 2xx |
| Replay same key + body | Cached response |
| Concurrent duplicate | `409` |
| Same key, different body | `422` |

### Logging & tracing

- `%maskedMsg` redacts Bearer, ENC, secrets JSON fields
- MDC: `transactionId`, `workflowId` (propagated across executor + LiteFlow `WHEN`)
- Traces: set `management.otlp.tracing.endpoint` (unset = no OTLP export)

### Schema (Flyway)

| Migration | Adds |
|-----------|------|
| `V1__init` | workflows, routes, mappings, credentials |
| `V2__admin_ui_ui_model` | `ui_model`, credential `metadata` |
| `V3__execution_audit` | `workflow_execution_audit` |
| `V4__config_lifecycle` | status, `updated_by`, `workflow_revision` |
| `V5__imf_schema` | global IMF schema + revisions |

---

## 7. API reference

### Workflow execution

| Method | Path | Auth | Notes |
|--------|------|------|-------|
| `POST` | `/api/v1/workflows/{workflowId}/execute` | `workflow:{id}:execute` | Optional headers: `X-Caller-Id`, `X-Transaction-Id`, `Idempotency-Key`. Body = JSON payload. `200` → `WorkflowInvokeResponse` (`header`, `requestData`, `enrichedData`, `auditTrail`) |

### Admin (`ROLE_ADMIN`)

| Method | Path | Body / notes |
|--------|------|--------------|
| `GET` | `/admin/workflows` | Summaries |
| `GET`/`PUT` | `/admin/workflows/{id}/versions/{version}` | Upsert: `elChain`, `jsonSchema`, `enabled`, `uiModel`, `status` |
| `POST` | `.../publish` | DRAFT → PUBLISHED |
| `GET` | `.../revisions` | Newest first |
| `POST` | `.../rollback/{revisionNo}` | Restore + publish |
| `POST` | `.../compile` | `{ uiModel }` → `{ elChain, errors }` |
| `GET`/`PUT` | `/admin/routes/{nodeId}` | `routeYaml`, `enabled` |
| `GET` | `/admin/routes` | List |
| `GET`/`PUT` | `/admin/mappings/{mappingId}` | `direction`, `engine`, `spec` |
| `GET` | `/admin/mappings` | List |
| `GET`/`PUT` | `/admin/credentials/{alias}` | `plaintext`, `metadata` (no secret read-back) |
| `GET` | `/admin/credentials` · `.../{alias}/used-by` | |
| `GET` | `/admin/auth-operations` | Outbound auth ops |
| `GET` | `/admin/executions` · `.../{id}` | Query: `workflowId`, `status`, `page`, `size` |
| `GET`/`PUT` | `/admin/imf-schema` | Global canonical schema |
| `GET` | `/admin/imf-schema/paths` · `/revisions` | Field catalog / history |
| `POST` | `/admin/imf-schema/rollback/{revisionNo}` | |
| `GET` | `/admin/extensions` | Engines, Java transformers, predicates |

Paths above are under `/api/v1`. OpenAPI: `/swagger-ui.html`, `/v3/api-docs`.

### Errors (RFC 7807 `ProblemDetail`)

| Status | Typical cause |
|--------|---------------|
| `400` | Validation / bad payload |
| `401` / `403` | Missing JWT / missing role or scope |
| `404` | Unknown workflow, route, mapping, credential, execution |
| `409` | Idempotency key in flight |
| `422` | Idempotency key reused with different body |
| `429` | Rate limit |
| `500` | Stored schema unparsable |
| `502` | Chain failed / timed out |
| `503` | Executor pool saturated |

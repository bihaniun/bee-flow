# Architecture

BeeFlow is a **metadata-driven** workflow and integration engine on **Spring Boot + LiteFlow + Apache Camel 4**.

Workflows, routes, mappings, and credentials ship as versioned config in PostgreSQL and **hot-reload** — no app code change for routine updates. Four planes · one IMF · one `nodeId`.

Goals: [`goals-and-scope.md`](./goals-and-scope.md) · Usage: [`developer-guide.md`](./developer-guide.md)

---

## System overview

All BeeFlow diagrams use the same top-down Mermaid flow: actor → plane → plane → stores / exporters.

```mermaid
flowchart TB
  Clients["Clients / Webhooks"]
  Guardrails["GUARDRAILS<br/>JWT + workflow RBAC · Bucket4j/Redis rate limit<br/>Idempotency cache · JSON Schema validation"]
  Control["CONTROL PLANE — LiteFlow<br/>ImfContext · THEN / WHEN / IF / SWITCH · RuleEvalNode<br/>CamelGenericNode → direct:nodeId"]
  Transport["DATA & TRANSPORT PLANE — Apache Camel 4<br/>TO map → auth/secrets → connector → FROM map → IMF merge"]
  Config["CONFIG PLANE<br/>PostgreSQL + Redis<br/>EL · YAML · maps · Jasypt credentials<br/>sessions · pub/sub"]
  Obs["OBSERVABILITY<br/>Grafana Tempo / Loki<br/>traces · structured search"]

  Clients -->|"HTTPS · mTLS · JWT · Idempotency-Key"| Guardrails
  Guardrails --> Control
  Control --> Transport
  Transport -->|"hot-reload"| Config
  Transport -->|"OTLP · JSON logs"| Obs
```

---

## Intermediate Message Format (IMF)

Every run creates one thread-safe `ImfContext` — the shared envelope across serial and parallel steps:

| Field | Role |
|-------|------|
| `header` | `transactionId`, `workflowId`, `workflowVersion`, `timestamp`, `callerId` |
| `requestData` | Immutable validated inbound payload |
| `enrichedData` | Mutable concurrent map; tasks deep-merge disjoint patches |
| `auditTrail` | Per-step status, latency, branch outcomes |

**Join key:** `nodeId` ties LiteFlow nodes, `camel_route_definition`, and `direct:<nodeId>`.

**Scores:** optional convention — write numerics to `enrichedData.scores.<key>`; compare with `ImfRuleExpression`. Not a first-class type; parallel writers must use disjoint keys.

---

## Control plane (LiteFlow)

Owns topology and branching only — no protocol I/O.

- Workflows stored as LiteFlow EL in PostgreSQL, hot-loaded into `FlowBus`:

  ```
  THEN(
      WHEN(task_fetchCustomerDb, task_fetchBureauApi),
      IF(rule_checkEligibility, task_coreBankingRest, task_ftpRejectNotice)
  )
  ```

- Rules inspect IMF via `ImfRuleExpression` or sandboxed/admin-gated evaluators.
- Operator Admin UI authors a structured `ui_model`; server compiles nested `IF(...)` into `el_chain`. Runtime executes EL only; `ui_model` is for round-trip editing.
- One reusable bridge: `CamelGenericNode` invokes `direct:<nodeId>` and merges the response patch into IMF.

---

## Data & transport plane (Camel 4)

Each task is a declarative YAML route on a fixed pipeline:

```mermaid
flowchart LR
  IMF["ImfContext"]
  TO["1. TO map<br/>IMF → wire"]
  Auth["2. Auth<br/>cred:alias"]
  Conn["3. Connector<br/>http / ftp / …"]
  FROM["4. FROM map<br/>wire → patch"]
  Merge["merge → enrichedData"]

  IMF --> TO --> Auth --> Conn --> FROM --> Merge
```

1. **TO** — map IMF → wire format (JOLT by default; JSONata / FreeMarker / JAVA SPI optional)
2. **Auth** — resolve `{{cred:alias}}` or attach cached Bearer/session tokens (`{{oauth:<authNodeId>}}`)
3. **Connector** — `http`, `ftp`/`sftp`, `jdbc`, `kafka` with timeouts, retries, pooling
4. **FROM** — map response → canonical patch → deep-merge into `enrichedData`

---

## Security

### Outbound (config plane)

- Credentials in `external_credential`, AES-256 via Jasypt; master key `JASYPT_ENCRYPTOR_PASSWORD`
- Routes use `{{cred:alias}}` — plaintext never in YAML or mappings
- OAuth2 / custom login tokens cached in Redis until expiry

### Inbound (guardrails)

- JWT (or mTLS) + workflow scope `workflow:{id}:execute`
- Admin APIs require `ROLE_ADMIN`
- Bucket4j rate limits and `Idempotency-Key` replay cache in Redis
- Payload validated against JSON Schema before IMF creation
- Publishing EL / Camel YAML requires admin RBAC

### Operator Admin UI

Surfaces for operators/admins (not business BPM): decision-matrix editor, integrations catalog, write-only credential vault. Extends `/api/v1/admin/**`.

---

## Observability

| Signal | Mechanism |
|--------|-----------|
| Correlation | `transactionId` / `traceId` on every log line and span; `taskId` / `spanId` per node |
| Traces | Micrometer OTel → OTLP (e.g. Grafana Tempo) |
| Logs | Structured JSON; `%maskedMsg` redacts secrets / Bearer / ENC |
| Audit | `workflow_execution_audit` via `JpaAuditSink` (masking applied) |

---

## Hot-reload

```mermaid
flowchart TB
  Admin["Operator Admin UI / Admin API"]
  Validate["VALIDATE<br/>EL · uiModel · JSON Schema · Camel YAML · mappings"]
  Config["CONFIG PLANE<br/>Persist PostgreSQL (+ workflow_revision)<br/>HotReloadService.refresh() · Redis beeflow:config:reload"]
  Local["local: reload routes → workflows"]
  Peers["peers: poll fallback (reload-ms)"]

  Admin -->|"PUT/POST /api/v1/admin/..."| Validate
  Validate --> Config
  Config --> Local
  Config --> Peers
```

Routes reload before workflows so referenced `nodeId`s exist in `FlowBus`. Polling (`beeflow.reload-ms`, default 5s) covers missed pub/sub messages.

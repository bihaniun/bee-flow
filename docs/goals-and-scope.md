# Goals & Scope

Why BeeFlow exists, what success looks like, and what is in or out of scope.

BeeFlow is a **metadata-driven** workflow and integration engine: versioned config in PostgreSQL, hot-reload without app redeploy for routine changes. Design: [`arch.md`](./arch.md). Usage: [`developer-guide.md`](./developer-guide.md).

---

## Purpose

Enable teams to define, secure, and operate cross-system workflows (REST, FTP/SFTP, JDBC, Kafka, …) via **versioned metadata** — without application code changes or redeploys for new workflows, rules, credentials, or mappings.

---

## Goals

| ID | Goal | Outcome |
|----|------|---------|
| **G1** | Config-time extensibility | Workflows, branches, mappings, endpoints, and credentials ship without an app deploy |
| **G2** | Deterministic orchestration | Serial and parallel paths with runtime branching over a shared IMF |
| **G3** | Transport / transform separation | Connectors independent of mappings; mappings independent of protocol |
| **G4** | Operability | Hot-reload, per-run audit, end-to-end correlation (trace + structured logs) |
| **G5** | Self-hosted security | Credential vault, token cache, inbound authz without mandatory cloud SaaS |

**Clarifications**

- “No code / no redeploy” means no app source change or release for routine config. Admin approval of LiteFlow EL, Camel YAML, and mappings is still expected.
- Cloud-agnostic means it runs on commodity JVM/K8s/VM without required proprietary services — not that every cloud secret/IdP store is abstracted in v1.

---

## Non-goals

| ID | Non-goal | Rationale |
|----|----------|-----------|
| **NG1** | Full BPM / human-task suite | No BPMN designer or case management in v1. Operator Admin UI (decision matrix + integrations) is allowed and is not a BPM suite |
| **NG2** | Enterprise ESB / API gateway | Ingress is guarded workflow invocation, not full API lifecycle management |
| **NG3** | Required cloud KMS / Vault / IdP | Optional later; v1 is PostgreSQL + Jasypt + Redis + JWT/mTLS |
| **NG4** | Untrusted scripting as primary authoring | Prefer declarative transforms (JOLT / JSONata / FreeMarker); scripts are sandboxed and admin-gated |
| **NG5** | Analytics / warehouse platform | IMF and audit support operational tracing, not BI |

---

## In scope (v1)

- Sync orchestration on the **control plane** (LiteFlow): serial (`THEN`), parallel (`WHEN`), branching (`IF` / `SWITCH` / rule nodes)
- Shared **IMF** (`ImfContext`): immutable `requestData`, mutable `enrichedData`, header metadata, audit trail; join key `nodeId`
- Declarative **TO** / **FROM** mappings on the **data & transport plane** (Camel 4), decoupled from connectors
- Camel connectors (HTTP, FTP/SFTP, JDBC, Kafka) with retries, timeouts, pooling, circuit breaking as configured
- **Config plane**: hot-reload of workflows, routes, mappings, credentials from PostgreSQL; Redis for sessions, rate limits, idempotency, and reload pub/sub
- Outbound credential resolution and OAuth2/custom session caching
- **Guardrails**: JWT and/or mTLS, workflow RBAC, rate limiting, idempotency, JSON Schema validation
- Observability: OpenTelemetry traces + structured JSON logs
- Operator Admin UI: decision-matrix authoring → LiteFlow EL; integrations catalog; write-only credential vault

**Score convention (not a first-class type):** tasks may write numerics under `enrichedData.scores.<key>`; gates compare paths with `ImfRuleExpression`. No weighted merge or auto-ranking of parallel branch scores in v1.

## Out of scope (v1)

- BPMN / business-user low-code canvas (operator decision matrix is in scope)
- Per-workflow custom Java nodes as the normal extension path
- Long-running human approvals / case management
- Multi-tenant hard isolation productization
- Mandating Vault, cloud KMS, or hosted IdP
- Replacing a full APM or SIEM
- First-class score objects, weighted multi-dimensional scoring, or ML ranking

---

## Constraints

| Constraint | Choice |
|------------|--------|
| Runtime | JVM / Spring Boot |
| Guardrails | JWT/mTLS, RBAC, Bucket4j, idempotency, JSON Schema |
| Control plane | LiteFlow |
| Data & transport plane | Apache Camel 4 |
| Config plane | PostgreSQL (+ Jasypt credentials) · Redis (sessions, limits, pub/sub) |
| Observability | OTLP → Grafana stack (Tempo, Loki) |
| Deployment | Runnable without proprietary cloud lock-in |

---

## Success signals

- New integration path (workflow + mappings + credentials) goes live via config/admin approval without an app release
- Parallel branches share one IMF safely; outcomes visible in audit/trace
- Credential or mapping rotation does not require redeploying the binary
- One `transactionId` / `traceId` correlates logs and spans across LiteFlow and Camel
- Duplicate `Idempotency-Key` does not re-execute side-effecting tasks
- Operator can change a score gate in the decision matrix and publish without an app release

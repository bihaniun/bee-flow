import { afterEach, describe, expect, it, vi } from "vitest";
import { adminClient, ApiError, assembleUiModel } from "./adminClient";
import {
  clearAdminToken,
  decodeJwtClaims,
  getAdminToken,
  setAdminToken,
} from "./authStore";
import { insertCredentialHeaderStep } from "../pages/IntegrationDetailPage";
import {
  buildRequestSchemaFromGlobal,
  generateStarterJolt,
  isOrderingOpIncompatible,
} from "../components/ImfFieldPicker";

describe("assembleUiModel", () => {
  it("wraps stages for compile/publish payload", () => {
    const stages = [
      {
        type: "serial" as const,
        tasks: [{ nodeId: "task_a", type: "integration" }],
      },
      {
        type: "matrix" as const,
        rows: [
          { path: "enrichedData.scores.a", op: "gte", value: 10, goto: "b" },
          { op: "default", goto: "c" },
        ],
      },
    ];
    expect(assembleUiModel(stages)).toEqual({ stages });
  });
});

describe("authStore & runtime Bearer auth", () => {
  afterEach(() => {
    clearAdminToken();
    vi.restoreAllMocks();
  });

  it("stores and clears runtime admin tokens and decodes JWT claims", () => {
    const payload = btoa(JSON.stringify({ sub: "alice", exp: 2000000000 }))
      .replace(/\+/g, "-")
      .replace(/\//g, "_")
      .replace(/=+$/, "");
    const fakeJwt = `eyJhbGciOiJIUzI1NiJ9.${payload}.sig`;

    setAdminToken(fakeJwt);
    expect(getAdminToken()).toBe(fakeJwt);
    expect(decodeJwtClaims(fakeJwt)).toEqual({ sub: "alice", exp: 2000000000 });

    clearAdminToken();
    expect(getAdminToken()).toBeNull();
  });

  it("sends Authorization header from authStore and clears token on 401", async () => {
    setAdminToken("my-runtime-jwt");
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ message: "Unauthorized" }), {
        status: 401,
        headers: { "content-type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(adminClient.listWorkflows()).rejects.toBeInstanceOf(ApiError);
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/admin/workflows",
      expect.objectContaining({
        headers: expect.objectContaining({
          Authorization: "Bearer my-runtime-jwt",
        }),
      }),
    );
    expect(getAdminToken()).toBeNull();
  });
});

describe("insertCredentialHeaderStep", () => {
  it("inserts a valid Camel setHeader step into steps instead of a YAML comment", () => {
    const yaml = `- route:
    from:
      uri: direct:task_api
      steps:
        - to:
            uri: https://example.com
`;
    const updated = insertCredentialHeaderStep(yaml, "bureau-key", "X-Api-Key");
    expect(updated).toContain("- setHeader:");
    expect(updated).toContain("name: X-Api-Key");
    expect(updated).toContain('constant: "{{cred:bureau-key}}"');
    expect(updated).not.toContain("# auth:");
  });
});

describe("execution audit client", () => {
  afterEach(() => {
    clearAdminToken();
    vi.restoreAllMocks();
  });

  it("encodes workflowId, status, page, and size query params", async () => {
    setAdminToken("admin-tok");
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(
        JSON.stringify({
          items: [],
          page: 1,
          size: 20,
          totalElements: 0,
          totalPages: 0,
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await adminClient.listExecutions({
      workflowId: "loan",
      status: "SUCCESS",
      page: 1,
      size: 20,
    });
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/admin/executions?workflowId=loan&status=SUCCESS&page=1&size=20",
      expect.any(Object),
    );
  });

  it("calls lifecycle endpoints (publish, revisions, rollback)", async () => {
    setAdminToken("admin-tok");
    const fetchMock = vi.fn().mockImplementation(
      () =>
        Promise.resolve(
          new Response("[]", {
            status: 200,
            headers: { "content-type": "application/json" },
          }),
        ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await adminClient.publishWorkflow("loan", "1");
    await adminClient.listRevisions("loan", "1");
    await adminClient.rollbackWorkflow("loan", "1", 2);

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/workflows/loan/versions/1/publish",
      expect.objectContaining({ method: "POST" }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      "/api/v1/admin/workflows/loan/versions/1/revisions",
      expect.any(Object),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      3,
      "/api/v1/admin/workflows/loan/versions/1/rollback/2",
      expect.objectContaining({ method: "POST" }),
    );
  });
});

describe("global IMF schema helpers and client", () => {
  afterEach(() => {
    clearAdminToken();
    vi.restoreAllMocks();
  });

  it("calls imf-schema and extensions endpoints", async () => {
    setAdminToken("admin-tok");
    const fetchMock = vi.fn().mockImplementation(() =>
      Promise.resolve(
        new Response("{}", {
          status: 200,
          headers: { "content-type": "application/json" },
        }),
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await adminClient.getImfSchema();
    await adminClient.getImfSchemaPaths();
    await adminClient.putImfSchema({
      schemaJson: '{"type":"object"}',
      description: "v1",
    });
    await adminClient.rollbackImfSchema(1);
    await adminClient.getExtensions();

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      "/api/v1/admin/imf-schema",
      expect.any(Object),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      "/api/v1/admin/imf-schema/paths",
      expect.any(Object),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      3,
      "/api/v1/admin/imf-schema",
      expect.objectContaining({ method: "PUT" }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      4,
      "/api/v1/admin/imf-schema/rollback/1",
      expect.objectContaining({ method: "POST" }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      5,
      "/api/v1/admin/extensions",
      expect.any(Object),
    );
  });

  it("generates starter JOLT specs for TO and FROM directions", () => {
    const toSpec = JSON.parse(
      generateStarterJolt("TO", [
        "requestData.customerId",
        "enrichedData.scores.bureau",
      ]),
    ) as [{ operation: string; spec: Record<string, unknown> }];
    expect(toSpec[0].operation).toBe("shift");
    expect(toSpec[0].spec).toEqual({
      requestData: { customerId: "customerId" },
      enrichedData: { scores: { bureau: "bureau" } },
    });

    const fromSpec = JSON.parse(
      generateStarterJolt("FROM", ["enrichedData.scores.bureau"]),
    ) as [{ operation: string; spec: Record<string, unknown> }];
    expect(fromSpec[0].spec).toEqual({ bureau: "scores.bureau" });
  });

  it("detects ordering operator incompatibility with non-numeric schema fields", () => {
    const strField = {
      path: "enrichedData.customer.name",
      root: "ENRICHED" as const,
      type: "string",
      description: null,
      enumValues: [],
    };
    const intField = {
      path: "enrichedData.scores.bureau",
      root: "ENRICHED" as const,
      type: "integer",
      description: null,
      enumValues: [],
    };

    expect(isOrderingOpIncompatible("gte", strField)).toBe(true);
    expect(isOrderingOpIncompatible("eq", strField)).toBe(false);
    expect(isOrderingOpIncompatible("gte", intField)).toBe(false);
  });

  it("builds workflow request schema from global IMF requestData properties", () => {
    const globalSchema = JSON.stringify({
      type: "object",
      properties: {
        requestData: {
          type: "object",
          properties: {
            customerId: { type: "string" },
            amount: { type: "number" },
          },
        },
      },
    });
    const wfSchema = JSON.parse(
      buildRequestSchemaFromGlobal(globalSchema, ["customerId"]),
    ) as { required: string[]; properties: Record<string, unknown> };

    expect(wfSchema.required).toEqual(["customerId"]);
    expect(wfSchema.properties).toHaveProperty("customerId");
    expect(wfSchema.properties).toHaveProperty("amount");
  });
});

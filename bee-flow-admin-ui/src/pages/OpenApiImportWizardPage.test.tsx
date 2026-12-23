// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { adminClient, ApiError, type DraftBundle } from "../api/adminClient";
import DraftBundleReview from "../components/DraftBundleReview";
import { setAdminToken, clearAdminToken } from "../api/authStore";
import IntegrationDetailPage from "./IntegrationDetailPage";
import OpenApiImportWizardPage from "./OpenApiImportWizardPage";

const fixtureBundle: DraftBundle = {
  schemaVersion: "draft_bundle_v1",
  warnings: ["operation has no request body"],
  suggestedNodeId: "task_petstore_createPet",
  route: {
    nodeId: "task_petstore_createPet",
    routeYaml: "- route:\n    id: task_petstore_createPet\n",
  },
  credential: {
    alias: "petstore-apiKey",
    metadata: { type: "apiKey" },
    placeholderOnly: true,
  },
  toMapping: {
    mappingId: "to-task_petstore_createPet",
    engine: "JOLT",
    spec: [{ operation: "shift", spec: { id: "petId" } }],
  },
  fromMapping: {
    mappingId: "from-task_petstore_createPet",
    engine: "JOLT",
    spec: [{ operation: "shift", spec: { name: "petName" } }],
  },
  validation: {
    requestJsonSchema: { type: "object" },
    notes: ["id is required"],
  },
  llm: { used: false, model: null, backend: null },
};

describe("adminClient OpenAPI draft methods", () => {
  afterEach(() => {
    clearAdminToken();
    vi.restoreAllMocks();
  });

  it("exposes parse, propose, and settings client methods", () => {
    expect(typeof adminClient.parseOpenApiFile).toBe("function");
    expect(typeof adminClient.parseOpenApi).toBe("function");
    expect(typeof adminClient.draftFromOpenApi).toBe("function");
    expect(typeof adminClient.getDraftAssistSettings).toBe("function");
    expect(typeof adminClient.putDraftAssistSettings).toBe("function");
  });

  it("parseOpenApi posts JSON url body", async () => {
    setAdminToken("admin-tok");
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ operations: [], warnings: [] }), {
        status: 200,
        headers: { "content-type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    await adminClient.parseOpenApi({ url: "https://example.com/openapi.json" });

    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/admin/integrations/openapi/parse",
      expect.objectContaining({
        method: "POST",
        body: JSON.stringify({ url: "https://example.com/openapi.json" }),
      }),
    );
  });

  it("parseOpenApiFile posts multipart file without JSON content-type", async () => {
    setAdminToken("admin-tok");
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ operations: [], warnings: [] }), {
        status: 200,
        headers: { "content-type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const file = new File(['{"openapi":"3.0.0"}'], "openapi.json", {
      type: "application/json",
    });

    await adminClient.parseOpenApiFile(file);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(init.body).toBeInstanceOf(FormData);
    expect((init.body as FormData).get("file")).toBe(file);
    const headers = init.headers as Record<string, string>;
    expect(headers["Content-Type"]).toBeUndefined();
  });
});

describe("DraftBundleReview", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("renders route YAML, TO/FROM specs, and warnings", () => {
    render(<DraftBundleReview bundle={fixtureBundle} onApply={vi.fn()} />);

    expect(screen.getByText(/id: task_petstore_createPet/)).toBeInTheDocument();
    expect(screen.getByText(/petId/)).toBeInTheDocument();
    expect(screen.getByText(/petName/)).toBeInTheDocument();
    expect(
      screen.getByText("operation has no request body"),
    ).toBeInTheDocument();
  });

  it("Apply calls onApply once with the bundle and does not save", () => {
    const onApply = vi.fn();
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const putRoute = vi.spyOn(adminClient, "putRoute");
    const putMapping = vi.spyOn(adminClient, "putMapping");
    const putCredential = vi.spyOn(adminClient, "putCredential");

    render(<DraftBundleReview bundle={fixtureBundle} onApply={onApply} />);
    fireEvent.click(screen.getByRole("button", { name: "Apply" }));

    expect(onApply).toHaveBeenCalledTimes(1);
    expect(onApply).toHaveBeenCalledWith(fixtureBundle);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(putRoute).not.toHaveBeenCalled();
    expect(putMapping).not.toHaveBeenCalled();
    expect(putCredential).not.toHaveBeenCalled();
  });
});

describe("OpenApiImportWizardPage propose source", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("proposes the last parsed URL instead of a leftover spec paste", async () => {
    vi.spyOn(adminClient, "parseOpenApi").mockImplementation(async (body) => {
      if (body.url) {
        return {
          operations: [
            {
              method: "GET",
              path: "/from-url",
              operationId: "urlOp",
              summary: "from url",
            },
          ],
          warnings: [],
        };
      }
      return {
        operations: [
          {
            method: "POST",
            path: "/from-spec",
            operationId: "specOp",
            summary: "from spec",
          },
        ],
        warnings: [],
      };
    });
    const draftFromOpenApi = vi
      .spyOn(adminClient, "draftFromOpenApi")
      .mockResolvedValue(fixtureBundle);

    render(
      <MemoryRouter>
        <OpenApiImportWizardPage />
      </MemoryRouter>,
    );

    fireEvent.change(screen.getByLabelText("Or paste spec JSON"), {
      target: { value: '{"openapi":"3.0.0","info":{"title":"pasted"}}' },
    });
    fireEvent.click(screen.getByRole("button", { name: "Parse" }));
    expect(await screen.findByText(/POST \/from-spec/)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText("Spec URL"), {
      target: { value: "https://example.com/openapi.json" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Parse" }));
    expect(await screen.findByText(/GET \/from-url/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole("radio"));
    fireEvent.click(screen.getByRole("button", { name: "Propose" }));

    await waitFor(() => {
      expect(draftFromOpenApi).toHaveBeenCalledTimes(1);
    });
    expect(draftFromOpenApi).toHaveBeenCalledWith(
      expect.objectContaining({
        url: "https://example.com/openapi.json",
        method: "GET",
        path: "/from-url",
      }),
    );
    const proposeBody = draftFromOpenApi.mock.calls[0][0];
    expect(proposeBody.spec).toBeUndefined();
  });
});

function stubDetailLoads() {
  vi.spyOn(adminClient, "listCredentials").mockResolvedValue([]);
  vi.spyOn(adminClient, "listAuthOperations").mockResolvedValue([]);
  vi.spyOn(adminClient, "getImfSchemaPaths").mockResolvedValue([]);
  vi.spyOn(adminClient, "getExtensions").mockResolvedValue({
    mappingEngines: ["JOLT", "JAVA"],
    javaTransformers: [],
    javaPredicates: [],
  });
}

function renderDetail(nodeId: string) {
  return render(
    <MemoryRouter initialEntries={[`/integrations/${nodeId}`]}>
      <Routes>
        <Route path="/integrations/:nodeId" element={<IntegrationDetailPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("IntegrationDetailPage OpenAPI draft prefill", () => {
  afterEach(() => {
    cleanup();
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  it("loads saved route and auth from GET on a later visit after the draft was consumed", async () => {
    stubDetailLoads();
    sessionStorage.setItem("beeflow.openapiDraft", JSON.stringify(fixtureBundle));
    vi.spyOn(adminClient, "getRoute").mockRejectedValue(
      new ApiError(404, "missing"),
    );
    vi.spyOn(adminClient, "getMapping").mockRejectedValue(
      new ApiError(404, "missing"),
    );

    const first = renderDetail(fixtureBundle.suggestedNodeId);
    expect(
      await screen.findByText("Draft prefilled; save to persist."),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("Route YAML")).toHaveValue(
      fixtureBundle.route.routeYaml,
    );
    first.unmount();
    await Promise.resolve();

    vi.spyOn(adminClient, "getRoute").mockResolvedValue({
      nodeId: fixtureBundle.suggestedNodeId,
      routeYaml: "- route:\n    id: saved-from-server\n",
      enabled: true,
      updatedAt: "2026-01-01T00:00:00Z",
      authConfig: {
        authType: "STATIC",
        credentialAlias: "saved-alias",
      },
    });
    vi.spyOn(adminClient, "getMapping").mockImplementation(async (mappingId) => ({
      mappingId,
      direction: mappingId.startsWith("from-") ? "FROM" : "TO",
      engine: "JOLT",
      spec: mappingId.startsWith("from-") ? '["saved-from"]' : '["saved-to"]',
      updatedAt: "2026-01-01T00:00:00Z",
    }));
    vi.spyOn(adminClient, "listCredentials").mockResolvedValue([
      { alias: "saved-alias", metadata: null, updatedAt: "2026-01-01T00:00:00Z" },
    ]);

    renderDetail(fixtureBundle.suggestedNodeId);

    await waitFor(() => {
      expect(screen.getByLabelText("Route YAML")).toHaveValue(
        "- route:\n    id: saved-from-server\n",
      );
    });
    expect(
      screen.queryByText("Draft prefilled; save to persist."),
    ).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "auth" }));
    expect(screen.getByLabelText("Auth type")).toHaveValue("STATIC");
    expect(screen.getByLabelText("Credential alias")).toHaveValue("saved-alias");
  });
});

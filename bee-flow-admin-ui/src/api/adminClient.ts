import { clearAdminToken, getAdminToken } from "./authStore";

const API_BASE = import.meta.env.VITE_API_BASE ?? "";

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

export type WorkflowStatus = "DRAFT" | "PUBLISHED";

export type WorkflowSummary = {
  workflowId: string;
  version: string;
  enabled: boolean;
  status: WorkflowStatus;
  updatedBy: string | null;
  updatedAt: string;
};

export type WorkflowDetail = {
  workflowId: string;
  version: string;
  elChain: string;
  jsonSchema: string | null;
  uiModel: string | null;
  enabled: boolean;
  status: WorkflowStatus;
  updatedBy: string | null;
  updatedAt: string;
};

export type WorkflowRevisionSummary = {
  revisionNo: number;
  status: WorkflowStatus;
  elChain: string;
  updatedBy: string | null;
  createdAt: string;
};

export type AuthType = "STATIC" | "OAUTH2" | "CUSTOM_LOGIN";

export type OutboundAuthConfig = {
  authType: AuthType;
  credentialAlias: string;
  tokenUri?: string | null;
  grantType?: string | null;
  scopes?: string[] | null;
  loginUrl?: string | null;
  loginMethod?: string | null;
  tokenJsonPath?: string | null;
  expiresInJsonPath?: string | null;
  tokenHeaderName?: string | null;
  skewSeconds?: number;
  headerName?: string;
  valuePrefix?: string;
  staticTtlSeconds?: number;
};

export type RouteSummary = {
  nodeId: string;
  enabled: boolean;
  updatedAt: string;
  authType?: AuthType | null;
};

export type RouteDetail = {
  nodeId: string;
  routeYaml: string;
  enabled: boolean;
  updatedAt: string;
  authConfig?: OutboundAuthConfig | null;
};

export type AuthOperationSummary = {
  nodeId: string;
  authType: AuthType;
  credentialAlias: string;
};

export type MappingSummary = {
  mappingId: string;
  direction: "TO" | "FROM";
  engine: string;
  updatedAt: string;
};

export type MappingDetail = {
  mappingId: string;
  direction: "TO" | "FROM";
  engine: string;
  spec: string;
  updatedAt: string;
};

export type CredentialSummary = {
  alias: string;
  metadata: string | null;
  updatedAt: string;
  usedBy?: string[];
};

export type AuditEntry = {
  nodeId: string;
  status: string;
  latencyMs: number;
  detail: string | null;
};

export type ExecutionAuditSummary = {
  id: number;
  transactionId: string;
  workflowId: string;
  workflowVersion: string;
  callerId: string | null;
  status: string;
  durationMs: number;
  startedAt: string;
  finishedAt: string;
  errorMessage: string | null;
};

export type ExecutionAuditDetail = ExecutionAuditSummary & {
  auditTrail: AuditEntry[];
};

export type ExecutionAuditPage = {
  items: ExecutionAuditSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
};

export type ImfSchemaDetail = {
  configured: boolean;
  schemaJson: string | null;
  description: string | null;
  revisionNo: number;
  updatedBy: string | null;
  updatedAt: string | null;
};

export type ImfSchemaRevisionSummary = {
  revisionNo: number;
  description: string | null;
  updatedBy: string | null;
  createdAt: string;
};

export type ImfFieldDescriptor = {
  path: string;
  root: "REQUEST" | "ENRICHED";
  type: string;
  description: string | null;
  enumValues: (string | number | boolean)[];
};

export type ExtensionsSummary = {
  mappingEngines: string[];
  javaTransformers: string[];
  javaPredicates: string[];
};

export type MatrixRow = {
  path?: string;
  op: string;
  value?: number | string | null;
  goto: string;
};

export type TaskRef = {
  nodeId: string;
  type: string;
  scoreOutputPath?: string | null;
};

export type Stage =
  | { type: "serial" | "parallel"; tasks: TaskRef[] }
  | { type: "matrix"; rows: MatrixRow[] };

export type WorkflowUiModel = {
  stages: Stage[];
};

export type OpenApiOperationSummary = {
  method: string;
  path: string;
  operationId: string;
  summary: string;
};

export type OpenApiParseResponse = {
  operations: OpenApiOperationSummary[];
  warnings: string[];
};

export type DraftBundle = {
  schemaVersion: string;
  warnings: string[];
  suggestedNodeId: string;
  route: { nodeId: string; routeYaml: string };
  credential: {
    alias: string;
    metadata: Record<string, unknown>;
    placeholderOnly: boolean;
  } | null;
  toMapping: { mappingId: string; engine: string; spec: unknown };
  fromMapping: { mappingId: string; engine: string; spec: unknown };
  validation: { requestJsonSchema: unknown; notes: string[] };
  llm: { used: boolean; model: string | null; backend: string | null };
};

export type DraftAssistSettings = {
  errorEnrichedPrefix: string;
  aliasNamingPattern: string;
  nodeIdNamingPattern: string;
  systemOverlay: string | null;
  fewShotExamples: { title: string; toSpec: unknown; fromSpec: unknown }[];
  platformPrompt?: string;
};

export type DraftAssistSettingsUpdate = Omit<DraftAssistSettings, "platformPrompt">;

function authHeaders(): HeadersInit {
  const token = getAdminToken();
  const headers: Record<string, string> = {
    Accept: "application/json",
  };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  return headers;
}

function parseErrorMessage(text: string, fallback: string): string {
  if (!text) return fallback;
  try {
    const parsed = JSON.parse(text) as { message?: string };
    return parsed.message || text;
  } catch {
    return text;
  }
}

async function handleResponse<T>(res: Response): Promise<T> {
  if (res.status === 401) {
    clearAdminToken();
  }
  if (!res.ok) {
    const text = await res.text();
    throw new ApiError(
      res.status,
      parseErrorMessage(text, `${res.status} ${res.statusText}`),
    );
  }
  if (res.status === 204) {
    return undefined as T;
  }
  const contentType = res.headers.get("content-type") ?? "";
  if (!contentType.includes("application/json")) {
    return undefined as T;
  }
  return (await res.json()) as T;
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers: {
      ...authHeaders(),
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...init?.headers,
    },
  });
  return handleResponse<T>(res);
}

async function requestForm<T>(path: string, body: FormData): Promise<T> {
  const res = await fetch(`${API_BASE}${path}`, {
    method: "POST",
    headers: authHeaders(),
    body,
  });
  return handleResponse<T>(res);
}

export const adminClient = {
  listWorkflows: () => request<WorkflowSummary[]>("/api/v1/admin/workflows"),
  getWorkflow: (id: string, version: string) =>
    request<WorkflowDetail>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}`,
    ),
  putWorkflow: (
    id: string,
    version: string,
    body: {
      elChain?: string;
      enabled?: boolean;
      jsonSchema?: string;
      uiModel?: WorkflowUiModel;
      status?: WorkflowStatus;
    },
  ) =>
    request<void>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}`,
      {
        method: "PUT",
        body: JSON.stringify(body),
      },
    ),
  publishWorkflow: (id: string, version: string) =>
    request<void>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}/publish`,
      { method: "POST" },
    ),
  listRevisions: (id: string, version: string) =>
    request<WorkflowRevisionSummary[]>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}/revisions`,
    ),
  rollbackWorkflow: (id: string, version: string, revisionNo: number) =>
    request<void>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}/rollback/${revisionNo}`,
      { method: "POST" },
    ),
  compile: (id: string, version: string, uiModel: WorkflowUiModel) =>
    request<{ elChain: string | null; errors: string[] }>(
      `/api/v1/admin/workflows/${encodeURIComponent(id)}/versions/${encodeURIComponent(version)}/compile`,
      { method: "POST", body: JSON.stringify({ uiModel }) },
    ),
  listRoutes: () => request<RouteSummary[]>("/api/v1/admin/routes"),
  getRoute: (nodeId: string) =>
    request<RouteDetail>(`/api/v1/admin/routes/${encodeURIComponent(nodeId)}`),
  putRoute: (
    nodeId: string,
    body: {
      routeYaml: string;
      enabled?: boolean;
      authConfig?: OutboundAuthConfig | null;
    },
  ) =>
    request<void>(`/api/v1/admin/routes/${encodeURIComponent(nodeId)}`, {
      method: "PUT",
      body: JSON.stringify(body),
    }),
  listAuthOperations: () =>
    request<AuthOperationSummary[]>("/api/v1/admin/auth-operations"),
  listMappings: () => request<MappingSummary[]>("/api/v1/admin/mappings"),
  getMapping: (mappingId: string) =>
    request<MappingDetail>(
      `/api/v1/admin/mappings/${encodeURIComponent(mappingId)}`,
    ),
  putMapping: (
    mappingId: string,
    body: { direction: "TO" | "FROM"; engine: string; spec: string },
  ) =>
    request<void>(`/api/v1/admin/mappings/${encodeURIComponent(mappingId)}`, {
      method: "PUT",
      body: JSON.stringify(body),
    }),
  listCredentials: () =>
    request<CredentialSummary[]>("/api/v1/admin/credentials"),
  putCredential: (
    alias: string,
    body: { plaintext: string; metadata?: string },
  ) =>
    request<void>(`/api/v1/admin/credentials/${encodeURIComponent(alias)}`, {
      method: "PUT",
      body: JSON.stringify(body),
    }),
  credentialUsedBy: (alias: string) =>
    request<{ alias: string; nodeIds: string[] }>(
      `/api/v1/admin/credentials/${encodeURIComponent(alias)}/used-by`,
    ),
  listExecutions: (params?: {
    workflowId?: string;
    status?: string;
    page?: number;
    size?: number;
  }) => {
    const search = new URLSearchParams();
    if (params?.workflowId) search.set("workflowId", params.workflowId);
    if (params?.status) search.set("status", params.status);
    if (params?.page !== undefined) search.set("page", String(params.page));
    if (params?.size !== undefined) search.set("size", String(params.size));
    const qs = search.toString();
    return request<ExecutionAuditPage>(
      `/api/v1/admin/executions${qs ? `?${qs}` : ""}`,
    );
  },
  getExecution: (id: number) =>
    request<ExecutionAuditDetail>(`/api/v1/admin/executions/${id}`),
  getImfSchema: () => request<ImfSchemaDetail>("/api/v1/admin/imf-schema"),
  putImfSchema: (body: { schemaJson: string; description?: string }) =>
    request<void>("/api/v1/admin/imf-schema", {
      method: "PUT",
      body: JSON.stringify(body),
    }),
  getImfSchemaPaths: () =>
    request<ImfFieldDescriptor[]>("/api/v1/admin/imf-schema/paths"),
  listImfSchemaRevisions: () =>
    request<ImfSchemaRevisionSummary[]>("/api/v1/admin/imf-schema/revisions"),
  rollbackImfSchema: (revisionNo: number) =>
    request<void>(`/api/v1/admin/imf-schema/rollback/${revisionNo}`, {
      method: "POST",
    }),
  getExtensions: () => request<ExtensionsSummary>("/api/v1/admin/extensions"),
  parseOpenApiFile: (file: File) => {
    const body = new FormData();
    body.append("file", file);
    return requestForm<OpenApiParseResponse>(
      "/api/v1/admin/integrations/openapi/parse",
      body,
    );
  },
  parseOpenApi: (body: { url?: string; spec?: string }) =>
    request<OpenApiParseResponse>("/api/v1/admin/integrations/openapi/parse", {
      method: "POST",
      body: JSON.stringify(body),
    }),
  draftFromOpenApi: (body: {
    spec?: string;
    url?: string;
    method?: string;
    path?: string;
    operationId?: string;
    instructions?: string;
  }) =>
    request<DraftBundle>("/api/v1/admin/integrations/draft-from-openapi", {
      method: "POST",
      body: JSON.stringify(body),
    }),
  getDraftAssistSettings: () =>
    request<DraftAssistSettings>("/api/v1/admin/draft-assist/settings"),
  putDraftAssistSettings: (body: DraftAssistSettingsUpdate) =>
    request<DraftAssistSettings>("/api/v1/admin/draft-assist/settings", {
      method: "PUT",
      body: JSON.stringify(body),
    }),
};

export function assembleUiModel(stages: Stage[]): WorkflowUiModel {
  return { stages };
}

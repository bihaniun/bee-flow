import { useEffect, useState } from "react";
import { useParams } from "react-router-dom";
import {
  adminClient,
  ApiError,
  type AuthOperationSummary,
  type AuthType,
  type CredentialSummary,
  type ExtensionsSummary,
  type DraftBundle,
  type ImfFieldDescriptor,
  type OutboundAuthConfig,
} from "../api/adminClient";
import JoltEditor from "../components/JoltEditor";
import ProtocolForm, { defaultRouteYaml } from "../components/ProtocolForm";
import {
  defaultAuthRouteYaml,
  insertOauthHeaderStep,
} from "../lib/authRouteYaml";

type Tab = "protocol" | "auth" | "to" | "from";
type AuthMode = "" | AuthType;

const OPENAPI_DRAFT_KEY = "beeflow.openapiDraft";
const DRAFT_PREFILL_MESSAGE = "Draft prefilled; save to persist.";

function mappingSpecText(spec: unknown): string {
  return typeof spec === "string" ? spec : JSON.stringify(spec, null, 2);
}

let strictModeDraft: DraftBundle | null = null;
let strictModeDraftMount = 0;

function readOpenApiDraft(nodeId: string): DraftBundle | null {
  const raw = sessionStorage.getItem(OPENAPI_DRAFT_KEY);
  if (raw) {
    try {
      const bundle = JSON.parse(raw) as DraftBundle;
      if (bundle.suggestedNodeId === nodeId) {
        strictModeDraft = bundle;
        sessionStorage.removeItem(OPENAPI_DRAFT_KEY);
        return bundle;
      }
    } catch {
      sessionStorage.removeItem(OPENAPI_DRAFT_KEY);
      return null;
    }
  }
  if (strictModeDraft?.suggestedNodeId === nodeId) {
    return strictModeDraft;
  }
  return null;
}

export function insertCredentialHeaderStep(
  routeYaml: string,
  alias: string,
  headerName = "Authorization",
): string {
  const placeholder = `{{cred:${alias}}}`;
  if (routeYaml.includes(placeholder)) {
    return routeYaml;
  }
  const stepSnippet =
    `        - setHeader:\n` +
    `            name: ${headerName}\n` +
    `            constant: "${placeholder}"\n`;
  const stepsMatch = routeYaml.match(/^([ \t]*steps:\s*\r?\n)/m);
  if (stepsMatch && stepsMatch.index !== undefined) {
    const insertAt = stepsMatch.index + stepsMatch[0].length;
    return routeYaml.slice(0, insertAt) + stepSnippet + routeYaml.slice(insertAt);
  }
  return `${routeYaml.trimEnd()}\n      steps:\n${stepSnippet}`;
}

function buildAuthConfig(
  mode: AuthMode,
  alias: string,
  headerName: string,
  valuePrefix: string,
  tokenUri: string,
  scopesCsv: string,
  skewSeconds: number,
  loginUrl: string,
  loginMethod: string,
): OutboundAuthConfig | null {
  if (!mode || !alias.trim()) {
    return null;
  }
  const scopes = scopesCsv
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  return {
    authType: mode,
    credentialAlias: alias.trim(),
    headerName: headerName.trim() || "Authorization",
    valuePrefix,
    skewSeconds,
    tokenUri: mode === "OAUTH2" ? tokenUri.trim() : null,
    grantType: mode === "OAUTH2" ? "client_credentials" : null,
    scopes: mode === "OAUTH2" ? scopes : [],
    loginUrl: mode === "CUSTOM_LOGIN" ? loginUrl.trim() : null,
    loginMethod: mode === "CUSTOM_LOGIN" ? loginMethod || "POST" : null,
    tokenJsonPath: mode === "CUSTOM_LOGIN" ? "$.access_token" : null,
    expiresInJsonPath: mode === "CUSTOM_LOGIN" ? "$.expires_in" : null,
  };
}

export default function IntegrationDetailPage() {
  const { nodeId = "" } = useParams();
  const [tab, setTab] = useState<Tab>("protocol");
  const [routeYaml, setRouteYaml] = useState(defaultRouteYaml(nodeId));
  const [enabled, setEnabled] = useState(true);
  const [creds, setCreds] = useState<CredentialSummary[]>([]);
  const [authOps, setAuthOps] = useState<AuthOperationSummary[]>([]);
  const [authMode, setAuthMode] = useState<AuthMode>("");
  const [selectedAlias, setSelectedAlias] = useState("");
  const [headerName, setHeaderName] = useState("Authorization");
  const [valuePrefix, setValuePrefix] = useState("Bearer ");
  const [tokenUri, setTokenUri] = useState("");
  const [scopesCsv, setScopesCsv] = useState("");
  const [skewSeconds, setSkewSeconds] = useState(30);
  const [loginUrl, setLoginUrl] = useState("");
  const [loginMethod, setLoginMethod] = useState("POST");
  const [vendorAuthNodeId, setVendorAuthNodeId] = useState("");
  const [toId, setToId] = useState(`to-${nodeId}`);
  const [fromId, setFromId] = useState(`from-${nodeId}`);
  const [toEngine, setToEngine] = useState("JOLT");
  const [fromEngine, setFromEngine] = useState("JOLT");
  const [toSpec, setToSpec] = useState("[]");
  const [fromSpec, setFromSpec] = useState("[]");
  const [imfFields, setImfFields] = useState<ImfFieldDescriptor[]>([]);
  const [extensions, setExtensions] = useState<ExtensionsSummary>({
    mappingEngines: ["JOLT", "JAVA"],
    javaTransformers: [],
    javaPredicates: [],
  });
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [draftPrefill, setDraftPrefill] = useState(false);

  useEffect(() => {
    const nextToId = `to-${nodeId}`;
    const nextFromId = `from-${nodeId}`;
    const draft = readOpenApiDraft(nodeId);
    const mountId = ++strictModeDraftMount;
    setToId(draft?.toMapping.mappingId || nextToId);
    setFromId(draft?.fromMapping.mappingId || nextFromId);
    setError(null);
    setMessage(null);
    setAuthMode("");
    setSelectedAlias("");
    setVendorAuthNodeId("");
    setDraftPrefill(Boolean(draft));

    if (draft) {
      setRouteYaml(draft.route.routeYaml);
      setToEngine(draft.toMapping.engine || "JOLT");
      setFromEngine(draft.fromMapping.engine || "JOLT");
      setToSpec(mappingSpecText(draft.toMapping.spec));
      setFromSpec(mappingSpecText(draft.fromMapping.spec));
      if (draft.credential?.alias) {
        setSelectedAlias(draft.credential.alias);
      }
    }

    adminClient
      .getRoute(nodeId)
      .then((r) => {
        if (draft) return;
        setRouteYaml(r.routeYaml);
        setEnabled(r.enabled);
        const cfg = r.authConfig;
        if (cfg) {
          setAuthMode(cfg.authType);
          setSelectedAlias(cfg.credentialAlias || "");
          setHeaderName(cfg.headerName || "Authorization");
          setValuePrefix(cfg.valuePrefix ?? "Bearer ");
          setTokenUri(cfg.tokenUri || "");
          setScopesCsv((cfg.scopes || []).join(", "));
          setSkewSeconds(cfg.skewSeconds ?? 30);
          setLoginUrl(cfg.loginUrl || "");
          setLoginMethod(cfg.loginMethod || "POST");
        }
      })
      .catch((err: unknown) => {
        if (err instanceof ApiError && err.status === 404) {
          if (!draft) setRouteYaml(defaultRouteYaml(nodeId));
        } else {
          setError((err as Error).message);
        }
      });

    adminClient
      .getMapping(draft?.toMapping.mappingId || nextToId)
      .then((m) => {
        if (draft) return;
        setToSpec(m.spec);
        setToEngine(m.engine || "JOLT");
      })
      .catch((err: unknown) => {
        if (err instanceof ApiError && err.status === 404) {
          if (!draft) {
            setToSpec("[]");
            setToEngine("JOLT");
          }
        } else {
          setError((err as Error).message);
        }
      });

    adminClient
      .getMapping(draft?.fromMapping.mappingId || nextFromId)
      .then((m) => {
        if (draft) return;
        setFromSpec(m.spec);
        setFromEngine(m.engine || "JOLT");
      })
      .catch((err: unknown) => {
        if (err instanceof ApiError && err.status === 404) {
          if (!draft) {
            setFromSpec("[]");
            setFromEngine("JOLT");
          }
        } else {
          setError((err as Error).message);
        }
      });

    adminClient
      .listCredentials()
      .then(setCreds)
      .catch((err: unknown) => setError((err as Error).message));

    adminClient
      .listAuthOperations()
      .then(setAuthOps)
      .catch(() => setAuthOps([]));

    adminClient
      .getImfSchemaPaths()
      .then(setImfFields)
      .catch(() => setImfFields([]));

    adminClient
      .getExtensions()
      .then(setExtensions)
      .catch(() => undefined);

    return () => {
      queueMicrotask(() => {
        if (strictModeDraftMount === mountId) {
          strictModeDraft = null;
        }
      });
    };
  }, [nodeId]);

  async function saveRoute() {
    setError(null);
    setMessage(null);
    try {
      const authConfig = buildAuthConfig(
        authMode,
        selectedAlias,
        headerName,
        valuePrefix,
        tokenUri,
        scopesCsv,
        skewSeconds,
        loginUrl,
        loginMethod,
      );
      let yaml = routeYaml;
      if (authConfig) {
        yaml = defaultAuthRouteYaml(nodeId);
        setRouteYaml(yaml);
      }
      await adminClient.putRoute(nodeId, {
        routeYaml: yaml,
        enabled,
        authConfig,
      });
      setMessage(authConfig ? "Auth operation saved" : "Route saved");
      const ops = await adminClient.listAuthOperations();
      setAuthOps(ops);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function saveMapping(
    id: string,
    direction: "TO" | "FROM",
    engine: string,
    spec: string,
  ) {
    setError(null);
    setMessage(null);
    try {
      await adminClient.putMapping(id, { direction, engine, spec });
      setMessage(`Saved mapping ${id} (${engine})`);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  function insertCredStep() {
    if (!selectedAlias) return;
    const updated = insertCredentialHeaderStep(
      routeYaml,
      selectedAlias,
      headerName.trim() || "Authorization",
    );
    setRouteYaml(updated);
    setMessage(
      `Inserted setHeader (${headerName.trim() || "Authorization"}: {{cred:${selectedAlias}}}) into route YAML. Click "Save route" to apply.`,
    );
  }

  function insertOauthStep() {
    if (!vendorAuthNodeId) return;
    const updated = insertOauthHeaderStep(
      routeYaml,
      vendorAuthNodeId,
      headerName.trim() || "Authorization",
      valuePrefix,
    );
    setRouteYaml(updated);
    setMessage(
      `Inserted setHeader with {{oauth:${vendorAuthNodeId}}}. Click "Save route" to apply.`,
    );
  }

  return (
    <div>
      <h2>Integration: {nodeId}</h2>
      {error && <p className="error">{error}</p>}
      {draftPrefill && <p className="muted">{DRAFT_PREFILL_MESSAGE}</p>}
      {message && <p>{message}</p>}
      <div className="tabs">
        {(["protocol", "auth", "to", "from"] as Tab[]).map((t) => (
          <button
            key={t}
            type="button"
            className={tab === t ? "active" : ""}
            onClick={() => setTab(t)}
          >
            {t}
          </button>
        ))}
      </div>
      {tab === "protocol" && (
        <>
          <ProtocolForm
            nodeId={nodeId}
            routeYaml={routeYaml}
            enabled={enabled}
            onChange={({ routeYaml: y, enabled: en }) => {
              setRouteYaml(y);
              setEnabled(en);
            }}
          />
          <button type="button" onClick={saveRoute}>
            Save route
          </button>
        </>
      )}
      {tab === "auth" && (
        <div className="panel">
          <p className="muted">
            Auth operation: mint/cache tokens. Vendor mode: bind an auth
            operation via {"{{oauth:}}"} (or legacy {"{{cred:}}"}).
          </p>
          <label>
            Auth type
            <select
              value={authMode}
              onChange={(e) => setAuthMode(e.target.value as AuthMode)}
            >
              <option value="">None (vendor / legacy)</option>
              <option value="STATIC">Static</option>
              <option value="OAUTH2">OAuth2</option>
              <option value="CUSTOM_LOGIN">Custom login</option>
            </select>
          </label>
          {authMode ? (
            <>
              <label>
                Credential alias
                <select
                  value={selectedAlias}
                  onChange={(e) => setSelectedAlias(e.target.value)}
                >
                  <option value="">Select…</option>
                  {creds.map((c) => (
                    <option key={c.alias} value={c.alias}>
                      {c.alias}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Header name
                <input
                  value={headerName}
                  onChange={(e) => setHeaderName(e.target.value)}
                />
              </label>
              <label>
                Value prefix
                <input
                  value={valuePrefix}
                  onChange={(e) => setValuePrefix(e.target.value)}
                />
              </label>
              {authMode === "OAUTH2" && (
                <>
                  <label>
                    Token URI
                    <input
                      value={tokenUri}
                      onChange={(e) => setTokenUri(e.target.value)}
                    />
                  </label>
                  <label>
                    Scopes (comma-separated)
                    <input
                      value={scopesCsv}
                      onChange={(e) => setScopesCsv(e.target.value)}
                    />
                  </label>
                  <label>
                    Skew seconds
                    <input
                      type="number"
                      value={skewSeconds}
                      onChange={(e) =>
                        setSkewSeconds(Number(e.target.value) || 30)
                      }
                    />
                  </label>
                </>
              )}
              {authMode === "CUSTOM_LOGIN" && (
                <>
                  <label>
                    Login URL
                    <input
                      value={loginUrl}
                      onChange={(e) => setLoginUrl(e.target.value)}
                    />
                  </label>
                  <label>
                    Method
                    <select
                      value={loginMethod}
                      onChange={(e) => setLoginMethod(e.target.value)}
                    >
                      <option value="POST">POST</option>
                      <option value="GET">GET</option>
                    </select>
                  </label>
                  <label>
                    Skew seconds
                    <input
                      type="number"
                      value={skewSeconds}
                      onChange={(e) =>
                        setSkewSeconds(Number(e.target.value) || 30)
                      }
                    />
                  </label>
                </>
              )}
              <div className="row" style={{ marginTop: "0.75rem" }}>
                <button type="button" onClick={saveRoute}>
                  Save auth operation
                </button>
              </div>
            </>
          ) : (
            <>
              <label>
                Auth operation
                <select
                  value={vendorAuthNodeId}
                  onChange={(e) => setVendorAuthNodeId(e.target.value)}
                >
                  <option value="">Select…</option>
                  {authOps.map((op) => (
                    <option key={op.nodeId} value={op.nodeId}>
                      {op.nodeId} ({op.authType})
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Header name
                <input
                  value={headerName}
                  onChange={(e) => setHeaderName(e.target.value)}
                />
              </label>
              <label>
                Credential alias (legacy {"{{cred:}}"})
                <select
                  value={selectedAlias}
                  onChange={(e) => setSelectedAlias(e.target.value)}
                >
                  <option value="">Select…</option>
                  {creds.map((c) => (
                    <option key={c.alias} value={c.alias}>
                      {c.alias}
                    </option>
                  ))}
                </select>
              </label>
              <div className="row" style={{ marginTop: "0.75rem" }}>
                <button type="button" onClick={insertOauthStep}>
                  Insert {"{{oauth:authNodeId}}"} header
                </button>
                <button type="button" onClick={insertCredStep}>
                  Insert {"{{cred:alias}}"} header
                </button>
                <button type="button" className="secondary" onClick={saveRoute}>
                  Save route
                </button>
              </div>
            </>
          )}
        </div>
      )}
      {tab === "to" && (
        <JoltEditor
          label="To mapping"
          mappingId={toId}
          direction="TO"
          engine={toEngine}
          engines={extensions.mappingEngines}
          javaTransformers={extensions.javaTransformers}
          imfFields={imfFields}
          spec={toSpec}
          onMappingIdChange={setToId}
          onEngineChange={setToEngine}
          onSpecChange={setToSpec}
          onSave={() => saveMapping(toId, "TO", toEngine, toSpec)}
        />
      )}
      {tab === "from" && (
        <JoltEditor
          label="From mapping"
          mappingId={fromId}
          direction="FROM"
          engine={fromEngine}
          engines={extensions.mappingEngines}
          javaTransformers={extensions.javaTransformers}
          imfFields={imfFields}
          spec={fromSpec}
          onMappingIdChange={setFromId}
          onEngineChange={setFromEngine}
          onSpecChange={setFromSpec}
          onSave={() => saveMapping(fromId, "FROM", fromEngine, fromSpec)}
        />
      )}
    </div>
  );
}

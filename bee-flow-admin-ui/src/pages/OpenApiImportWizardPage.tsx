import { FormEvent, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import {
  adminClient,
  type DraftBundle,
  type OpenApiOperationSummary,
} from "../api/adminClient";
import DraftBundleReview from "../components/DraftBundleReview";

const OPENAPI_DRAFT_KEY = "beeflow.openapiDraft";

type ParseSource =
  | { kind: "file"; spec: string }
  | { kind: "url"; url: string }
  | { kind: "spec"; spec: string };

export default function OpenApiImportWizardPage() {
  const navigate = useNavigate();
  const [url, setUrl] = useState("");
  const [spec, setSpec] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [parseSource, setParseSource] = useState<ParseSource | null>(null);
  const [operations, setOperations] = useState<OpenApiOperationSummary[]>([]);
  const [parseWarnings, setParseWarnings] = useState<string[]>([]);
  const [selectedKey, setSelectedKey] = useState("");
  const [instructions, setInstructions] = useState("");
  const [bundle, setBundle] = useState<DraftBundle | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const selected = operations.find(
    (op) => `${op.method} ${op.path}` === selectedKey,
  );

  async function onParse(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setBundle(null);
    setBusy(true);
    try {
      let result;
      let nextSource: ParseSource;
      if (file) {
        const text = await file.text();
        setSpec(text);
        result = await adminClient.parseOpenApiFile(file);
        nextSource = { kind: "file", spec: text };
      } else if (url.trim()) {
        const parsedUrl = url.trim();
        result = await adminClient.parseOpenApi({ url: parsedUrl });
        nextSource = { kind: "url", url: parsedUrl };
      } else if (spec.trim()) {
        result = await adminClient.parseOpenApi({ spec });
        nextSource = { kind: "spec", spec };
      } else {
        setError("Upload a file, paste a URL, or paste an OpenAPI spec.");
        return;
      }
      setParseSource(nextSource);
      setOperations(result.operations);
      setParseWarnings(result.warnings);
      setSelectedKey("");
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function onPropose() {
    if (!selected || !parseSource) return;
    setError(null);
    setBusy(true);
    try {
      const next = await adminClient.draftFromOpenApi({
        spec: parseSource.kind === "url" ? undefined : parseSource.spec,
        url: parseSource.kind === "url" ? parseSource.url : undefined,
        method: selected.method,
        path: selected.path,
        operationId: selected.operationId,
        instructions: instructions.trim() || undefined,
      });
      setBundle(next);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function onApply(next: DraftBundle) {
    sessionStorage.setItem(OPENAPI_DRAFT_KEY, JSON.stringify(next));
    navigate(`/integrations/${encodeURIComponent(next.suggestedNodeId)}`);
  }

  return (
    <div>
      <h2>Import from OpenAPI</h2>
      <p className="muted">
        Parse a spec, pick an operation, and review a draft. Nothing is saved
        until you confirm on the integration page.{" "}
        <Link to="/integrations">Back to catalog</Link>
      </p>
      {error && <p className="error">{error}</p>}
      <form className="panel" onSubmit={onParse}>
        <label>
          OpenAPI file
          <input
            type="file"
            accept="application/json,.json"
            onChange={(e) => setFile(e.target.files?.[0] ?? null)}
          />
        </label>
        <label>
          Spec URL
          <input
            value={url}
            onChange={(e) => {
              setUrl(e.target.value);
              setFile(null);
            }}
            placeholder="https://example.com/openapi.json"
          />
        </label>
        <label>
          Or paste spec JSON
          <textarea
            rows={8}
            value={spec}
            onChange={(e) => {
              setSpec(e.target.value);
              setFile(null);
            }}
          />
        </label>
        <button type="submit" disabled={busy}>
          Parse
        </button>
      </form>
      {(operations.length > 0 || parseWarnings.length > 0) && (
        <div className="panel">
          <h3>Operations</h3>
          {parseWarnings.length > 0 && (
            <ul>
              {parseWarnings.map((warning) => (
                <li key={warning} className="muted">
                  {warning}
                </li>
              ))}
            </ul>
          )}
          {operations.map((op) => {
            const key = `${op.method} ${op.path}`;
            return (
              <label key={key} className="row">
                <input
                  type="radio"
                  name="operation"
                  checked={selectedKey === key}
                  onChange={() => setSelectedKey(key)}
                />
                <span>
                  {op.method} {op.path}
                  {op.operationId ? ` · ${op.operationId}` : ""}
                  {op.summary ? ` — ${op.summary}` : ""}
                </span>
              </label>
            );
          })}
        </div>
      )}
      {selected && (
        <div className="panel">
          <label>
            Notes (optional)
            <textarea
              rows={3}
              value={instructions}
              onChange={(e) => setInstructions(e.target.value)}
            />
          </label>
          <button type="button" onClick={() => void onPropose()} disabled={busy}>
            Propose
          </button>
        </div>
      )}
      {bundle && <DraftBundleReview bundle={bundle} onApply={onApply} />}
    </div>
  );
}

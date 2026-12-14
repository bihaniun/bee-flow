import { useState } from "react";
import type { ImfFieldDescriptor } from "../api/adminClient";
import { generateStarterJolt } from "./ImfFieldPicker";

type Props = {
  label: string;
  mappingId: string;
  direction: "TO" | "FROM";
  engine: string;
  engines: string[];
  javaTransformers: string[];
  imfFields: ImfFieldDescriptor[];
  spec: string;
  onMappingIdChange: (id: string) => void;
  onEngineChange: (engine: string) => void;
  onSpecChange: (spec: string) => void;
  onSave: () => void;
};

function parseJavaBeanName(spec: string): string {
  try {
    const parsed = JSON.parse(spec) as { bean?: unknown };
    return typeof parsed.bean === "string" ? parsed.bean : "";
  } catch {
    return "";
  }
}

export default function JoltEditor({
  label,
  mappingId,
  direction,
  engine,
  engines,
  javaTransformers,
  imfFields,
  spec,
  onMappingIdChange,
  onEngineChange,
  onSpecChange,
  onSave,
}: Props) {
  const [selectedPaths, setSelectedPaths] = useState<string[]>([]);
  const [showImfRef, setShowImfRef] = useState(true);

  let previewError: string | null = null;
  try {
    if (spec.trim()) JSON.parse(spec);
  } catch (e) {
    previewError = (e as Error).message;
  }

  const normalizedEngine = (engine || "JOLT").toUpperCase();
  const engineOptions = engines.length > 0 ? engines : ["JOLT", "JAVA"];
  const selectableFields =
    direction === "FROM"
      ? imfFields.filter((f) => f.root === "ENRICHED" && f.type !== "object")
      : imfFields.filter((f) => f.type !== "object");

  const currentJavaBean = parseJavaBeanName(spec);

  function togglePath(path: string) {
    setSelectedPaths((prev) =>
      prev.includes(path) ? prev.filter((p) => p !== path) : [...prev, path],
    );
  }

  function applyStarterJolt() {
    onSpecChange(generateStarterJolt(direction, selectedPaths));
  }

  return (
    <div className="panel">
      <h3>
        {label} ({direction})
      </h3>
      <div className="row" style={{ marginBottom: "0.75rem" }}>
        <label style={{ flex: 2, minWidth: "200px" }}>
          Mapping id
          <input
            value={mappingId}
            onChange={(e) => onMappingIdChange(e.target.value)}
          />
        </label>
        <label style={{ flex: 1, minWidth: "140px" }}>
          Engine
          <select
            value={normalizedEngine}
            onChange={(e) => {
              const next = e.target.value;
              onEngineChange(next);
              if (next === "JAVA" && !currentJavaBean) {
                const firstBean = javaTransformers[0] ?? "";
                onSpecChange(JSON.stringify({ bean: firstBean }, null, 2));
              }
            }}
          >
            {engineOptions.map((eng) => (
              <option key={eng} value={eng}>
                {eng}
              </option>
            ))}
          </select>
        </label>
      </div>

      {normalizedEngine === "JAVA" ? (
        <div style={{ marginBottom: "0.75rem" }}>
          <label style={{ display: "block", marginBottom: "0.5rem" }}>
            Allowlisted Java transformer bean
            <select
              value={currentJavaBean}
              onChange={(e) =>
                onSpecChange(JSON.stringify({ bean: e.target.value }, null, 2))
              }
            >
              <option value="">Select registered ImfTransformer bean…</option>
              {javaTransformers.map((b) => (
                <option key={b} value={b}>
                  {b}
                </option>
              ))}
            </select>
          </label>
          {javaTransformers.length === 0 && (
            <p className="muted">
              No <code>ImfTransformer</code> Spring beans are registered on this
              server. See Developer Guide Section 5 to register one.
            </p>
          )}
        </div>
      ) : (
        selectableFields.length > 0 && (
          <div
            style={{
              border: "1px solid var(--line)",
              borderRadius: "8px",
              padding: "0.75rem",
              marginBottom: "0.75rem",
            }}
          >
            <div className="row" style={{ justifyContent: "space-between" }}>
              <strong>
                Global IMF Fields (
                {direction === "FROM"
                  ? "enrichedData targets"
                  : "requestData & enrichedData sources"}
                )
              </strong>
              <div className="row">
                {showImfRef && (
                  <button
                    type="button"
                    className="secondary"
                    disabled={selectedPaths.length === 0}
                    onClick={applyStarterJolt}
                  >
                    Generate starter JOLT ({selectedPaths.length})
                  </button>
                )}
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setShowImfRef((v) => !v)}
                >
                  {showImfRef ? "Hide" : "Show"}
                </button>
              </div>
            </div>
            {showImfRef && (
              <div
                style={{
                  display: "grid",
                  gridTemplateColumns: "repeat(auto-fill, minmax(240px, 1fr))",
                  gap: "0.35rem",
                  marginTop: "0.5rem",
                  maxHeight: "180px",
                  overflowY: "auto",
                }}
              >
                {selectableFields.map((f) => (
                  <label
                    key={f.path}
                    style={{
                      display: "flex",
                      alignItems: "center",
                      gap: "0.4rem",
                      fontSize: "0.88rem",
                    }}
                  >
                    <input
                      type="checkbox"
                      style={{ width: "auto" }}
                      checked={selectedPaths.includes(f.path)}
                      onChange={() => togglePath(f.path)}
                    />
                    <code>{f.path}</code>
                    <span className="muted">({f.type})</span>
                  </label>
                ))}
              </div>
            )}
          </div>
        )
      )}

      <label style={{ display: "block" }}>
        {normalizedEngine === "JAVA" ? "JAVA spec JSON" : "JOLT spec JSON"}
        <textarea
          rows={12}
          value={spec}
          onChange={(e) => onSpecChange(e.target.value)}
          style={{ fontFamily: "monospace", fontSize: "0.9rem" }}
        />
      </label>
      {previewError ? (
        <p className="error">JSON parse: {previewError}</p>
      ) : (
        <p className="muted">Spec JSON parses OK</p>
      )}
      <button type="button" onClick={onSave}>
        Save mapping
      </button>
    </div>
  );
}

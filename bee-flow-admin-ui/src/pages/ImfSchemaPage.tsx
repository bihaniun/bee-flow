import { useCallback, useEffect, useState } from "react";
import {
  adminClient,
  type ImfFieldDescriptor,
  type ImfSchemaRevisionSummary,
} from "../api/adminClient";
import ConfirmModal from "../components/ConfirmModal";

const STARTER_IMF_SCHEMA = JSON.stringify(
  {
    $schema: "http://json-schema.org/draft-07/schema#",
    title: "BeeFlow Canonical IMF",
    type: "object",
    properties: {
      requestData: {
        type: "object",
        properties: {
          customerId: {
            type: "string",
            description: "Unique customer identifier",
          },
          amount: {
            type: "number",
            minimum: 0,
            description: "Requested amount",
          },
          currency: {
            type: "string",
            enum: ["USD", "EUR", "INR"],
          },
        },
      },
      enrichedData: {
        type: "object",
        properties: {
          customer: {
            type: "object",
            properties: {
              id: { type: "string" },
              name: { type: "string" },
              tier: { type: "string" },
            },
          },
          scores: {
            type: "object",
            properties: {
              bureau: {
                type: "integer",
                minimum: 300,
                maximum: 900,
                description: "Credit bureau score",
              },
              customerFit: {
                type: "integer",
                description: "Internal fit score",
              },
            },
          },
          decision: { type: "string" },
        },
      },
    },
  },
  null,
  2,
);

export default function ImfSchemaPage() {
  const [configured, setConfigured] = useState(false);
  const [schemaJson, setSchemaJson] = useState(STARTER_IMF_SCHEMA);
  const [description, setDescription] = useState("");
  const [revisionNo, setRevisionNo] = useState(0);
  const [updatedBy, setUpdatedBy] = useState<string | null>(null);
  const [updatedAt, setUpdatedAt] = useState<string | null>(null);
  const [fields, setFields] = useState<ImfFieldDescriptor[]>([]);
  const [revisions, setRevisions] = useState<ImfSchemaRevisionSummary[]>([]);
  const [rollbackTarget, setRollbackTarget] = useState<number | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    setError(null);
    try {
      const [detail, paths, revs] = await Promise.all([
        adminClient.getImfSchema(),
        adminClient.getImfSchemaPaths(),
        adminClient.listImfSchemaRevisions(),
      ]);
      setConfigured(detail.configured);
      if (detail.configured && detail.schemaJson) {
        try {
          setSchemaJson(JSON.stringify(JSON.parse(detail.schemaJson), null, 2));
        } catch {
          setSchemaJson(detail.schemaJson);
        }
      }
      setDescription(detail.description ?? "");
      setRevisionNo(detail.revisionNo);
      setUpdatedBy(detail.updatedBy);
      setUpdatedAt(detail.updatedAt);
      setFields(paths);
      setRevisions(revs);
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  let parseError: string | null = null;
  try {
    if (schemaJson.trim()) JSON.parse(schemaJson);
  } catch (e) {
    parseError = (e as Error).message;
  }

  function formatJson() {
    setError(null);
    try {
      setSchemaJson(JSON.stringify(JSON.parse(schemaJson), null, 2));
    } catch (e) {
      setError(`Cannot format invalid JSON: ${(e as Error).message}`);
    }
  }

  async function saveSchema() {
    setError(null);
    setMessage(null);
    try {
      await adminClient.putImfSchema({
        schemaJson,
        description: description.trim() || undefined,
      });
      setMessage(
        "Global IMF schema saved and hot-reloaded across workflows and integrations.",
      );
      await loadAll();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function executeRollback(targetRev: number) {
    setRollbackTarget(null);
    setError(null);
    setMessage(null);
    try {
      await adminClient.rollbackImfSchema(targetRev);
      setMessage(`Rolled back global IMF schema to revision #${targetRev}.`);
      await loadAll();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <div>
      <h2>
        Global IMF Schema{" "}
        <span className="muted" style={{ fontSize: "0.9rem" }}>
          {configured
            ? `[rev #${revisionNo}${updatedBy ? ` · by ${updatedBy}` : ""}${updatedAt ? ` · ${updatedAt}` : ""}]`
            : "[not configured yet — using starter template]"}
        </span>
      </h2>
      <p className="muted">
        Define canonical <code>requestData</code> and <code>enrichedData</code>{" "}
        fields once here. Workflows, decision matrices, and integration TO/FROM
        mappings reuse this schema automatically.
      </p>

      {error && <p className="error">{error}</p>}
      {message && <p>{message}</p>}

      <ConfirmModal
        open={rollbackTarget !== null}
        title="Rollback global IMF schema?"
        message={`Restore global IMF schema to revision #${rollbackTarget} and trigger hot-reload?`}
        confirmLabel="Rollback"
        onConfirm={() => {
          if (rollbackTarget !== null) void executeRollback(rollbackTarget);
        }}
        onCancel={() => setRollbackTarget(null)}
      />

      <div className="panel">
        <div className="row" style={{ marginBottom: "0.75rem" }}>
          <button type="button" onClick={() => void saveSchema()}>
            Save &amp; hot-reload schema
          </button>
          <button type="button" className="secondary" onClick={formatJson}>
            Format JSON
          </button>
          <button
            type="button"
            className="secondary"
            onClick={() => setSchemaJson(STARTER_IMF_SCHEMA)}
          >
            Load starter template
          </button>
        </div>
        <label style={{ display: "block", marginBottom: "0.75rem" }}>
          Change description
          <input
            value={description}
            placeholder="e.g. Add bureau score and customer tier fields"
            onChange={(e) => setDescription(e.target.value)}
          />
        </label>
        <label style={{ display: "block" }}>
          IMF JSON Schema (Draft 7)
          <textarea
            rows={18}
            value={schemaJson}
            onChange={(e) => setSchemaJson(e.target.value)}
            style={{ fontFamily: "monospace", fontSize: "0.9rem" }}
          />
        </label>
        {parseError ? (
          <p className="error">JSON parse error: {parseError}</p>
        ) : (
          <p className="muted">JSON syntax OK</p>
        )}
      </div>

      <div className="panel">
        <h3>Extracted Field Catalog ({fields.length} paths)</h3>
        {fields.length === 0 ? (
          <p className="muted">
            Save a valid global IMF schema above to populate reusable paths for
            workflows, decision matrices, and JOLT mappings.
          </p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Root</th>
                <th>Path</th>
                <th>Type</th>
                <th>Description / Enum</th>
              </tr>
            </thead>
            <tbody>
              {fields.map((f) => (
                <tr key={f.path}>
                  <td>{f.root}</td>
                  <td>
                    <code>{f.path}</code>
                  </td>
                  <td>{f.type}</td>
                  <td>
                    {f.description ?? ""}
                    {f.enumValues.length > 0 && (
                      <span className="muted">
                        {f.description ? " · " : ""}enum:{" "}
                        {f.enumValues.join(", ")}
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      {revisions.length > 0 && (
        <div className="panel">
          <h3>Revision History</h3>
          <table>
            <thead>
              <tr>
                <th>Rev</th>
                <th>Description</th>
                <th>Updated by</th>
                <th>Created</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {revisions.map((r) => (
                <tr key={r.revisionNo}>
                  <td>#{r.revisionNo}</td>
                  <td>{r.description ?? "—"}</td>
                  <td>{r.updatedBy ?? "—"}</td>
                  <td>{r.createdAt}</td>
                  <td>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => setRollbackTarget(r.revisionNo)}
                    >
                      Rollback
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

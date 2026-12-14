import { useCallback, useEffect, useState } from "react";
import { useParams } from "react-router-dom";
import {
  adminClient,
  ApiError,
  assembleUiModel,
  type ImfFieldDescriptor,
  type Stage,
  type TaskRef,
  type WorkflowRevisionSummary,
  type WorkflowStatus,
  type WorkflowUiModel,
} from "../api/adminClient";
import ConfirmModal from "../components/ConfirmModal";
import DecisionMatrixGrid from "../components/DecisionMatrixGrid";
import ImfFieldPicker, {
  buildRequestSchemaFromGlobal,
} from "../components/ImfFieldPicker";
import PipelineStrip from "../components/PipelineStrip";

function emptySerial(): Stage {
  return {
    type: "serial",
    tasks: [{ nodeId: "task_", type: "integration", scoreOutputPath: "" }],
  };
}

function emptyParallel(): Stage {
  return {
    type: "parallel",
    tasks: [
      {
        nodeId: "task_a",
        type: "integration",
        scoreOutputPath: "enrichedData.scores.a",
      },
      {
        nodeId: "task_b",
        type: "integration",
        scoreOutputPath: "enrichedData.scores.b",
      },
    ],
  };
}

function emptyMatrix(): Stage {
  return {
    type: "matrix",
    rows: [
      {
        path: "enrichedData.scores.a",
        op: "gte",
        value: 650,
        goto: "task_pass",
      },
      { op: "default", goto: "task_reject" },
    ],
  };
}

export default function WorkflowEditorPage() {
  const { workflowId = "", version = "" } = useParams();
  const [stages, setStages] = useState<Stage[]>([emptySerial()]);
  const [selected, setSelected] = useState(0);
  const [enabled, setEnabled] = useState(true);
  const [status, setStatus] = useState<WorkflowStatus>("DRAFT");
  const [updatedBy, setUpdatedBy] = useState<string | null>(null);
  const [revisions, setRevisions] = useState<WorkflowRevisionSummary[]>([]);
  const [elPreview, setElPreview] = useState<string>("");
  const [errors, setErrors] = useState<string[]>([]);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [confirmPublish, setConfirmPublish] = useState(false);
  const [rollbackTarget, setRollbackTarget] = useState<number | null>(null);
  const [imfFields, setImfFields] = useState<ImfFieldDescriptor[]>([]);
  const [globalSchemaJson, setGlobalSchemaJson] = useState<string | null>(null);
  const [jsonSchema, setJsonSchema] = useState<string>("");
  const [requiredReqFields, setRequiredReqFields] = useState<string[]>([]);
  const [showRawSchema, setShowRawSchema] = useState(false);

  const loadWorkflow = useCallback(async () => {
    setError(null);
    try {
      const [schemaDetail, paths] = await Promise.all([
        adminClient.getImfSchema().catch(() => null),
        adminClient.getImfSchemaPaths().catch(() => []),
      ]);
      setGlobalSchemaJson(schemaDetail?.schemaJson ?? null);
      setImfFields(paths);

      const detail = await adminClient.getWorkflow(workflowId, version);
      setEnabled(detail.enabled);
      setStatus(detail.status);
      setUpdatedBy(detail.updatedBy);
      setJsonSchema(detail.jsonSchema ?? "");
      if (detail.jsonSchema) {
        try {
          const parsedSchema = JSON.parse(detail.jsonSchema) as {
            required?: unknown;
          };
          setRequiredReqFields(
            Array.isArray(parsedSchema.required)
              ? parsedSchema.required.filter(
                  (x): x is string => typeof x === "string",
                )
              : [],
          );
        } catch {
          setRequiredReqFields([]);
        }
      } else {
        setRequiredReqFields([]);
      }
      if (detail.uiModel) {
        const parsed = JSON.parse(detail.uiModel) as WorkflowUiModel;
        if (parsed.stages?.length) {
          setStages(parsed.stages);
          setSelected(0);
        }
      }
      setElPreview(detail.elChain ?? "");
      const revs = await adminClient.listRevisions(workflowId, version);
      setRevisions(revs);
    } catch (err: unknown) {
      if (err instanceof ApiError && err.status === 404) {
        setRevisions([]);
        return;
      }
      setError((err as Error).message);
    }
  }, [workflowId, version]);

  useEffect(() => {
    void loadWorkflow();
  }, [loadWorkflow]);

  const model = assembleUiModel(stages);
  const stage = stages[selected];

  function updateStage(next: Stage) {
    setStages((prev) => prev.map((s, i) => (i === selected ? next : s)));
  }

  async function onCompile() {
    setError(null);
    try {
      const res = await adminClient.compile(workflowId, version, model);
      setErrors(res.errors ?? []);
      setElPreview(res.elChain ?? "");
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function onSaveDraft() {
    setError(null);
    setMessage(null);
    try {
      await adminClient.putWorkflow(workflowId, version, {
        uiModel: model,
        jsonSchema: jsonSchema.trim() ? jsonSchema : undefined,
        enabled,
        status: "DRAFT",
      });
      setMessage("Saved as DRAFT (not active in live traffic until published)");
      await loadWorkflow();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function executePublish() {
    setConfirmPublish(false);
    setError(null);
    setMessage(null);
    try {
      await adminClient.putWorkflow(workflowId, version, {
        uiModel: model,
        jsonSchema: jsonSchema.trim() ? jsonSchema : undefined,
        enabled,
        status: "PUBLISHED",
      });
      setMessage("Published (hot-reload triggered)");
      await onCompile();
      await loadWorkflow();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  const topLevelRequestFields = imfFields.filter(
    (f) => f.root === "REQUEST" && f.path.split(".").length === 2,
  );

  function toggleRequiredRequestField(fieldName: string) {
    const next = requiredReqFields.includes(fieldName)
      ? requiredReqFields.filter((f) => f !== fieldName)
      : [...requiredReqFields, fieldName];
    setRequiredReqFields(next);
    setJsonSchema(buildRequestSchemaFromGlobal(globalSchemaJson, next));
  }

  async function executeRollback(revNo: number) {
    setRollbackTarget(null);
    setError(null);
    setMessage(null);
    try {
      await adminClient.rollbackWorkflow(workflowId, version, revNo);
      setMessage(`Rolled back to revision #${revNo} and published`);
      await loadWorkflow();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <div>
      <h2>
        Workflow {workflowId}@{version}{" "}
        <span className="muted" style={{ fontSize: "0.9rem" }}>
          [{status}
          {updatedBy ? ` · by ${updatedBy}` : ""}]
        </span>
      </h2>
      {error && <p className="error">{error}</p>}
      {message && <p>{message}</p>}
      <div className="panel row">
        <label>
          <input
            type="checkbox"
            checked={enabled}
            onChange={(e) => setEnabled(e.target.checked)}
          />{" "}
          Enabled on publish
        </label>
        <button type="button" className="secondary" onClick={onCompile}>
          Compile preview
        </button>
        <button type="button" className="secondary" onClick={onSaveDraft}>
          Save draft
        </button>
        <button type="button" onClick={() => setConfirmPublish(true)}>
          Publish
        </button>
      </div>

      <ConfirmModal
        open={confirmPublish}
        title="Publish workflow?"
        message={`Publish ${workflowId}@${version} to live traffic and trigger hot-reload across replicas?`}
        confirmLabel="Publish"
        onConfirm={() => void executePublish()}
        onCancel={() => setConfirmPublish(false)}
      />

      <ConfirmModal
        open={rollbackTarget !== null}
        title="Rollback workflow?"
        message={`Restore ${workflowId}@${version} to revision #${rollbackTarget} and publish immediately?`}
        confirmLabel="Rollback"
        onConfirm={() => {
          if (rollbackTarget !== null) void executeRollback(rollbackTarget);
        }}
        onCancel={() => setRollbackTarget(null)}
      />

      <PipelineStrip
        stages={stages}
        selected={selected}
        onSelect={setSelected}
        onAddSerial={() => {
          setStages((s) => [...s, emptySerial()]);
          setSelected(stages.length);
        }}
        onAddParallel={() => {
          setStages((s) => [...s, emptyParallel()]);
          setSelected(stages.length);
        }}
        onAddMatrix={() => {
          setStages((s) => [...s, emptyMatrix()]);
          setSelected(stages.length);
        }}
        onRemove={(index) => {
          setStages((s) => s.filter((_, i) => i !== index));
          setSelected(0);
        }}
      />

      {stage && stage.type !== "matrix" && (
        <div className="panel">
          <h3>Task group ({stage.type})</h3>
          <table>
            <thead>
              <tr>
                <th>nodeId</th>
                <th>type</th>
                <th>scoreOutputPath</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {stage.tasks.map((t, i) => (
                <tr key={i}>
                  <td>
                    <input
                      value={t.nodeId}
                      onChange={(e) => {
                        const tasks = stage.tasks.map((x, j) =>
                          j === i ? { ...x, nodeId: e.target.value } : x,
                        );
                        updateStage({ ...stage, tasks });
                      }}
                    />
                  </td>
                  <td>
                    <select
                      value={t.type}
                      onChange={(e) => {
                        const tasks = stage.tasks.map((x, j) =>
                          j === i ? { ...x, type: e.target.value } : x,
                        );
                        updateStage({ ...stage, tasks });
                      }}
                    >
                      <option value="integration">integration</option>
                      <option value="pure_rule">pure_rule</option>
                    </select>
                  </td>
                  <td>
                    <ImfFieldPicker
                      value={t.scoreOutputPath ?? ""}
                      fields={imfFields}
                      rootFilter="ENRICHED"
                      placeholder="enrichedData.scores.bureau"
                      onChange={(scoreOutputPath) => {
                        const tasks = stage.tasks.map((x, j) =>
                          j === i ? { ...x, scoreOutputPath } : x,
                        );
                        updateStage({ ...stage, tasks });
                      }}
                    />
                  </td>
                  <td>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => {
                        const tasks = stage.tasks.filter((_, j) => j !== i);
                        updateStage({ ...stage, tasks });
                      }}
                    >
                      Remove
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <button
            type="button"
            className="secondary"
            onClick={() => {
              const task: TaskRef = {
                nodeId: "task_",
                type: "integration",
                scoreOutputPath: "",
              };
              updateStage({ ...stage, tasks: [...stage.tasks, task] });
            }}
          >
            Add task
          </button>
        </div>
      )}

      {stage && stage.type === "matrix" && (
        <DecisionMatrixGrid
          rows={stage.rows}
          imfFields={imfFields}
          onChange={(rows) => updateStage({ type: "matrix", rows })}
        />
      )}

      <div className="panel">
        <div className="row" style={{ justifyContent: "space-between" }}>
          <h3 style={{ margin: 0 }}>
            Inbound Request Contract (from Global IMF Schema)
          </h3>
          <button
            type="button"
            className="secondary"
            onClick={() => setShowRawSchema((v) => !v)}
          >
            {showRawSchema ? "Hide raw JSON Schema" : "Edit raw JSON Schema"}
          </button>
        </div>
        {topLevelRequestFields.length > 0 ? (
          <div style={{ marginTop: "0.5rem" }}>
            <p className="muted" style={{ margin: "0 0 0.5rem" }}>
              Select required <code>requestData</code> fields for{" "}
              <code>POST /api/v1/workflows/{workflowId}/execute</code> (inherits
              types from the Global IMF Schema):
            </p>
            <div className="row">
              {topLevelRequestFields.map((f) => {
                const name = f.path.slice("requestData.".length);
                return (
                  <label
                    key={f.path}
                    style={{
                      display: "flex",
                      alignItems: "center",
                      gap: "0.35rem",
                    }}
                  >
                    <input
                      type="checkbox"
                      style={{ width: "auto" }}
                      checked={requiredReqFields.includes(name)}
                      onChange={() => toggleRequiredRequestField(name)}
                    />
                    <code>{name}</code>
                    <span className="muted">({f.type})</span>
                  </label>
                );
              })}
            </div>
          </div>
        ) : (
          <p className="muted" style={{ marginTop: "0.5rem" }}>
            No Global IMF Schema configured yet. Define one under{" "}
            <strong>IMF Schema</strong> to pick reusable request fields, or edit
            raw JSON Schema directly.
          </p>
        )}
        {showRawSchema && (
          <label style={{ display: "block", marginTop: "0.75rem" }}>
            Workflow <code>jsonSchema</code> override
            <textarea
              rows={8}
              value={jsonSchema}
              onChange={(e) => setJsonSchema(e.target.value)}
              style={{ fontFamily: "monospace", fontSize: "0.88rem" }}
            />
          </label>
        )}
      </div>

      {errors.length > 0 && (
        <div className="panel error">
          <strong>Validation</strong>
          <ul>
            {errors.map((e) => (
              <li key={e}>{e}</li>
            ))}
          </ul>
        </div>
      )}

      <div className="panel">
        <h3>Compiled EL</h3>
        <pre className="el">{elPreview || "(compile to preview)"}</pre>
      </div>

      {revisions.length > 0 && (
        <div className="panel">
          <h3>Revision history</h3>
          <table>
            <thead>
              <tr>
                <th>Rev</th>
                <th>Status</th>
                <th>Updated by</th>
                <th>Created</th>
                <th>EL</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {revisions.map((rev) => (
                <tr key={rev.revisionNo}>
                  <td>#{rev.revisionNo}</td>
                  <td>{rev.status}</td>
                  <td>{rev.updatedBy ?? "—"}</td>
                  <td>{rev.createdAt}</td>
                  <td>
                    <code>{rev.elChain}</code>
                  </td>
                  <td>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => setRollbackTarget(rev.revisionNo)}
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

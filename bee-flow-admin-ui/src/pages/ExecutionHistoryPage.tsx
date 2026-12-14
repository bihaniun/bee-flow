import { FormEvent, useCallback, useEffect, useState } from "react";
import {
  adminClient,
  type ExecutionAuditDetail,
  type ExecutionAuditPage,
} from "../api/adminClient";

const PAGE_SIZE = 20;

export default function ExecutionHistoryPage() {
  const [workflowFilter, setWorkflowFilter] = useState("");
  const [statusFilter, setStatusFilter] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<ExecutionAuditPage | null>(null);
  const [selected, setSelected] = useState<ExecutionAuditDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    async (targetPage: number, wf: string, st: string) => {
      setLoading(true);
      setError(null);
      try {
        const res = await adminClient.listExecutions({
          workflowId: wf.trim() || undefined,
          status: st || undefined,
          page: targetPage,
          size: PAGE_SIZE,
        });
        setData(res);
      } catch (e) {
        setError((e as Error).message);
      } finally {
        setLoading(false);
      }
    },
    [],
  );

  useEffect(() => {
    void load(page, workflowFilter, statusFilter);
  }, [load, page]);

  function onFilterSubmit(e: FormEvent) {
    e.preventDefault();
    setPage(0);
    setSelected(null);
    void load(0, workflowFilter, statusFilter);
  }

  async function onInspect(id: number) {
    setError(null);
    try {
      const detail = await adminClient.getExecution(id);
      setSelected(detail);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <div>
      <h2>Execution audit history</h2>
      <p className="muted">
        Persisted workflow execution runs and step-level audit trails (secrets
        and error details are masked).
      </p>
      {error && <p className="error">{error}</p>}

      <form className="panel row" onSubmit={onFilterSubmit}>
        <label>
          Workflow ID
          <input
            value={workflowFilter}
            onChange={(e) => setWorkflowFilter(e.target.value)}
            placeholder="e.g. loan"
          />
        </label>
        <label>
          Status
          <select
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
          >
            <option value="">All</option>
            <option value="SUCCESS">SUCCESS</option>
            <option value="FAILED">FAILED</option>
          </select>
        </label>
        <button type="submit" disabled={loading}>
          {loading ? "Loading…" : "Filter / Refresh"}
        </button>
      </form>

      <div className="panel">
        <table>
          <thead>
            <tr>
              <th>ID</th>
              <th>Transaction ID</th>
              <th>Workflow</th>
              <th>Caller</th>
              <th>Status</th>
              <th>Duration (ms)</th>
              <th>Started</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {data?.items.length === 0 && (
              <tr>
                <td colSpan={8} className="muted">
                  No executions recorded yet.
                </td>
              </tr>
            )}
            {data?.items.map((row) => (
              <tr key={row.id}>
                <td>{row.id}</td>
                <td>
                  <code>{row.transactionId}</code>
                </td>
                <td>
                  {row.workflowId}@{row.workflowVersion}
                </td>
                <td>{row.callerId ?? "—"}</td>
                <td className={row.status === "FAILED" ? "error" : ""}>
                  <strong>{row.status}</strong>
                </td>
                <td>{row.durationMs}</td>
                <td>{row.startedAt}</td>
                <td>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => onInspect(row.id)}
                  >
                    Inspect
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>

        {data && data.totalPages > 1 && (
          <div className="row" style={{ marginTop: "0.75rem" }}>
            <button
              type="button"
              className="secondary"
              disabled={page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
            >
              Previous
            </button>
            <span className="muted">
              Page {data.page + 1} of {data.totalPages} ({data.totalElements}{" "}
              total)
            </span>
            <button
              type="button"
              className="secondary"
              disabled={page + 1 >= data.totalPages}
              onClick={() => setPage((p) => p + 1)}
            >
              Next
            </button>
          </div>
        )}
      </div>

      {selected && (
        <div className="panel">
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h3>
              Execution #{selected.id} — {selected.workflowId}@
              {selected.workflowVersion} ({selected.status})
            </h3>
            <button
              type="button"
              className="secondary"
              onClick={() => setSelected(null)}
            >
              Close
            </button>
          </div>
          <p className="muted">
            Transaction: <code>{selected.transactionId}</code> · Caller:{" "}
            <code>{selected.callerId ?? "—"}</code> · Duration:{" "}
            <strong>{selected.durationMs} ms</strong>
          </p>
          {selected.errorMessage && (
            <p className="error">Error: {selected.errorMessage}</p>
          )}
          <h4>Step audit trail</h4>
          <table>
            <thead>
              <tr>
                <th>#</th>
                <th>Node ID</th>
                <th>Status</th>
                <th>Latency (ms)</th>
                <th>Detail</th>
              </tr>
            </thead>
            <tbody>
              {selected.auditTrail.length === 0 && (
                <tr>
                  <td colSpan={5} className="muted">
                    No step entries recorded.
                  </td>
                </tr>
              )}
              {selected.auditTrail.map((step, idx) => (
                <tr key={idx}>
                  <td>{idx + 1}</td>
                  <td>
                    <code>{step.nodeId}</code>
                  </td>
                  <td>{step.status}</td>
                  <td>{step.latencyMs}</td>
                  <td>
                    <code>{step.detail ?? "—"}</code>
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

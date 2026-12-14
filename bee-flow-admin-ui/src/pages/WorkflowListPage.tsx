import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { adminClient, type WorkflowSummary } from "../api/adminClient";

export default function WorkflowListPage() {
  const [rows, setRows] = useState<WorkflowSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [newId, setNewId] = useState("loan");
  const [newVersion, setNewVersion] = useState("1");

  useEffect(() => {
    adminClient
      .listWorkflows()
      .then(setRows)
      .catch((e: Error) => setError(e.message));
  }, []);

  return (
    <div>
      <h2>Workflows</h2>
      {error && <p className="error">{error}</p>}
      <div className="panel row">
        <label>
          New id
          <input value={newId} onChange={(e) => setNewId(e.target.value)} />
        </label>
        <label>
          Version
          <input
            value={newVersion}
            onChange={(e) => setNewVersion(e.target.value)}
          />
        </label>
        <Link
          to={`/workflows/${encodeURIComponent(newId)}/${encodeURIComponent(newVersion)}`}
        >
          Open editor
        </Link>
      </div>
      <div className="panel">
        <table>
          <thead>
            <tr>
              <th>Workflow</th>
              <th>Version</th>
              <th>Status</th>
              <th>Enabled</th>
              <th>Updated by</th>
              <th>Updated</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={`${r.workflowId}@${r.version}`}>
                <td>
                  <Link
                    to={`/workflows/${encodeURIComponent(r.workflowId)}/${encodeURIComponent(r.version)}`}
                  >
                    {r.workflowId}
                  </Link>
                </td>
                <td>{r.version}</td>
                <td>
                  <strong>{r.status}</strong>
                </td>
                <td>{r.enabled ? "yes" : "no"}</td>
                <td>{r.updatedBy ?? "—"}</td>
                <td>{r.updatedAt}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

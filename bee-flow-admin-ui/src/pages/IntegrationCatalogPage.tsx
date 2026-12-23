import { FormEvent, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { adminClient, type RouteSummary } from "../api/adminClient";

export default function IntegrationCatalogPage() {
  const navigate = useNavigate();
  const [rows, setRows] = useState<RouteSummary[]>([]);
  const [nodeId, setNodeId] = useState("task_");
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    adminClient
      .listRoutes()
      .then(setRows)
      .catch((e: Error) => setError(e.message));
  }, []);

  function onCreate(e: FormEvent) {
    e.preventDefault();
    const trimmed = nodeId.trim();
    if (!trimmed) return;
    navigate(`/integrations/${encodeURIComponent(trimmed)}`);
  }

  return (
    <div>
      <div className="row">
        <h2>Integrations</h2>
        <Link to="/integrations/import-openapi">Import from OpenAPI</Link>
      </div>
      {error && <p className="error">{error}</p>}
      <form className="panel row" onSubmit={onCreate}>
        <label>
          New nodeId
          <input value={nodeId} onChange={(e) => setNodeId(e.target.value)} />
        </label>
        <button type="submit">Open</button>
      </form>
      <div className="panel">
        <table>
          <thead>
            <tr>
              <th>nodeId</th>
              <th>Enabled</th>
              <th>Updated</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.nodeId}>
                <td>
                  <Link to={`/integrations/${encodeURIComponent(r.nodeId)}`}>
                    {r.nodeId}
                  </Link>
                </td>
                <td>{r.enabled ? "yes" : "no"}</td>
                <td>{r.updatedAt}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

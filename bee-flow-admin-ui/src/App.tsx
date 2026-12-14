import { useEffect, useState } from "react";
import { Link, Navigate, Route, Routes } from "react-router-dom";
import {
  clearAdminToken,
  decodeJwtClaims,
  getAdminToken,
  subscribeAuth,
} from "./api/authStore";
import TokenSignIn from "./components/TokenSignIn";
import CredentialVaultPage from "./pages/CredentialVaultPage";
import ExecutionHistoryPage from "./pages/ExecutionHistoryPage";
import ImfSchemaPage from "./pages/ImfSchemaPage";
import IntegrationCatalogPage from "./pages/IntegrationCatalogPage";
import IntegrationDetailPage from "./pages/IntegrationDetailPage";
import WorkflowEditorPage from "./pages/WorkflowEditorPage";
import WorkflowListPage from "./pages/WorkflowListPage";

export default function App() {
  const [token, setToken] = useState<string | null>(() => getAdminToken());

  useEffect(() => subscribeAuth(setToken), []);

  if (!token) {
    return <TokenSignIn onSignedIn={() => setToken(getAdminToken())} />;
  }

  const claims = decodeJwtClaims(token);

  return (
    <div className="layout">
      <nav>
        <h1>BeeFlow Admin</h1>
        <ul>
          <li>
            <Link to="/workflows">Workflows</Link>
          </li>
          <li>
            <Link to="/imf-schema">IMF Schema</Link>
          </li>
          <li>
            <Link to="/integrations">Integrations</Link>
          </li>
          <li>
            <Link to="/credentials">Credentials</Link>
          </li>
          <li>
            <Link to="/executions">Executions</Link>
          </li>
        </ul>
        <div style={{ marginTop: "2rem", fontSize: "0.85rem" }}>
          <p className="muted" style={{ marginBottom: "0.5rem" }}>
            Signed in{claims?.sub ? ` as ${claims.sub}` : ""}
          </p>
          <button
            type="button"
            className="secondary"
            onClick={() => clearAdminToken()}
          >
            Sign out
          </button>
        </div>
      </nav>
      <main>
        <Routes>
          <Route path="/" element={<Navigate to="/workflows" replace />} />
          <Route path="/workflows" element={<WorkflowListPage />} />
          <Route
            path="/workflows/:workflowId/:version"
            element={<WorkflowEditorPage />}
          />
          <Route path="/imf-schema" element={<ImfSchemaPage />} />
          <Route path="/integrations" element={<IntegrationCatalogPage />} />
          <Route
            path="/integrations/:nodeId"
            element={<IntegrationDetailPage />}
          />
          <Route path="/credentials" element={<CredentialVaultPage />} />
          <Route path="/executions" element={<ExecutionHistoryPage />} />
        </Routes>
      </main>
    </div>
  );
}

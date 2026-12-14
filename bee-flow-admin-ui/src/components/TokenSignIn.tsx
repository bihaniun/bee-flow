import { FormEvent, useState } from "react";
import { adminClient, ApiError } from "../api/adminClient";
import { clearAdminToken, setAdminToken } from "../api/authStore";

type Props = {
  onSignedIn: () => void;
};

export default function TokenSignIn({ onSignedIn }: Props) {
  const [token, setToken] = useState("");
  const [showToken, setShowToken] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const cleaned = token.trim().replace(/^Bearer\s+/i, "");
    if (!cleaned) {
      setError("Please enter a Bearer JWT with ROLE_ADMIN.");
      return;
    }
    setError(null);
    setSubmitting(true);
    setAdminToken(cleaned);
    try {
      await adminClient.listWorkflows();
      onSignedIn();
    } catch (err) {
      clearAdminToken();
      if (err instanceof ApiError && err.status === 401) {
        setError("Token was rejected (401 Unauthorized). Check signature and expiry.");
      } else if (err instanceof ApiError && err.status === 403) {
        setError("Token is valid but lacks ROLE_ADMIN (403 Forbidden).");
      } else {
        setError((err as Error).message || "Failed to verify token against server.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div style={{ maxWidth: 480, margin: "4rem auto" }}>
      <div className="panel">
        <h2>BeeFlow Admin Sign In</h2>
        <p className="muted">
          Enter an administrator Bearer JWT (<code>ROLE_ADMIN</code>). The token is kept in{" "}
          <code>sessionStorage</code> for this browser tab only and is never bundled at build time.
        </p>
        {error && <p className="error">{error}</p>}
        <form onSubmit={onSubmit}>
          <label>
            Admin Bearer JWT
            <input
              required
              type={showToken ? "text" : "password"}
              value={token}
              onChange={(e) => setToken(e.target.value)}
              placeholder="eyJhbGciOi..."
              autoComplete="off"
              spellCheck={false}
            />
          </label>
          <div className="row" style={{ marginTop: "0.75rem" }}>
            <label style={{ display: "inline-flex", alignItems: "center", gap: "0.35rem" }}>
              <input
                type="checkbox"
                checked={showToken}
                onChange={(e) => setShowToken(e.target.checked)}
              />
              Show token
            </label>
            <button type="submit" disabled={submitting}>
              {submitting ? "Verifying…" : "Sign in"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}

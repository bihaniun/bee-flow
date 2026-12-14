import { FormEvent, useEffect, useState } from "react";
import { adminClient, type CredentialSummary } from "../api/adminClient";

export default function CredentialVaultPage() {
  const [rows, setRows] = useState<CredentialSummary[]>([]);
  const [alias, setAlias] = useState("");
  const [plaintext, setPlaintext] = useState("");
  const [metadata, setMetadata] = useState('{"type":"apiKey"}');
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  async function refresh() {
    const list = await adminClient.listCredentials();
    setRows(list);
  }

  useEffect(() => {
    refresh().catch((e: Error) => setError(e.message));
  }, []);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      await adminClient.putCredential(alias, {
        plaintext,
        metadata: metadata || undefined,
      });
      setPlaintext("");
      setMessage(`Saved/rotated ${alias}. Plaintext is not shown again.`);
      await refresh();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <div>
      <h2>Credential vault</h2>
      <p className="muted">
        Secrets are write-only. Rotate by overwriting; values are never returned
        by the API.
      </p>
      {error && <p className="error">{error}</p>}
      {message && <p>{message}</p>}
      <form className="panel" onSubmit={onSubmit}>
        <label>
          Alias
          <input
            required
            value={alias}
            onChange={(e) => setAlias(e.target.value)}
          />
        </label>
        <label>
          Plaintext (once)
          <input
            required
            type="password"
            value={plaintext}
            onChange={(e) => setPlaintext(e.target.value)}
            autoComplete="new-password"
          />
        </label>
        <label>
          Metadata JSON
          <input value={metadata} onChange={(e) => setMetadata(e.target.value)} />
        </label>
        <button type="submit">Save / rotate</button>
      </form>
      <div className="panel">
        <table>
          <thead>
            <tr>
              <th>Alias</th>
              <th>Metadata</th>
              <th>Updated</th>
              <th>Used by</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.alias}>
                <td>{r.alias}</td>
                <td>
                  <code>{r.metadata ?? "—"}</code>
                </td>
                <td>{r.updatedAt}</td>
                <td>{(r.usedBy ?? []).join(", ") || "—"}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

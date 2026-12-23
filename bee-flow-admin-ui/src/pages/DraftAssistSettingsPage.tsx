import { useEffect, useState } from "react";
import {
  adminClient,
  type DraftAssistSettings,
  type DraftAssistSettingsUpdate,
} from "../api/adminClient";

type FewShotExample = DraftAssistSettings["fewShotExamples"][number];

export default function DraftAssistSettingsPage() {
  const [errorEnrichedPrefix, setErrorEnrichedPrefix] = useState("");
  const [aliasNamingPattern, setAliasNamingPattern] = useState("");
  const [nodeIdNamingPattern, setNodeIdNamingPattern] = useState("");
  const [systemOverlay, setSystemOverlay] = useState("");
  const [fewShotJson, setFewShotJson] = useState("[]");
  const [platformPrompt, setPlatformPrompt] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let cancelled = false;
    adminClient
      .getDraftAssistSettings()
      .then((settings) => {
        if (cancelled) return;
        setErrorEnrichedPrefix(settings.errorEnrichedPrefix);
        setAliasNamingPattern(settings.aliasNamingPattern);
        setNodeIdNamingPattern(settings.nodeIdNamingPattern);
        setSystemOverlay(settings.systemOverlay ?? "");
        setFewShotJson(JSON.stringify(settings.fewShotExamples ?? [], null, 2));
        setPlatformPrompt(settings.platformPrompt ?? "");
        setLoaded(true);
      })
      .catch((err: Error) => {
        if (!cancelled) setError(err.message);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  async function onSave() {
    if (!loaded) return;
    setError(null);
    setMessage(null);

    let fewShotExamples: FewShotExample[];
    try {
      const parsed = JSON.parse(fewShotJson) as unknown;
      if (!Array.isArray(parsed)) {
        setError("Few-shot examples must be a JSON array.");
        return;
      }
      fewShotExamples = parsed as FewShotExample[];
    } catch (e) {
      setError(`Few-shot examples JSON is invalid: ${(e as Error).message}`);
      return;
    }

    const body: DraftAssistSettingsUpdate = {
      errorEnrichedPrefix,
      aliasNamingPattern,
      nodeIdNamingPattern,
      systemOverlay: systemOverlay.trim() ? systemOverlay : null,
      fewShotExamples,
    };

    setSaving(true);
    try {
      await adminClient.putDraftAssistSettings(body);
      setMessage("Draft assist settings saved.");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSaving(false);
    }
  }

  return (
    <div>
      <h2>Draft assist</h2>
      <p className="muted">
        Org naming prefs and overlay. The platform prompt is read-only.
      </p>
      {error && <p className="error">{error}</p>}
      {message && <p>{message}</p>}

      <form
        className="panel"
        onSubmit={(e) => {
          e.preventDefault();
          void onSave();
        }}
      >
        <label>
          Error enriched prefix
          <input
            value={errorEnrichedPrefix}
            onChange={(e) => setErrorEnrichedPrefix(e.target.value)}
          />
        </label>
        <label>
          Alias naming pattern
          <input
            value={aliasNamingPattern}
            onChange={(e) => setAliasNamingPattern(e.target.value)}
          />
        </label>
        <label>
          Node ID naming pattern
          <input
            value={nodeIdNamingPattern}
            onChange={(e) => setNodeIdNamingPattern(e.target.value)}
          />
        </label>
        <label>
          System overlay
          <textarea
            rows={8}
            value={systemOverlay}
            onChange={(e) => setSystemOverlay(e.target.value)}
          />
        </label>
        <label>
          Few-shot examples (JSON)
          <textarea
            rows={8}
            value={fewShotJson}
            onChange={(e) => setFewShotJson(e.target.value)}
            style={{ fontFamily: "monospace", fontSize: "0.9rem" }}
          />
        </label>
        <button type="submit" disabled={!loaded || saving}>
          Save
        </button>
      </form>

      <div className="panel">
        <h3>Platform prompt</h3>
        <p className="muted">Display only. Operators cannot edit this text.</p>
        <pre>{platformPrompt}</pre>
      </div>

      <div className="panel">
        <h3>Effective prompt preview</h3>
        <p className="muted">Platform</p>
        <pre>{platformPrompt}</pre>
        <p className="muted">Org overlay</p>
        <pre>{systemOverlay}</pre>
      </div>
    </div>
  );
}

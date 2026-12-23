import type { DraftBundle } from "../api/adminClient";

type Props = {
  bundle: DraftBundle;
  onApply: (bundle: DraftBundle) => void;
};

function formatSpec(value: unknown): string {
  if (typeof value === "string") return value;
  return JSON.stringify(value, null, 2);
}

export default function DraftBundleReview({ bundle, onApply }: Props) {
  return (
    <div>
      {bundle.warnings.length > 0 && (
        <div className="panel">
          <h3>Warnings</h3>
          <ul>
            {bundle.warnings.map((warning) => (
              <li key={warning}>{warning}</li>
            ))}
          </ul>
        </div>
      )}
      <div className="panel">
        <h3>Route YAML</h3>
        <pre>{bundle.route.routeYaml}</pre>
      </div>
      <div className="panel">
        <h3>Credential</h3>
        {bundle.credential ? (
          <>
            <p>Alias: {bundle.credential.alias}</p>
            <p className="muted">
              Placeholder only: {bundle.credential.placeholderOnly ? "yes" : "no"}
            </p>
            <pre>{formatSpec(bundle.credential.metadata)}</pre>
          </>
        ) : (
          <p className="muted">No credential suggested.</p>
        )}
      </div>
      <div className="panel">
        <h3>TO mapping</h3>
        <p className="muted">
          {bundle.toMapping.mappingId} · {bundle.toMapping.engine}
        </p>
        <pre>{formatSpec(bundle.toMapping.spec)}</pre>
      </div>
      <div className="panel">
        <h3>FROM mapping</h3>
        <p className="muted">
          {bundle.fromMapping.mappingId} · {bundle.fromMapping.engine}
        </p>
        <pre>{formatSpec(bundle.fromMapping.spec)}</pre>
      </div>
      <div className="panel">
        <h3>Validation</h3>
        <pre>{formatSpec(bundle.validation.requestJsonSchema)}</pre>
        {bundle.validation.notes.length > 0 && (
          <ul>
            {bundle.validation.notes.map((note) => (
              <li key={note}>{note}</li>
            ))}
          </ul>
        )}
      </div>
      <button type="button" onClick={() => onApply(bundle)}>
        Apply
      </button>
    </div>
  );
}

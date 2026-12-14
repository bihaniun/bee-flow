import type { Stage } from "../api/adminClient";

type Props = {
  stages: Stage[];
  selected: number;
  onSelect: (index: number) => void;
  onAddSerial: () => void;
  onAddParallel: () => void;
  onAddMatrix: () => void;
  onRemove: (index: number) => void;
};

export default function PipelineStrip({
  stages,
  selected,
  onSelect,
  onAddSerial,
  onAddParallel,
  onAddMatrix,
  onRemove,
}: Props) {
  return (
    <div className="panel">
      <div className="row" style={{ marginBottom: "0.75rem" }}>
        <strong>Pipeline</strong>
        <button type="button" className="secondary" onClick={onAddSerial}>
          + Serial group
        </button>
        <button type="button" className="secondary" onClick={onAddParallel}>
          + Parallel group
        </button>
        <button type="button" className="secondary" onClick={onAddMatrix}>
          + Score matrix
        </button>
      </div>
      <div className="row">
        {stages.map((s, i) => (
          <button
            key={i}
            type="button"
            className={selected === i ? "active" : "secondary"}
            onClick={() => onSelect(i)}
            style={{ minWidth: "8rem" }}
          >
            {i + 1}. {s.type}
            {s.type !== "matrix" ? ` (${s.tasks.length})` : ` (${s.rows.length})`}
          </button>
        ))}
      </div>
      {stages.length > 0 && (
        <button
          type="button"
          className="secondary"
          style={{ marginTop: "0.75rem" }}
          onClick={() => onRemove(selected)}
        >
          Remove selected stage
        </button>
      )}
    </div>
  );
}

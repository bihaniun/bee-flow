import { useState } from "react";
import type { ImfFieldDescriptor, MatrixRow } from "../api/adminClient";
import ImfFieldPicker, { isOrderingOpIncompatible } from "./ImfFieldPicker";

type Props = {
  rows: MatrixRow[];
  imfFields?: ImfFieldDescriptor[];
  onChange: (rows: MatrixRow[]) => void;
};

export default function DecisionMatrixGrid({
  rows,
  imfFields = [],
  onChange,
}: Props) {
  const [importError, setImportError] = useState<string | null>(null);

  function update(index: number, patch: Partial<MatrixRow>) {
    onChange(rows.map((r, i) => (i === index ? { ...r, ...patch } : r)));
  }

  function addRow() {
    onChange([
      ...rows.filter((r) => r.op !== "default"),
      { path: "enrichedData.scores.x", op: "gte", value: 0, goto: "task_" },
      ...rows.filter((r) => r.op === "default"),
    ]);
  }

  function ensureDefault(next: MatrixRow[]) {
    if (!next.some((r) => r.op === "default")) {
      return [...next, { op: "default", goto: "task_default" }];
    }
    return next;
  }

  return (
    <div className="panel">
      {importError && <p className="error">{importError}</p>}
      <div className="row" style={{ marginBottom: "0.5rem" }}>
        <strong>Decision matrix</strong>
        <button type="button" className="secondary" onClick={addRow}>
          Add row
        </button>
        <button
          type="button"
          className="secondary"
          onClick={() => {
            const blob = new Blob([JSON.stringify(rows, null, 2)], {
              type: "application/json",
            });
            const url = URL.createObjectURL(blob);
            const a = document.createElement("a");
            a.href = url;
            a.download = "matrix.json";
            a.click();
            URL.revokeObjectURL(url);
          }}
        >
          Export JSON
        </button>
        <label className="secondary">
          Import JSON
          <input
            type="file"
            accept="application/json,.json"
            style={{ display: "none" }}
            onChange={async (e) => {
              const file = e.target.files?.[0];
              if (!file) return;
              setImportError(null);
              try {
                const text = await file.text();
                const parsed: unknown = JSON.parse(text);
                if (!Array.isArray(parsed)) {
                  throw new Error("Expected a JSON array of matrix rows");
                }
                onChange(ensureDefault(parsed as MatrixRow[]));
              } catch (err) {
                setImportError(`Invalid matrix JSON: ${(err as Error).message}`);
              } finally {
                e.target.value = "";
              }
            }}
          />
        </label>
      </div>
      <table>
        <thead>
          <tr>
            <th>#</th>
            <th>Path</th>
            <th>Op</th>
            <th>Value</th>
            <th>Goto</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => {
            const matchedField = imfFields.find((f) => f.path === r.path);
            const opWarning =
              r.op !== "default" && isOrderingOpIncompatible(r.op, matchedField);
            return (
              <tr key={i}>
                <td>{i + 1}</td>
                <td>
                  <ImfFieldPicker
                    disabled={r.op === "default"}
                    value={r.path ?? ""}
                    fields={imfFields}
                    placeholder="enrichedData.scores.bureau"
                    onChange={(path) => update(i, { path })}
                  />
                  {opWarning && matchedField && (
                    <small className="error">
                      Operator &apos;{r.op}&apos; requires numeric field (got{" "}
                      {matchedField.type})
                    </small>
                  )}
                </td>
                <td>
                  <select
                    value={r.op}
                    onChange={(e) => update(i, { op: e.target.value })}
                  >
                    <option value="gte">gte</option>
                    <option value="gt">gt</option>
                    <option value="lte">lte</option>
                    <option value="lt">lt</option>
                    <option value="eq">eq</option>
                    <option value="ne">ne</option>
                    <option value="default">default</option>
                  </select>
                </td>
                <td>
                  <input
                    disabled={r.op === "default"}
                    value={r.value ?? ""}
                    onChange={(e) => {
                      const v = e.target.value;
                      const num = Number(v);
                      update(i, {
                        value: v === "" || Number.isNaN(num) ? v : num,
                      });
                    }}
                  />
                </td>
                <td>
                  <input
                    value={r.goto}
                    onChange={(e) => update(i, { goto: e.target.value })}
                  />
                </td>
                <td>
                  {r.op !== "default" && (
                    <button
                      type="button"
                      className="secondary"
                      onClick={() =>
                        onChange(ensureDefault(rows.filter((_, j) => j !== i)))
                      }
                    >
                      Remove
                    </button>
                  )}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

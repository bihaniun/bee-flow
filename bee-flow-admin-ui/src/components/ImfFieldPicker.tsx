import { useId } from "react";
import type { ImfFieldDescriptor } from "../api/adminClient";

const ORDERING_OPS = new Set(["gt", "gte", "lt", "lte"]);

export function isNumericSchemaType(type?: string): boolean {
  return type === "number" || type === "integer";
}

export function isOrderingOpIncompatible(
  op: string,
  field?: ImfFieldDescriptor,
): boolean {
  if (!field) return false;
  if (!ORDERING_OPS.has(op.toLowerCase())) return false;
  return !isNumericSchemaType(field.type);
}

/**
 * Generates a starter JOLT shift specification from selected global IMF paths.
 *
 * - For TO: maps canonical IMF envelope paths (`requestData.*`, `enrichedData.*`) to leaf keys.
 * - For FROM: maps downstream leaf keys into `enrichedData`-relative target paths.
 */
export function generateStarterJolt(
  direction: "TO" | "FROM",
  paths: string[],
): string {
  const cleaned = paths.filter((p) => p.trim().length > 0);
  if (cleaned.length === 0) {
    return "[]";
  }

  const specObj: Record<string, unknown> = {};

  if (direction === "TO") {
    for (const fullPath of cleaned) {
      const segments = fullPath.split(".");
      const leaf = segments[segments.length - 1];
      let cursor = specObj;
      for (let i = 0; i < segments.length - 1; i++) {
        const seg = segments[i];
        if (
          typeof cursor[seg] !== "object" ||
          cursor[seg] === null ||
          Array.isArray(cursor[seg])
        ) {
          cursor[seg] = {};
        }
        cursor = cursor[seg] as Record<string, unknown>;
      }
      cursor[leaf] = leaf;
    }
  } else {
    for (const fullPath of cleaned) {
      const target = fullPath.startsWith("enrichedData.")
        ? fullPath.slice("enrichedData.".length)
        : fullPath;
      const segments = target.split(".");
      const sourceKey = segments[segments.length - 1];
      specObj[sourceKey] = target;
    }
  }

  return JSON.stringify([{ operation: "shift", spec: specObj }], null, 2);
}

/**
 * Builds a workflow-level Draft-7 JSON Schema from the global IMF schema's `requestData` subtree
 * with the specified `requiredFields`.
 */
export function buildRequestSchemaFromGlobal(
  globalSchemaJson: string | null,
  requiredFields: string[],
): string {
  if (!globalSchemaJson) {
    const props: Record<string, unknown> = {};
    for (const f of requiredFields) {
      props[f] = {};
    }
    return JSON.stringify(
      {
        $schema: "http://json-schema.org/draft-07/schema#",
        type: "object",
        properties: props,
        ...(requiredFields.length > 0 ? { required: requiredFields } : {}),
      },
      null,
      2,
    );
  }
  const parsed = JSON.parse(globalSchemaJson) as Record<string, unknown>;
  const props = parsed.properties as Record<string, unknown> | undefined;
  const reqNode =
    (props?.requestData as Record<string, unknown> | undefined) ?? {
      type: "object",
      properties: {},
    };
  const next: Record<string, unknown> = {
    $schema: "http://json-schema.org/draft-07/schema#",
    ...reqNode,
  };
  if (parsed.$defs && !next.$defs) {
    next.$defs = parsed.$defs;
  }
  if (parsed.definitions && !next.definitions) {
    next.definitions = parsed.definitions;
  }
  if (requiredFields.length > 0) {
    next.required = requiredFields;
  } else {
    delete next.required;
  }
  return JSON.stringify(next, null, 2);
}

type Props = {
  value: string;
  onChange: (value: string) => void;
  fields: ImfFieldDescriptor[];
  rootFilter?: "REQUEST" | "ENRICHED";
  disabled?: boolean;
  placeholder?: string;
};

export default function ImfFieldPicker({
  value,
  onChange,
  fields,
  rootFilter,
  disabled,
  placeholder,
}: Props) {
  const listId = useId();
  const visible = rootFilter
    ? fields.filter((f) => f.root === rootFilter)
    : fields;
  const matched = visible.find((f) => f.path === value);

  return (
    <div>
      <input
        list={listId}
        disabled={disabled}
        value={value}
        placeholder={placeholder}
        onChange={(e) => onChange(e.target.value)}
      />
      <datalist id={listId}>
        {visible.map((f) => (
          <option key={f.path} value={f.path}>
            {f.type}
            {f.description ? ` — ${f.description}` : ""}
          </option>
        ))}
      </datalist>
      {matched && (
        <small className="muted" style={{ display: "block", marginTop: "2px" }}>
          type: {matched.type}
          {matched.description ? ` · ${matched.description}` : ""}
        </small>
      )}
    </div>
  );
}

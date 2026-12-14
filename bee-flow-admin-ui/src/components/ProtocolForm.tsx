type Props = {
  nodeId: string;
  routeYaml: string;
  enabled: boolean;
  onChange: (next: { routeYaml: string; enabled: boolean }) => void;
};

export default function ProtocolForm({
  nodeId,
  routeYaml,
  enabled,
  onChange,
}: Props) {
  return (
    <div className="panel">
      <p className="muted">
        Camel YAML must start from <code>direct:{nodeId}</code>. Use{" "}
        <code>{"{{cred:alias}}"}</code> for secrets.
      </p>
      <label>
        Enabled
        <input
          type="checkbox"
          checked={enabled}
          onChange={(e) =>
            onChange({ routeYaml, enabled: e.target.checked })
          }
        />
      </label>
      <label>
        Route YAML
        <textarea
          rows={18}
          value={routeYaml}
          onChange={(e) => onChange({ routeYaml: e.target.value, enabled })}
        />
      </label>
    </div>
  );
}

export function defaultRouteYaml(nodeId: string): string {
  return `- route:
    from:
      uri: direct:${nodeId}
      steps:
        - setBody:
            constant: '{"ok":true}'
        - unmarshal:
            json: {}
`;
}

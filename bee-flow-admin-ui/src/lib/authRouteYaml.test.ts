import { describe, expect, it } from "vitest";
import { defaultAuthRouteYaml, insertOauthHeaderStep } from "./authRouteYaml";

describe("authRouteYaml", () => {
  it("builds auth ensure route yaml", () => {
    expect(defaultAuthRouteYaml("task_auth_bureau")).toContain(
      "ref: authEnsureProcessor",
    );
  });

  it("inserts oauth header without duplicating", () => {
    const base =
      `- route:\n` +
      `    id: task_bureau_get\n` +
      `    from: "direct:task_bureau_get"\n` +
      `    steps:\n` +
      `      - to: "https://example.com"\n`;
    const once = insertOauthHeaderStep(base, "task_auth_bureau");
    expect(once).toContain('constant: "Bearer {{oauth:task_auth_bureau}}"');
    const twice = insertOauthHeaderStep(once, "task_auth_bureau");
    expect(twice).toBe(once);
  });
});

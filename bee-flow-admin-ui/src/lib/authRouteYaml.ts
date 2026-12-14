export function defaultAuthRouteYaml(nodeId: string): string {
  return (
    `- route:\n` +
    `    id: ${nodeId}\n` +
    `    from: "direct:${nodeId}"\n` +
    `    steps:\n` +
    `      - process:\n` +
    `          ref: authEnsureProcessor\n`
  );
}

export function insertOauthHeaderStep(
  routeYaml: string,
  authNodeId: string,
  headerName = "Authorization",
  valuePrefix = "Bearer ",
): string {
  const placeholder = `{{oauth:${authNodeId}}}`;
  const constant = `${valuePrefix}${placeholder}`;
  if (routeYaml.includes(placeholder)) {
    return routeYaml;
  }
  const stepSnippet =
    `        - setHeader:\n` +
    `            name: ${headerName}\n` +
    `            constant: "${constant}"\n`;
  const stepsMatch = routeYaml.match(/^([ \t]*steps:\s*\r?\n)/m);
  if (stepsMatch && stepsMatch.index !== undefined) {
    const insertAt = stepsMatch.index + stepsMatch[0].length;
    return routeYaml.slice(0, insertAt) + stepSnippet + routeYaml.slice(insertAt);
  }
  return `${routeYaml.trimEnd()}\n      steps:\n${stepSnippet}`;
}

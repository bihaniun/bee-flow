package org.ubee.beeflow.engine.draftassist;

import java.util.List;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.camel.route.DbCamelRouteLoader;

class DraftAssemblerRouteYamlLoadTest {

  @Test
  void assemblerYamlLoadsAsCamelDirectRoute() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/pets",
            "listPets",
            "List pets",
            List.of(),
            null,
            List.of(),
            List.of(
                new OperationExtract.SecurityScheme(
                    "api_key", "apiKey", null, "header", "X-API-Key")));
    DraftBundle bundle =
        new DraftAssembler().assemble(extract, DraftAssistPrefs.defaults(), List.of());
    String nodeId = bundle.route().nodeId();

    try (var camel = new DefaultCamelContext()) {
      camel.start();
      new DbCamelRouteLoader(camel).validate(nodeId, bundle.route().routeYaml());
    }
  }
}

package org.ubee.beeflow.engine.camel.route;

import java.util.ArrayList;
import java.util.List;
import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.URISupport;
import org.springframework.stereotype.Component;

/**
 * Loads a Camel YAML route for a node id. The YAML must define exactly one route consuming
 * {@code direct:<nodeId>}; its route id is forced to the node id. The YAML is parsed and validated
 * before the previously loaded route is replaced, so an invalid update leaves it running.
 */
@Component
public class DbCamelRouteLoader {

  private final ModelCamelContext camelContext;

  public DbCamelRouteLoader(CamelContext camelContext) {
    this.camelContext = (ModelCamelContext) camelContext;
  }

  /** Parses and validates route YAML without modifying the running CamelContext. */
  public void validate(String nodeId, String routeYaml) {
    parse(nodeId, routeYaml);
  }

  public synchronized void load(String nodeId, String routeYaml) {
    RouteDefinition route = parse(nodeId, routeYaml);
    RouteDefinition previous = camelContext.getRouteDefinition(nodeId);
    unload(nodeId);
    try {
      camelContext.addRouteDefinition(route);
    } catch (Exception e) {
      unload(nodeId);
      if (previous != null) {
        try {
          camelContext.addRouteDefinition(previous);
        } catch (Exception restoreFailure) {
          e.addSuppressed(restoreFailure);
        }
      }
      throw new IllegalStateException("Failed to start route '" + nodeId + "'", e);
    }
  }

  public synchronized void unload(String nodeId) {
    try {
      if (camelContext.getRoute(nodeId) != null) {
        camelContext.getRouteController().stopRoute(nodeId);
        camelContext.removeRoute(nodeId);
      }
      RouteDefinition definition = camelContext.getRouteDefinition(nodeId);
      if (definition != null) {
        camelContext.removeRouteDefinition(definition);
      }
    } catch (Exception e) {
      throw new IllegalStateException("Failed to unload route '" + nodeId + "'", e);
    }
  }

  private RouteDefinition parse(String nodeId, String routeYaml) {
    List<RouteDefinition> routes = new ArrayList<>();
    try {
      Resource resource = ResourceHelper.fromString(nodeId + ".yaml", routeYaml);
      for (RoutesBuilder builder : PluginHelper.getRoutesLoader(camelContext)
          .findRoutesBuilders(resource)) {
        if (!(builder instanceof RouteBuilder routeBuilder)) {
          throw new IllegalArgumentException("Unsupported routes builder for '" + nodeId + "'");
        }
        routes.addAll(routeBuilder.configureRoutes(camelContext).getRoutes());
      }
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid route YAML for '" + nodeId + "'", e);
    }
    if (routes.size() != 1) {
      throw new IllegalArgumentException(
          "Route YAML for '" + nodeId + "' must define exactly one route, found " + routes.size());
    }
    RouteDefinition route = routes.get(0);
    String fromUri = route.getInput() != null ? route.getInput().getEndpointUri() : null;
    if (fromUri == null || !normalize(fromUri).equals(normalize("direct:" + nodeId))) {
      throw new IllegalArgumentException(
          "Route for '" + nodeId + "' must consume direct:" + nodeId + " but consumes " + fromUri);
    }
    if (route.hasCustomIdAssigned() && !nodeId.equals(route.getId())) {
      throw new IllegalArgumentException(
          "Route for '" + nodeId + "' must have id '" + nodeId + "' but has '" + route.getId() + "'");
    }
    route.setId(nodeId);
    return route;
  }

  private static String normalize(String uri) {
    try {
      return URISupport.normalizeUri(uri);
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid endpoint uri '" + uri + "'", e);
    }
  }
}

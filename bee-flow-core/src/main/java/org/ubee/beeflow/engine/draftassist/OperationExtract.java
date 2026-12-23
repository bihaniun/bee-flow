package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * Parsed single OpenAPI operation, rich enough for deterministic draft assembly:
 * method, path, operationId, summary, parameters, request body schema, responses
 * (including error status schemas), and security schemes.
 */
public record OperationExtract(
    String method,
    String path,
    String operationId,
    String summary,
    List<Parameter> parameters,
    JsonNode requestBodySchema,
    List<Response> responses,
    List<SecurityScheme> securitySchemes) {

  public OperationExtract {
    parameters = parameters == null ? List.of() : List.copyOf(parameters);
    responses = responses == null ? List.of() : List.copyOf(responses);
    securitySchemes = securitySchemes == null ? List.of() : List.copyOf(securitySchemes);
  }

  public record Parameter(String name, String in, boolean required, JsonNode schema) {}

  public record Response(String status, String description, JsonNode schema) {}

  /**
   * OpenAPI security scheme referenced by the operation. {@code type} is the OpenAPI
   * type ({@code apiKey}, {@code http}, {@code oauth2}); {@code scheme} is the HTTP
   * scheme when type is {@code http} ({@code bearer}, {@code basic}).
   */
  public record SecurityScheme(
      String name, String type, String scheme, String in, String parameterName) {}
}

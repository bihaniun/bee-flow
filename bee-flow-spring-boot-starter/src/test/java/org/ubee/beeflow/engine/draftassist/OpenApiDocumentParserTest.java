package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.draftassist.OperationExtract.Parameter;
import org.ubee.beeflow.engine.draftassist.OperationExtract.Response;
import org.ubee.beeflow.engine.draftassist.OperationExtract.SecurityScheme;

class OpenApiDocumentParserTest {

  private final OpenApiDocumentParser parser = new OpenApiDocumentParser();

  @Test
  void listOperationsReturnsAtLeastTwoSummariesFromFixture() throws Exception {
    List<OpenApiOperationSummary> operations = parser.listOperations(fixture());

    assertThat(operations).hasSizeGreaterThanOrEqualTo(2);
    assertThat(operations)
        .extracting(OpenApiOperationSummary::operationId)
        .contains("listPets", "createPet");
    assertThat(operations)
        .anySatisfy(
            op -> {
              assertThat(op.method()).isEqualToIgnoringCase("GET");
              assertThat(op.path()).isEqualTo("/pets");
              assertThat(op.operationId()).isEqualTo("listPets");
              assertThat(op.summary()).isEqualTo("List pets");
            });
    assertThat(operations)
        .anySatisfy(
            op -> {
              assertThat(op.method()).isEqualToIgnoringCase("POST");
              assertThat(op.path()).isEqualTo("/pets");
              assertThat(op.operationId()).isEqualTo("createPet");
              assertThat(op.summary()).isEqualTo("Create a pet");
            });
  }

  @Test
  void extractResolvesLocalRefsAndReturnsParametersResponsesAndSecurity() throws Exception {
    OperationExtract extract = parser.extract(fixture(), "GET", "/pets");

    assertThat(extract.method()).isEqualToIgnoringCase("GET");
    assertThat(extract.path()).isEqualTo("/pets");
    assertThat(extract.operationId()).isEqualTo("listPets");
    assertThat(extract.summary()).isEqualTo("List pets");

    assertThat(extract.parameters()).hasSize(1);
    Parameter limit = extract.parameters().getFirst();
    assertThat(limit.name()).isEqualTo("limit");
    assertThat(limit.in()).isEqualTo("query");
    assertThat(limit.required()).isFalse();
    assertThat(limit.schema()).isNotNull();
    assertThat(limit.schema().path("type").asText()).isEqualTo("integer");

    assertThat(extract.responses())
        .extracting(Response::status)
        .contains("200", "400");
    Response error = response(extract, "400");
    assertThat(error.description()).isEqualTo("Invalid limit");
    assertThat(error.schema()).isNotNull();
    assertThat(error.schema().path("properties").path("message").path("type").asText())
        .isEqualTo("string");

    assertThat(extract.securitySchemes()).hasSize(1);
    SecurityScheme apiKey = extract.securitySchemes().getFirst();
    assertThat(apiKey.name()).isEqualTo("api_key");
    assertThat(apiKey.type()).isEqualTo("apiKey");
    assertThat(apiKey.in()).isEqualTo("header");
    assertThat(apiKey.parameterName()).isEqualTo("X-API-Key");
  }

  @Test
  void extractReturnsResolvedRequestBodySchema() throws Exception {
    OperationExtract extract = parser.extract(fixture(), "post", "/pets");

    assertThat(extract.method()).isEqualToIgnoringCase("POST");
    assertThat(extract.operationId()).isEqualTo("createPet");

    JsonNode body = extract.requestBodySchema();
    assertThat(body).isNotNull();
    assertThat(body.path("type").asText()).isEqualTo("object");
    assertThat(body.path("properties").path("name").path("type").asText()).isEqualTo("string");
    assertThat(body.path("required").toString()).contains("name");
  }

  @Test
  void invalidJsonThrowsCheckedDomainException() {
    assertThat(OpenApiParseException.class.getSuperclass()).isEqualTo(Exception.class);

    assertThatThrownBy(() -> parser.listOperations("{not-json"))
        .isInstanceOf(OpenApiParseException.class)
        .isInstanceOf(Exception.class)
        .isNotInstanceOf(RuntimeException.class);
  }

  @Test
  void externalRefIsNotFetchedAndDoesNotPreventListing() throws Exception {
    String spec =
        """
        {
          "openapi": "3.0.3",
          "info": { "title": "External Ref", "version": "1.0.0" },
          "paths": {
            "/items": {
              "get": {
                "operationId": "listItems",
                "summary": "List items",
                "responses": {
                  "200": {
                    "description": "ok",
                    "content": {
                      "application/json": {
                        "schema": { "$ref": "https://example.invalid/external-schema.json" }
                      }
                    }
                  }
                }
              }
            }
          }
        }
        """;

    List<OpenApiOperationSummary> operations = parser.listOperations(spec);

    assertThat(operations).hasSize(1);
    assertThat(operations.getFirst().operationId()).isEqualTo("listItems");
  }

  private static Response response(OperationExtract extract, String status) {
    return extract.responses().stream()
        .filter(r -> status.equals(r.status()))
        .findFirst()
        .orElseThrow();
  }

  private static String fixture() throws Exception {
    try (var in =
        OpenApiDocumentParserTest.class.getResourceAsStream("/draftassist/petstore-lite.json")) {
      assertThat(in).isNotNull();
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}

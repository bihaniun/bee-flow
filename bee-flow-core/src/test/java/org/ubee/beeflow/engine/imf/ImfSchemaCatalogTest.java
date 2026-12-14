package org.ubee.beeflow.engine.imf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;
import org.ubee.beeflow.engine.security.PayloadValidationException;

class ImfSchemaCatalogTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final JsonSchemaValidationService validator = new JsonSchemaValidationService(mapper);

  private static final String SAMPLE_SCHEMA =
      """
      {
        "$schema": "http://json-schema.org/draft-07/schema#",
        "type": "object",
        "$defs": {
          "ScoreBlock": {
            "type": "object",
            "properties": {
              "bureau": { "type": "integer", "description": "Bureau score" }
            }
          }
        },
        "properties": {
          "requestData": {
            "type": "object",
            "properties": {
              "customerId": { "type": "string", "description": "Customer ID" },
              "amount": { "type": "number" },
              "currency": { "type": "string", "enum": ["USD", "EUR"] }
            }
          },
          "enrichedData": {
            "type": "object",
            "required": ["decision"],
            "properties": {
              "scores": { "$ref": "#/$defs/ScoreBlock" },
              "customer": {
                "type": "object",
                "properties": {
                  "name": { "type": "string" }
                }
              },
              "decision": { "type": "string" }
            }
          }
        }
      }
      """;

  @Test
  void extractsRequestAndEnrichedFieldsAndResolvesLocalRefs() {
    ImfSchemaCatalog catalog = ImfSchemaCatalog.fromSchemaJson(SAMPLE_SCHEMA, mapper);

    assertThat(catalog.isEmpty()).isFalse();
    assertThat(catalog.find("requestData.customerId"))
        .isPresent()
        .get()
        .satisfies(
            f -> {
              assertThat(f.root()).isEqualTo(ImfFieldDescriptor.Root.REQUEST);
              assertThat(f.type()).isEqualTo("string");
              assertThat(f.description()).isEqualTo("Customer ID");
            });
    assertThat(catalog.find("requestData.currency"))
        .isPresent()
        .get()
        .satisfies(f -> assertThat(f.enumValues()).containsExactly("USD", "EUR"));
    assertThat(catalog.find("enrichedData.scores.bureau"))
        .isPresent()
        .get()
        .satisfies(
            f -> {
              assertThat(f.root()).isEqualTo(ImfFieldDescriptor.Root.ENRICHED);
              assertThat(f.type()).isEqualTo("integer");
              assertThat(f.description()).isEqualTo("Bureau score");
            });
    assertThat(catalog.find("enrichedData.customer.name")).isPresent();
  }

  @Test
  void rejectsExternalRefsAndInvalidRootSchemas() {
    String externalRef =
        """
        {
          "type": "object",
          "properties": {
            "requestData": {
              "type": "object",
              "properties": {
                "x": { "$ref": "https://evil.example/schema.json" }
              }
            }
          }
        }
        """;
    assertThatThrownBy(() -> ImfSchemaCatalog.fromSchemaJson(externalRef, mapper))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("$ref");

    String missingRoots = """
        { "type": "object", "properties": { "other": { "type": "string" } } }
        """;
    assertThatThrownBy(() -> ImfSchemaCatalog.fromSchemaJson(missingRoots, mapper))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("requestData");
  }

  @Test
  void rejectsCyclicLocalRefs() {
    String cyclic =
        """
        {
          "type": "object",
          "$defs": {
            "Node": {
              "type": "object",
              "properties": {
                "next": { "$ref": "#/$defs/Node" }
              }
            }
          },
          "properties": {
            "enrichedData": { "$ref": "#/$defs/Node" }
          }
        }
        """;
    assertThatThrownBy(() -> ImfSchemaCatalog.fromSchemaJson(cyclic, mapper))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Cyclic");
  }

  @Test
  void buildsExecutableRequestAndPartialEnrichedSubSchemas() {
    ImfSchemaCatalog catalog = ImfSchemaCatalog.fromSchemaJson(SAMPLE_SCHEMA, mapper);

    String wfReqSchema = catalog.buildWorkflowRequestSchema(List.of("customerId", "amount"));
    validator.validate(wfReqSchema, Map.of("customerId", "C-1", "amount", 500));
    assertThatThrownBy(() -> validator.validate(wfReqSchema, Map.of("customerId", "C-1")))
        .isInstanceOf(PayloadValidationException.class);

    // Partial enriched patch omits top-level required 'decision' and still validates cleanly
    String patchSchema = catalog.enrichedPatchSubSchemaJson().orElseThrow();
    validator.validate(patchSchema, Map.of("scores", Map.of("bureau", 740)));
    assertThatThrownBy(
            () -> validator.validate(patchSchema, Map.of("scores", Map.of("bureau", "not-an-int"))))
        .isInstanceOf(PayloadValidationException.class);
  }
}

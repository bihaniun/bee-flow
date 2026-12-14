package org.ubee.beeflow.engine.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JsonSchemaValidationServiceTest {

  private JsonSchemaValidationService service;

  @BeforeEach
  void setUp() {
    service = new JsonSchemaValidationService(new ObjectMapper());
  }

  @Test
  void blankSchemaIsFailOpen() {
    assertDoesNotThrow(() -> service.validate(null, Map.of("x", 1)));
    assertDoesNotThrow(() -> service.validate("  ", Map.of("x", 1)));
  }

  @Test
  void unparseableSchemaThrowsSchemaConfigurationException() {
    assertThrows(
        SchemaConfigurationException.class,
        () -> service.validate("{ not valid json", Map.of()));
  }

  @Test
  void payloadMismatchThrowsPayloadValidationException() {
    String schema =
        """
        {"type":"object","properties":{"amount":{"type":"number"}},"required":["amount"]}
        """;
    assertThrows(
        PayloadValidationException.class,
        () -> service.validate(schema, Map.of("amount", "nope")));
  }
}

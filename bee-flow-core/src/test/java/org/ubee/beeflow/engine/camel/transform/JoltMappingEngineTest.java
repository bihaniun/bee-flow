package org.ubee.beeflow.engine.camel.transform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;

class JoltMappingEngineTest {

  private final JoltMappingEngine engine = new JoltMappingEngine();

  private static final String SHIFT_SPEC =
      """
      [
        {
          "operation": "shift",
          "spec": {
            "customerId": "customer.id"
          }
        }
      ]
      """;

  @Test
  void shiftTransformsCustomerIdToNestedCustomerId() {
    Object result = engine.transform(SHIFT_SPEC, Map.of("customerId", 1));

    @SuppressWarnings("unchecked")
    Map<String, Object> out = (Map<String, Object>) result;
    @SuppressWarnings("unchecked")
    Map<String, Object> customer = (Map<String, Object>) out.get("customer");
    assertThat(customer.get("id")).isEqualTo(1);
  }

  @Test
  void invalidJoltSpecThrowsClearException() {
    Exception ex =
        assertThrows(Exception.class, () -> engine.transform("not-valid-jolt", Map.of("a", 1)));
    assertThat(ex.getMessage()).isNotBlank();
  }
}

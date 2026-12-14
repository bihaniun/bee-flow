package org.ubee.beeflow.engine.camel.transform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.spi.CompiledMapping;
import org.ubee.beeflow.engine.spi.ImfTransformer;

class JavaBeanMappingEngineTest {

  private final JavaBeanMappingEngine engine =
      new JavaBeanMappingEngine(
          new ObjectMapper(),
          Map.of(
              "ibanNormalizer",
              (ImfTransformer)
                  input -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) input;
                    String cleaned =
                        String.valueOf(m.getOrDefault("iban", ""))
                            .replaceAll("\\s+", "")
                            .toUpperCase();
                    return Map.of("iban", cleaned);
                  }));

  @Test
  void engineNameIsJavaAndDispatchesToAllowlistedBean() {
    assertThat(engine.engineName()).isEqualTo("JAVA");
    assertThat(engine.registeredBeans()).containsExactly("ibanNormalizer");

    CompiledMapping compiled = engine.compile("{\"bean\":\"ibanNormalizer\"}");
    Object out = compiled.transform(Map.of("iban", "de89 3704 0044"));

    assertThat(out).isEqualTo(Map.of("iban", "DE8937040044"));
  }

  @Test
  void rejectsUnknownBeanOrMalformedSpec() {
    assertThatThrownBy(() -> engine.compile("{\"bean\":\"unknown\"}"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown");

    assertThatThrownBy(() -> engine.compile("not-json"))
        .isInstanceOf(IllegalArgumentException.class);

    assertThatThrownBy(() -> engine.compile("{}"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("bean");
  }
}

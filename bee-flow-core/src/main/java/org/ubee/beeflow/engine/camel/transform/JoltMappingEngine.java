package org.ubee.beeflow.engine.camel.transform;

import com.bazaarvoice.jolt.Chainr;
import org.ubee.beeflow.engine.spi.CompiledMapping;
import org.ubee.beeflow.engine.spi.MappingEngine;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;

/** Compiles a JOLT {@link Chainr} from a JSON array spec string and applies it to an input. */
public class JoltMappingEngine implements MappingEngine {

  private static final TypeReference<List<Object>> SPEC_TYPE = new TypeReference<>() {};

  private final ObjectMapper objectMapper;

  public JoltMappingEngine() {
    this(new ObjectMapper());
  }

  public JoltMappingEngine(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public String engineName() {
    return "JOLT";
  }

  @Override
  public CompiledMapping compile(String joltSpecJson) {
    if (joltSpecJson == null || joltSpecJson.isBlank()) {
      throw new IllegalArgumentException("joltSpecJson must not be blank");
    }
    try {
      List<Object> spec = objectMapper.readValue(joltSpecJson, SPEC_TYPE);
      Chainr chainr = Chainr.fromSpec(spec);
      return chainr::transform;
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid JOLT spec: " + e.getMessage(), e);
    }
  }
}

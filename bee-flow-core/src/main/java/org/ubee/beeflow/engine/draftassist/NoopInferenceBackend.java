package org.ubee.beeflow.engine.draftassist;

import java.util.Optional;

public class NoopInferenceBackend implements InferenceBackend {

  @Override
  public String id() {
    return "noop";
  }

  @Override
  public Optional<String> completeJson(String systemPrompt, String userPrompt, String jsonSchema) {
    return Optional.empty();
  }
}

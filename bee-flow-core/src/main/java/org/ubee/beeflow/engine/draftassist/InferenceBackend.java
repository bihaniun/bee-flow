package org.ubee.beeflow.engine.draftassist;

import java.util.Optional;

public interface InferenceBackend {
  String id();

  Optional<String> completeJson(String systemPrompt, String userPrompt, String jsonSchema);
}

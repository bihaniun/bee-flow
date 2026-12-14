package org.ubee.beeflow.engine.configstore;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;

/** In-memory view of the active global IMF schema, kept current by {@link HotReloadService}. */
@Component
public class ImfSchemaRegistry {

  private final AtomicReference<ActiveImfSchema> active = new AtomicReference<>();

  public Optional<ActiveImfSchema> get() {
    return Optional.ofNullable(active.get());
  }

  public ImfSchemaCatalog catalog() {
    ActiveImfSchema current = active.get();
    return current == null || current.catalog() == null
        ? ImfSchemaCatalog.empty()
        : current.catalog();
  }

  public void set(ActiveImfSchema schema) {
    active.set(schema);
  }

  public void clear() {
    active.set(null);
  }
}

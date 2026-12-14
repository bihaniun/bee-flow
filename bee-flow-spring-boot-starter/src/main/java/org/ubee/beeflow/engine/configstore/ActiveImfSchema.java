package org.ubee.beeflow.engine.configstore;

import com.networknt.schema.JsonSchema;
import java.time.Instant;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;

/** Compiled in-memory snapshot of the active global IMF JSON Schema. */
public record ActiveImfSchema(
    String schemaKey,
    String schemaJson,
    String description,
    int revisionNo,
    String updatedBy,
    Instant updatedAt,
    ImfSchemaCatalog catalog,
    JsonSchema compiledRequestSchema,
    JsonSchema compiledEnrichedPatchSchema) {}

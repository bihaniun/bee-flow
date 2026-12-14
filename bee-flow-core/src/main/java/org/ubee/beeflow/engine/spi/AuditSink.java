package org.ubee.beeflow.engine.spi;

import org.ubee.beeflow.engine.imf.ImfContext;

/**
 * Service Provider Interface for recording completed or failed workflow executions.
 *
 * <p>Default implementation is a no-op; adopters can register a custom bean to persist audit
 * trails to PostgreSQL, Kafka, or an observability store.
 */
@FunctionalInterface
public interface AuditSink {

  /** Called after a workflow chain finishes (either successfully or with an exception). */
  void record(ImfContext context, boolean success, Throwable error);

  /** No-op sink used when no custom {@link AuditSink} bean is configured. */
  static AuditSink noop() {
    return (ctx, success, error) -> {};
  }
}

package org.ubee.beeflow.engine.observability;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

/**
 * Observability wiring: MDC propagation for Spring executors and Micrometer/OTel tracing via Boot
 * auto-config ({@code micrometer-tracing-bridge-otel} + optional {@code
 * management.otlp.tracing.endpoint}). Missing OTLP endpoint does not fail startup or tests.
 *
 * <p>Note: LiteFlow parallel {@code WHEN} uses LiteFlow's own thread pool, not Spring's {@code
 * TaskExecutor}. MDC on WHEN worker threads requires decorating that pool separately if needed;
 * correlation on the caller thread is set by {@link ImfMdc} in {@code WorkflowExecutor}.
 *
 * <p>Apply {@link #mdcTaskDecorator()} when creating any Spring {@code ThreadPoolTaskExecutor} /
 * {@code @Async} pool (e.g. {@code executor.setTaskDecorator(mdcTaskDecorator())}).
 */
@Configuration
public class ObservabilityConfig {

  @Bean
  public TaskDecorator mdcTaskDecorator() {
    return new MdcTaskDecorator();
  }
}

package org.ubee.beeflow.engine.observability;

import java.util.Map;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

/**
 * Copies the caller's SLF4J MDC into Spring async / {@code ThreadPoolTaskExecutor} worker
 * threads. LiteFlow parallel {@code WHEN} uses its own executor pool — MDC is not propagated
 * there unless that pool is similarly decorated; correlation on the caller thread is still set
 * by {@link ImfMdc} in {@code WorkflowExecutor}.
 */
public class MdcTaskDecorator implements TaskDecorator {

  @Override
  public Runnable decorate(Runnable runnable) {
    Map<String, String> callerContext = MDC.getCopyOfContextMap();
    return () -> {
      Map<String, String> previous = MDC.getCopyOfContextMap();
      if (callerContext != null) {
        MDC.setContextMap(callerContext);
      } else {
        MDC.clear();
      }
      try {
        runnable.run();
      } finally {
        if (previous != null) {
          MDC.setContextMap(previous);
        } else {
          MDC.clear();
        }
      }
    };
  }
}

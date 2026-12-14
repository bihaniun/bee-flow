package org.ubee.beeflow.engine.orchestration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

/**
 * Bounded pool for workflow execution so {@code future.get(timeout)} can interrupt a worker,
 * queue growth is bounded against slow downstream I/O, and SLF4J MDC is propagated via {@link
 * TaskDecorator}.
 */
@Configuration(proxyBeanMethods = false)
public class WorkflowExecutorConfig {

  @Bean(name = "workflowExecutorPool", destroyMethod = "shutdown")
  ExecutorService workflowExecutorPool(
      @Value("${beeflow.workflow.executor-pool-size:32}") int poolSize,
      @Value("${beeflow.workflow.executor-queue-capacity:128}") int queueCapacity,
      TaskDecorator mdcTaskDecorator) {
    int threads = Math.max(1, poolSize);
    int queueSize = Math.max(1, queueCapacity);
    AtomicInteger seq = new AtomicInteger();
    ThreadFactory factory =
        r -> {
          Thread t = new Thread(r, "workflow-exec-" + seq.incrementAndGet());
          t.setDaemon(false);
          return t;
        };
    return new ThreadPoolExecutor(
        threads,
        threads,
        0L,
        TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(queueSize),
        factory,
        new ThreadPoolExecutor.AbortPolicy()) {
      @Override
      public void execute(Runnable command) {
        super.execute(mdcTaskDecorator.decorate(command));
      }
    };
  }
}

package org.ubee.beeflow.engine.observability;

import com.yomahub.liteflow.property.LiteflowConfig;
import com.yomahub.liteflow.property.LiteflowConfigGetter;
import com.yomahub.liteflow.thread.ExecutorBuilder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Custom LiteFlow {@link ExecutorBuilder} that decorates every parallel {@code WHEN(...)} worker
 * task with {@link MdcTaskDecorator}, so SLF4J MDC ({@code transactionId}, {@code workflowId})
 * propagates into parallel branches as well as serial steps.
 *
 * <p>Configure via {@code liteflow.global-thread-pool-executor-class:
 * org.ubee.beeflow.engine.observability.MdcLiteFlowExecutorBuilder}.
 */
public class MdcLiteFlowExecutorBuilder implements ExecutorBuilder {

  private final MdcTaskDecorator decorator = new MdcTaskDecorator();

  @Override
  public ExecutorService buildExecutor() {
    LiteflowConfig cfg = LiteflowConfigGetter.get();
    int maxWorkers =
        Math.max(
            4,
            cfg != null && cfg.getGlobalThreadPoolSize() != null
                ? cfg.getGlobalThreadPoolSize()
                : 16);
    int queueLimit =
        Math.max(
            16,
            cfg != null && cfg.getGlobalThreadPoolQueueSize() != null
                ? cfg.getGlobalThreadPoolQueueSize()
                : 512);
    AtomicInteger seq = new AtomicInteger();
    ThreadFactory factory =
        r -> {
          Thread t = new Thread(r, "lf-when-mdc-" + seq.incrementAndGet());
          t.setDaemon(false);
          return t;
        };
    return new ThreadPoolExecutor(
        maxWorkers,
        maxWorkers,
        60L,
        TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(queueLimit),
        factory,
        new ThreadPoolExecutor.CallerRunsPolicy()) {
      @Override
      public void execute(Runnable command) {
        super.execute(decorator.decorate(command));
      }
    };
  }
}

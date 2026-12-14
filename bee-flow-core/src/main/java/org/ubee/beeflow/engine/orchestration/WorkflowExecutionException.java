package org.ubee.beeflow.engine.orchestration;

/**
 * Raised when a LiteFlow chain run fails; carries the chain id that was executed.
 *
 * <p>Message is stable (no cause detail) so API clients never see internal error text.
 * Callers/handlers must log {@link #getCause()} server-side.
 */
public class WorkflowExecutionException extends RuntimeException {

  private final String chainId;

  public WorkflowExecutionException(String chainId, Throwable cause) {
    super("Workflow chain '" + chainId + "' failed", cause);
    this.chainId = chainId;
  }

  public String getChainId() {
    return chainId;
  }
}

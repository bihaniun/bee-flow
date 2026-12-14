package org.ubee.beeflow.engine.observability;

import org.ubee.beeflow.engine.imf.ImfHeader;
import org.slf4j.MDC;

/** Puts / clears IMF correlation keys on the SLF4J MDC. */
public final class ImfMdc {

  public static final String TRANSACTION_ID = "transactionId";
  public static final String WORKFLOW_ID = "workflowId";

  private ImfMdc() {}

  public static void put(ImfHeader header) {
    MDC.put(TRANSACTION_ID, header.transactionId());
    MDC.put(WORKFLOW_ID, header.workflowId());
  }

  public static void clear() {
    MDC.remove(TRANSACTION_ID);
    MDC.remove(WORKFLOW_ID);
  }
}

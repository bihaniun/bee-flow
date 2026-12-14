package org.ubee.beeflow.engine.imf;

import java.time.Instant;

public record ImfHeader(
    String transactionId,
    String workflowId,
    String workflowVersion,
    Instant timestamp,
    String callerId) {}

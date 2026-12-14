package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import java.util.List;
import java.util.Map;

/** JSON body returned by {@code POST /api/v1/workflows/{id}/execute}. */
public record WorkflowInvokeResponse(
    ImfHeader header,
    Map<String, Object> requestData,
    Map<String, Object> enrichedData,
    List<AuditEntry> auditTrail) {

  public static WorkflowInvokeResponse from(ImfContext ctx) {
    return new WorkflowInvokeResponse(
        ctx.getHeader(), ctx.getRequestData(), ctx.getEnrichedData(), ctx.getAuditTrail());
  }
}

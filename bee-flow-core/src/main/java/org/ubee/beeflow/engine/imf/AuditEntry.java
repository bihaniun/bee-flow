package org.ubee.beeflow.engine.imf;

public record AuditEntry(String nodeId, String status, long latencyMs, String detail) {}

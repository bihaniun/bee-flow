package org.ubee.beeflow.engine.security;

/** Raised when a workflow invoke payload fails JSON Schema validation. */
public class PayloadValidationException extends RuntimeException {

  public PayloadValidationException(String message) {
    super(message);
  }
}

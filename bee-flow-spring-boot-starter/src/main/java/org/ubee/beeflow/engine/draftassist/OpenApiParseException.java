package org.ubee.beeflow.engine.draftassist;

/** Checked failure when OpenAPI JSON cannot be parsed into a 3.x document. */
public class OpenApiParseException extends Exception {

  public OpenApiParseException(String message) {
    super(message);
  }

  public OpenApiParseException(String message, Throwable cause) {
    super(message, cause);
  }
}

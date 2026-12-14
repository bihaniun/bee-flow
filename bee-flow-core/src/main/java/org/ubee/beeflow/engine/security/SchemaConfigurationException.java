package org.ubee.beeflow.engine.security;

/** Raised when a stored workflow JSON Schema cannot be parsed or compiled (server config fault). */
public class SchemaConfigurationException extends RuntimeException {

  public SchemaConfigurationException(String message, Throwable cause) {
    super(message, cause);
  }

  public SchemaConfigurationException(String message) {
    super(message);
  }
}

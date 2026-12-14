package org.ubee.beeflow.engine.observability;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.regex.Pattern;

/**
 * Logback converter that redacts common secret patterns from log messages.
 *
 * <p>Register as {@code %maskedMsg} via {@code logback-spring.xml}.
 */
public class LogMaskingConverter extends ClassicConverter {

  private static final String REDACTED = "***";

  private static final Pattern BEARER =
      Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._\\-+/=]+");

  private static final Pattern ENC =
      Pattern.compile("(?i)\\bENC\\([^)]*\\)");

  private static final Pattern JASYPT =
      Pattern.compile("(?i)\\bJASYPT\\b[^\\s,;]*");

  private static final Pattern JSON_SECRET_FIELD =
      Pattern.compile(
          "(?i)(\"(?:password|client_secret|authorization|plaintext)\"\\s*:\\s*\")([^\"]*)(\")");

  private static final Pattern PASSWORD_ASSIGN =
      Pattern.compile("(?i)\\bpassword\\s*[=:]\\s*[^\\s,;\"']+");

  @Override
  public String convert(ILoggingEvent event) {
    return mask(event.getFormattedMessage());
  }

  /** Redacts secrets in {@code message}; null-safe. */
  public static String mask(String message) {
    if (message == null || message.isEmpty()) {
      return message;
    }
    String out = BEARER.matcher(message).replaceAll("Bearer " + REDACTED);
    out = ENC.matcher(out).replaceAll("ENC(" + REDACTED + ")");
    out = JASYPT.matcher(out).replaceAll(REDACTED);
    out = JSON_SECRET_FIELD.matcher(out).replaceAll("$1" + REDACTED + "$3");
    out = PASSWORD_ASSIGN.matcher(out).replaceAll("password=" + REDACTED);
    return out;
  }
}

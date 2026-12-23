package org.ubee.beeflow.engine.draftassist;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared secret heuristics for draft bundles and admin draft-assist settings.
 *
 * <p>A captured value is a placeholder only when, after stripping {@code {{...}}} tokens, the
 * remainder is empty or a scheme prefix such as {@code Bearer }.
 */
public final class DraftSecretScan {

  public enum Kind {
    JWT,
    BEARER,
    API_KEY,
    JSON_FIELD
  }

  private static final Pattern JWT =
      Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)?");

  private static final Pattern BEARER_VALUE =
      Pattern.compile("(?i)\\bBearer\\s+([^\\r\\n\"']+)");

  private static final Pattern API_KEY_ASSIGN =
      Pattern.compile(
          "(?i)\\b(?:api[_-]?key|x-api-key)\\s*[=:]\\s*['\"]?([^\\s,;\"']+)");

  private static final Pattern JSON_SECRET_FIELD =
      Pattern.compile(
          "(?i)\"(?:password|client_secret|plaintext|authorization)\"\\s*:\\s*\"([^\"]*)\"");

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{[^}]+\\}\\}");

  private static final Pattern SCHEME_PREFIX = Pattern.compile("(?i)bearer|basic");

  private DraftSecretScan() {}

  public static List<Kind> find(String text) {
    if (text == null || text.isBlank()) {
      return List.of();
    }
    List<Kind> found = new ArrayList<>();
    if (JWT.matcher(text).find()) {
      found.add(Kind.JWT);
    }
    Matcher bearer = BEARER_VALUE.matcher(text);
    while (bearer.find()) {
      if (!isBearerPlaceholder(bearer.group(1))) {
        found.add(Kind.BEARER);
        break;
      }
    }
    Matcher apiKey = API_KEY_ASSIGN.matcher(text);
    while (apiKey.find()) {
      if (!isPlaceholder(apiKey.group(1))) {
        found.add(Kind.API_KEY);
        break;
      }
    }
    Matcher jsonSecret = JSON_SECRET_FIELD.matcher(text);
    while (jsonSecret.find()) {
      if (!isPlaceholder(jsonSecret.group(1))) {
        found.add(Kind.JSON_FIELD);
        break;
      }
    }
    return List.copyOf(found);
  }

  public static boolean containsLiteralSecret(String text) {
    return !find(text).isEmpty();
  }

  static boolean isPlaceholder(String value) {
    if (value == null || !PLACEHOLDER.matcher(value).find()) {
      return false;
    }
    String remainder = PLACEHOLDER.matcher(value).replaceAll("").trim();
    return remainder.isEmpty() || SCHEME_PREFIX.matcher(remainder).matches();
  }

  static boolean isBearerPlaceholder(String value) {
    if (value == null) {
      return false;
    }
    String remainder = PLACEHOLDER.matcher(value).replaceAll("").trim();
    return remainder.isEmpty();
  }
}

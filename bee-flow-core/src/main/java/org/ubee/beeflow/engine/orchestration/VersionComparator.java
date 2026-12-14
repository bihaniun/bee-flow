package org.ubee.beeflow.engine.orchestration;

import java.util.Comparator;

/**
 * Semver / numeric-segment-aware comparator for workflow version strings (e.g. {@code "10" > "2"},
 * {@code "1.10.0" > "1.2.9"}). Falls back to lexicographical comparison for non-numeric segments.
 */
public final class VersionComparator implements Comparator<String> {

  public static final VersionComparator INSTANCE = new VersionComparator();

  private VersionComparator() {}

  @Override
  public int compare(String a, String b) {
    if (a == null && b == null) {
      return 0;
    }
    if (a == null) {
      return -1;
    }
    if (b == null) {
      return 1;
    }
    String[] partsA = a.split("[.\\-]");
    String[] partsB = b.split("[.\\-]");
    int len = Math.max(partsA.length, partsB.length);
    for (int i = 0; i < len; i++) {
      String segA = i < partsA.length ? partsA[i] : "0";
      String segB = i < partsB.length ? partsB[i] : "0";
      int cmp = compareSegment(segA, segB);
      if (cmp != 0) {
        return cmp;
      }
    }
    return a.compareTo(b);
  }

  private static int compareSegment(String segA, String segB) {
    Long numA = tryParseLong(segA);
    Long numB = tryParseLong(segB);
    if (numA != null && numB != null) {
      return Long.compare(numA, numB);
    }
    return segA.compareTo(segB);
  }

  private static Long tryParseLong(String s) {
    if (s.isEmpty()) {
      return null;
    }
    for (int i = 0; i < s.length(); i++) {
      if (!Character.isDigit(s.charAt(i))) {
        return null;
      }
    }
    try {
      return Long.parseLong(s);
    } catch (NumberFormatException e) {
      return null;
    }
  }
}

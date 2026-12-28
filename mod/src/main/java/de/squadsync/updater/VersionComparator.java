package de.squadsync.updater;

/**
 * Simple semantic version comparator supporting optional leading 'v'
 * and suffixes (e.g. "v1.2.0" vs "1.1.9" or "1.2.0-beta").
 */
public final class VersionComparator {

    private VersionComparator() {
    }

    public static String clean(String version) {
        if (version == null) {
            return "0.0.0";
        }
        String trimmed = version.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1);
        }
        int dashIdx = trimmed.indexOf('-');
        if (dashIdx >= 0) {
            trimmed = trimmed.substring(0, dashIdx);
        }
        return trimmed.trim();
    }

    public static boolean isNewer(String candidate, String current) {
        int[] candParts = parseParts(candidate);
        int[] currParts = parseParts(current);
        int maxLen = Math.max(candParts.length, currParts.length);

        for (int i = 0; i < maxLen; i++) {
            int a = i < candParts.length ? candParts[i] : 0;
            int b = i < currParts.length ? currParts[i] : 0;
            if (a != b) {
                return a > b;
            }
        }
        return false;
    }

    private static int[] parseParts(String raw) {
        String cleaned = clean(raw);
        if (cleaned.isEmpty()) {
            return new int[]{0};
        }
        String[] tokens = cleaned.split("\\.");
        int[] parts = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            String digits = tokens[i].replaceAll("[^0-9]", "");
            if (digits.isEmpty()) {
                parts[i] = 0;
            } else {
                try {
                    parts[i] = Integer.parseInt(digits);
                } catch (NumberFormatException ignored) {
                    parts[i] = 0;
                }
            }
        }
        return parts;
    }
}

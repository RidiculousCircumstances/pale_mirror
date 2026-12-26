package io.farfrontier.palemirror.frontier.v3.api;

import java.util.Objects;

final class Identifier {
    private static final int NAMESPACE = 32, PATH = 128;

    private Identifier() {
    }

    static String require(String value, String label) {
        Objects.requireNonNull(value, label);
        if (!valid(value)) {
            throw new IllegalArgumentException(label + " must be namespace:path: " + value);
        }
        return value;
    }

    /** {@code [a-z][a-z0-9_-]{0,31}:[a-z0-9][a-z0-9_./-]{0,127}}. A plan names its workplaces hundreds of
     * thousands of times, so this walks the characters once instead of running a pattern. */
    static boolean valid(String value) {
        int colon = value.indexOf(':'), length = value.length();
        if (colon < 1 || colon > NAMESPACE || length - colon - 1 < 1 || length - colon - 1 > PATH) return false;
        if (!letter(value.charAt(0)) || !letter(value.charAt(colon + 1)) && !digit(value.charAt(colon + 1))) return false;
        for (int i = 1; i < length; i++) {
            char c = value.charAt(i);
            if (i == colon || letter(c) || digit(c) || c == '_' || c == '-') continue;
            if (i < colon || c != '.' && c != '/') return false;
        }
        return true;
    }

    private static boolean letter(char c) { return c >= 'a' && c <= 'z'; }
    private static boolean digit(char c) { return c >= '0' && c <= '9'; }
}

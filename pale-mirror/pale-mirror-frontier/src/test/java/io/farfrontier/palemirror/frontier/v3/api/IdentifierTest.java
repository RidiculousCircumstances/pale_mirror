package io.farfrontier.palemirror.frontier.v3.api;

import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IdentifierTest {
    private static final Pattern RULE = Pattern.compile("[a-z][a-z0-9_-]{0,31}:[a-z0-9][a-z0-9_./-]{0,127}");

    @Test void walkingTheCharactersAcceptsExactlyTheWrittenRule() {
        for (var value : new String[] {"", ":", "a:", ":a", "a:a", "a:a:a", "a:_a", "_a:a", "a.b:a", "a:a.b/c", "a:a\n", "a\u0430:a", "A:a", "0a:a", "a:0",
                "a".repeat(32) + ":a", "a".repeat(33) + ":a", "a:" + "a".repeat(128), "a:" + "a".repeat(129)})
            assertEquals(RULE.matcher(value).matches(), Identifier.valid(value), value);
        var random = new Random(140); var letters = "ab09_-./::AZ \u0430"; int accepted = 0;
        for (int i = 0; i < 200_000; i++) {
            var text = new StringBuilder();
            for (int n = random.nextInt(9); n >= 0; n--) text.append(letters.charAt(random.nextInt(letters.length())));
            var value = i % 2 == 0 ? text.toString() : "a" + text.toString().replaceAll("[AZ \u0430:]", "b") + ":" + text; boolean expected = RULE.matcher(value).matches();
            if (expected) accepted++;
            assertEquals(expected, Identifier.valid(value), value);
        }
        assertTrue(accepted > 1000, "the sample must contain names the rule accepts");
        assertThrows(IllegalArgumentException.class, () -> Identifier.require("a", "name"));
        assertThrows(NullPointerException.class, () -> Identifier.require(null, "name"));
    }
}

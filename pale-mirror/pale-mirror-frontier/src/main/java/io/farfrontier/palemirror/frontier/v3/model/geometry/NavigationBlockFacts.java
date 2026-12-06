package io.farfrontier.palemirror.frontier.v3.model.geometry;

import java.util.Objects;
import java.util.Optional;

/** Independent facts from one immutable source read. A stored collision does
 * not override unavailable knowledge; support admission remains explicit. */
public record NavigationBlockFacts(Optional<NavigationCell> collision, boolean known, boolean excluded, boolean available) {
    public NavigationBlockFacts { Objects.requireNonNull(collision); }
    public NavigationBlockFacts(Optional<NavigationCell> collision, boolean known, boolean excluded) { this(collision, known, excluded, !excluded); }
    public NavigationBlockFacts withKnown(boolean value) { return new NavigationBlockFacts(collision, value, excluded, available); }
    public NavigationBlockFacts withExcluded(boolean value) { return new NavigationBlockFacts(collision, known, value, value ? false : available); }
}

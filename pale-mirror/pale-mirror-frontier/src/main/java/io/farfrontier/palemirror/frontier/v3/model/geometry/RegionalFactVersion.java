package io.farfrontier.palemirror.frontier.v3.model.geometry;

import com.google.common.collect.Interner;
import com.google.common.collect.Interners;
import java.util.Objects;

/** Reconstructible exact version of immutable regional facts. Full comparison
 * happens at publication; readers compare canonical representatives in O(1).
 * Weak interning retains no world after its readers and caches release it. */
public final class RegionalFactVersion {
    private static final Interner<Key> INTERNER = Interners.newWeakInterner();
    private static final class Key {
        private final Object facts;
        private final int hash;
        private volatile Object cacheIdentity;
        Key(Object facts) {
            this.facts = Objects.requireNonNull(facts);
            hash = facts.hashCode();
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof Key key
                    && hash == key.hash && facts.equals(key.facts);
        }
    }
    private final Key representative;
    private RegionalFactVersion(Key representative) { this.representative = representative; }

    /** The complete supplied fact graph must be immutable, including its values. */
    public static RegionalFactVersion of(Object immutableFacts) {
        return new RegionalFactVersion(INTERNER.intern(new Key(immutableFacts)));
    }
    /** Disposable cache address with no backlink to the retained facts. The
     * exact canonical proof owns it; after that proof is collected an equal
     * reconstruction may safely miss a cache. Never persisted or an authority. */
    public Object cacheIdentity() {
        var identity = representative.cacheIdentity;
        if (identity != null) return identity;
        synchronized (representative) {
            if (representative.cacheIdentity == null) representative.cacheIdentity = new Object();
            return representative.cacheIdentity;
        }
    }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof RegionalFactVersion version
                && representative == version.representative;
    }
    // Reader equality is canonical identity. Structural hashes belong only to
    // the interner: unequal immutable fact maps can have the same structural
    // hash, and forwarding it here makes reader token maps quadratic.
    @Override public int hashCode() { return System.identityHashCode(representative); }
}

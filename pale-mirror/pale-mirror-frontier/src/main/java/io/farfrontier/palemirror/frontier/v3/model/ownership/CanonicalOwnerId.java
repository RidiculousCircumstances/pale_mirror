package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import java.util.Objects;

/** Producer-declared durable authority, distinct from a volatile worker address. */
public record CanonicalOwnerId(WorldId world, Kind kind, SubjectId subject) {
    public enum Kind {
        ACTOR_EXECUTION(1), SETTLEMENT_SECURITY(2), EXACT_CUSTODY(3), COMBAT(4),
        SETTLEMENT_ACTIVITY(5), PHYSICAL_EXECUTION(6), SETTLEMENT_ECONOMY(7), WORLD_REGISTRATION(8), COMBAT_COORDINATION(9), RESOURCE_CUSTODY(10),
        RESOURCE_PHYSICAL_EXECUTION(11), EXACT_PHYSICAL_EXECUTION(12), PRODUCTION_STATION(13), LAND_USE(14), CULTIVATION(15), FORESTRY(16), EXTRACTION(17), CLINICAL(18), LOGISTICS(19), TRADE(20), FINANCE(21), RESIDENT_BEHAVIOUR(22), TRANSPORT(23);
        private final int wireTag;
        Kind(int wireTag) { this.wireTag = wireTag; }
        public int wireTag() { return wireTag; }
        public static Kind require(int tag) {
            for (var kind : values()) if (kind.wireTag == tag) return kind;
            throw new IllegalArgumentException("unknown canonical owner kind");
        }
    }

    public CanonicalOwnerId {
        Objects.requireNonNull(world, "owner world");
        Objects.requireNonNull(kind, "owner kind");
        Objects.requireNonNull(subject, "owner subject");
    }
}

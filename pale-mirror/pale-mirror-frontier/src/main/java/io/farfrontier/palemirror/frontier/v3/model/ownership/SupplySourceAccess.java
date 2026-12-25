package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.Function;

/** Which declared stock a resident approaches first and which building passages that approach may use. */
public final class SupplySourceAccess {
    private SupplySourceAccess() { }

    /** Declared storage priority, then distance from the resident. Identities only settle exact ties. */
    public record Rank(int priority, long distance, SubjectId container, SubjectId account) implements Comparable<Rank> {
        private static final Comparator<Rank> ORDER = Comparator.comparingInt((Rank value) -> -value.priority())
                .thenComparingLong(Rank::distance).thenComparing(Rank::container).thenComparing(Rank::account);
        public static Rank of(ContainerRecord container, ShipmentEndpoint endpoint, SubjectId account, SurfaceAnchor from) {
            return new Rank(container.storage().map(ResourceStoragePolicy::priority).orElse(0),
                    endpoint.station().manhattanDistance(from), container.id(), account);
        }
        @Override public int compareTo(Rank other) { return ORDER.compare(this, other); }
    }

    /** Passages of every endpoint the settlement may withdraw from, including finished production. */
    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry, SubjectId home,
            FungibleResourceLedger resources, Function<SubjectId, Optional<ContainerRecord>> containers) {
        return resources.accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container)
                .flatMap(account -> {
                    var custody = (ResourceCustody.Container) account.custody();
                    return containers.apply(custody.containerId()).flatMap(container ->
                            ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), container, home, custody, true)).stream();
                }).distinct().flatMap(endpoint -> ShipmentEndpointComposition.passages(geometry, endpoint).stream()).distinct().toList();
    }
}

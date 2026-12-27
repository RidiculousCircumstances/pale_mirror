package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Resumable choice of a reachable warehouse for an exact item its borrower already carries.
 * Callers supply stores with current space; the choice grants no custody. */
public final class EquipmentReceivingSearch {
    public record Input(FrontierWorldState geometry, SubjectId home, ResidentProfile profile, ActorActuationFacts actor,
            ExactEquipmentState item, List<ResourceStockGenesis.Source> stores, Set<SubjectId> excluded, Set<SurfaceAnchor> excludedContacts) { }

    private final Input input;
    private volatile FrontierWorldState geometry;
    private volatile FrontierWorldState latest;
    private KnownPedestrianRouteKnowledge knowledge;
    private PedestrianAlternativeRoutes<ResourceStockGenesis.Source> approaches;
    private volatile PedestrianRouteCandidates.Progress progress = new PedestrianRouteCandidates.Progress(0, 0, 0, 0, "PREPARING", "");

    public EquipmentReceivingSearch(Input input) {
        this.input = Objects.requireNonNull(input);
        geometry = input.geometry();
        latest = geometry;
    }

    /** An owned warehouse accepting this item. Free space is a separate question. */
    public static boolean permits(ContainerRecord container, ExactEquipmentState item) {
        return ResourceStorageSelection.permits(container, item.item().economicOwnerId(), item.item().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE));
    }

    /** Under common work a tool stays where its work ended: the warehouse the worker already stands at
     * takes it, instead of a second walk to the store that issued it. Empty keeps the current return. */
    public static Optional<ShipmentEndpoint> here(FrontierRuleset rules, SurfaceAnchor standing, ShipmentEndpoint current,
            ExactEquipmentState item, Collection<ResourceStockGenesis.Source> stores, java.util.function.Predicate<ShipmentEndpoint> room) {
        if (rules.labour().commonWork().isEmpty() || current.station().equals(standing)) return Optional.empty();
        return stores.stream().filter(store -> store.container().storage().isPresent() && permits(store.container(), item)
                        && StorageInteractionStations.potential(store.surface().position()).contains(standing))
                .sorted(Comparator.comparing(store -> store.container().id()))
                .<ShipmentEndpoint>map(store -> store.container().storage().orElseThrow().endpoint().withStation(standing))
                .filter(room).findFirst();
    }

    /** Nearest declared contact first. */
    public static Comparator<ResourceStockGenesis.Source> nearest(SurfaceAnchor origin) {
        return Comparator.comparingLong(value -> value.container().storage().orElseThrow().endpoint().station().manhattanDistance(origin));
    }

    public void observe(FrontierWorldState current) { latest = Objects.requireNonNull(current); }
    public boolean currentGeometry() { return KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest); }
    public boolean exhausted() { return approaches != null && approaches.exhausted(); }
    public PedestrianRouteCandidates.Progress progress() { return progress; }

    public Optional<ShipmentEndpoint> advance() {
        if (!currentGeometry()) {
            geometry = latest;
            knowledge = null;
            if (approaches != null) approaches.refreshDescriptions();
        }
        var origin = input.actor().location().supportingSurface();
        if (knowledge == null) {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.home(), origin));
            input.stores().forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
            knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.profile(), input.actor(), passages);
        }
        if (approaches == null) approaches = PedestrianAlternativeRoutes.sharedSearch(input.stores().stream()
                        .filter(store -> !input.excluded().contains(store.container().id()) && permits(store.container(), input.item())).toList(),
                store -> StorageInteractionStations.potential(store.surface().position(), store.container().storage().orElseThrow().endpoint().station()), 8);
        var chosen = approaches.advance(knowledge::routeToAnyRequest, origin,
                point -> !input.excludedContacts().contains(point) && knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point),
                PreparationSliceBudget.bounded(128));
        progress = approaches.progress();
        return chosen.flatMap(value -> value).map(value -> value.value().container().storage().orElseThrow()
                .endpoint().withStation(value.route().destination().orElseThrow()));
    }
}

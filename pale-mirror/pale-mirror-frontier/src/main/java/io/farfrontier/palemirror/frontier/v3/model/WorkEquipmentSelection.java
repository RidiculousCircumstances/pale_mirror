package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentRequirements;
import java.util.*;

/** Shared equipment discovery. Work owners declare requirements and unavailable exact identities. */
public final class WorkEquipmentSelection {
    public record Selection(ExactItemStack item, ShipmentEndpoint source, Optional<PedestrianRouteReceipt> route) { }

    /** Sufficient negative evidence only: no owned container item supports the
     * declared requirements. Claims, storage access and routes cannot make an
     * absent capability available. Held items are not recruitment sources. */
    public static final class StoredAbsence {
        private final FrontierBootstrap bootstrap;
        private final SubjectId owner;
        private final EquipmentRequirements requirements;
        private final List<ExactItemStack> items;
        private StoredAbsence(FrontierWorldState state, SubjectId owner, EquipmentRequirements requirements, List<ExactItemStack> items) {
            this.bootstrap=state.bootstrap();this.owner=owner;this.requirements=requirements;this.items=items;
        }
        public boolean current(FrontierWorldState state, SubjectId expectedOwner, EquipmentRequirements expectedRequirements) {
            return state.bootstrap()==bootstrap && owner.equals(expectedOwner) && requirements.equals(expectedRequirements)
                    && items.equals(ExactItemReadIndex.stored(state.inventory(),owner));
        }
    }
    public static Optional<StoredAbsence> storedAbsence(FrontierWorldState state, SubjectId owner, EquipmentRequirements requirements) {
        var items=ExactItemReadIndex.stored(state.inventory(),owner);
        return items.stream().anyMatch(item->requirements.serviceable(state.bootstrap().ruleset().tools(),item))
                ? Optional.empty():Optional.of(new StoredAbsence(state,owner,requirements,items));
    }

    /** Cheap necessary admission, without choosing a worker route or evaluating market demand. */
    public static boolean hasAvailable(FrontierWorldState state, SubjectId owner,
            EquipmentRequirements requirements, Set<SubjectId> unavailable) {
        return ExactItemReadIndex.owned(state.inventory(), owner).stream()
                .anyMatch(item -> available(state, owner, item, requirements, unavailable));
    }

    public static Optional<Selection> select(FrontierWorldState state, SubjectId owner, SubjectId actor,
            EquipmentRequirements requirements, Set<SubjectId> unavailable) {
        var origin=Objects.requireNonNull(state.actorLocations().get(actor),"equipment worker").supportingSurface();
        var triedStores = new HashSet<SubjectId>();
        KnownPedestrianNavigation.RouteUnavailable waiting = null;
        for (var item : ExactItemReadIndex.owned(state.inventory(), owner).stream()
                .filter(value -> available(state, owner, value, requirements, unavailable))
                .sorted(Comparator.comparingLong((ExactItemStack item) -> distance(origin, endpoint(state, item).station()))
                        .thenComparing(ExactItemStack::id)).toList()) {
            var source = endpoint(state, item);
            if (!triedStores.add(source.containerId())) continue;
            try {
                var approach = ResourceStorageNavigation.selectApproach(state, actor, origin, source);
                if (approach.isEmpty()) continue;
                source = approach.orElseThrow();
                var route = ResourceStorageNavigation.plannedPath(state, actor, origin, source);
                return Optional.of(new Selection(item, source, route.size() > 1
                        ? Optional.of(new PedestrianRouteReceipt(route)) : Optional.empty()));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailableRoute) {
                if (unavailableRoute.status() == PedestrianRouteResult.Status.PLANNING) throw unavailableRoute;
                if (unavailableRoute.status() != PedestrianRouteResult.Status.NO_PATH) waiting = unavailableRoute;
            }
        }
        if (waiting != null) throw waiting;
        return Optional.empty();
    }

    public static final class Search {
        private final SubjectId owner;
        private final SubjectId actor;
        private final SurfaceAnchor origin;
        private final EquipmentRequirements requirements;
        private final List<ResourceStorageRouteSearch.Candidate<ExactItemStack>> candidates;
        private final Map<ExactItemStack, ShipmentEndpoint> eligible;
        private final ResourceStorageRouteSearch<ExactItemStack> routes;
        private Search(FrontierWorldState state,SubjectId owner,SubjectId actor,
                EquipmentRequirements requirements,Set<SubjectId> unavailable) {
            this.owner=owner;this.actor=actor;
            this.origin=Objects.requireNonNull(state.actorLocations().get(actor),"equipment worker").supportingSurface();this.requirements=requirements;
            candidates=candidates(state,owner,this.origin,requirements,unavailable);
            eligible=eligible(state,owner,requirements,unavailable);
            routes=new ResourceStorageRouteSearch<>(state,actor,candidates);
        }
        public boolean advance(int operations){return routes.advance(operations);}
        public boolean waiting(){return routes.waiting();}
        public Set<SubjectId> wakeKeys() {
            var keys=new HashSet<SubjectId>(List.of(actor,owner));
            candidates.forEach(candidate->{keys.add(candidate.value().id());keys.add(candidate.endpoint().containerId());});
            return Set.copyOf(keys);
        }
        public Optional<Selection> selection(){return routes.found().map(found->new Selection(found.value(),found.endpoint(),found.route()));}
        /** Positive choices need their own current exact stock and route. A
         * negative choice also retains the full eligible local candidate set. */
        public java.util.function.BiPredicate<FrontierWorldState,Set<SubjectId>> proof() {
            var selected=selection();var expected=eligible;var requestedOwner=owner;
            var requestedRequirements=requirements;var routeProof=routes.proof();
            return (state,unavailable)->(selected.isPresent()?available(state,requestedOwner,selected.orElseThrow().item(),requestedRequirements,unavailable)
                    :expected.equals(eligible(state,requestedOwner,requestedRequirements,unavailable))) && routeProof.test(state);
        }
        public boolean current(FrontierWorldState state,Set<SubjectId> unavailable){return proof().test(state,unavailable);}
    }
    public static Search search(FrontierWorldState state,SubjectId owner,SubjectId actor,
            EquipmentRequirements requirements,Set<SubjectId> unavailable) {
        return new Search(state,owner,actor,requirements,Set.copyOf(unavailable));
    }
    private static List<ResourceStorageRouteSearch.Candidate<ExactItemStack>> candidates(FrontierWorldState state,SubjectId owner,
            SurfaceAnchor origin,EquipmentRequirements requirements,Set<SubjectId> unavailable) {
        var stores=new HashSet<SubjectId>();
        return ExactItemReadIndex.owned(state.inventory(),owner).stream()
                .filter(item->available(state,owner,item,requirements,unavailable))
                .sorted(Comparator.comparingLong((ExactItemStack item)->distance(origin,endpoint(state,item).station())).thenComparing(ExactItemStack::id))
                .filter(item->stores.add(endpoint(state,item).containerId()))
                .map(item->new ResourceStorageRouteSearch.Candidate<>(item,endpoint(state,item))).toList();
    }
    /** Refusal validation compares the local source set without sorting or
     * choosing a representative item at each store again on the writer. */
    private static Map<ExactItemStack, ShipmentEndpoint> eligible(FrontierWorldState state, SubjectId owner,
            EquipmentRequirements requirements, Set<SubjectId> unavailable) {
        var result = new HashMap<ExactItemStack, ShipmentEndpoint>();
        for (var item : ExactItemReadIndex.owned(state.inventory(), owner))
            if (available(state, owner, item, requirements, unavailable)) result.put(item, endpoint(state, item));
        return Map.copyOf(result);
    }

    public static boolean available(FrontierWorldState state, SubjectId owner, ExactItemStack item,
            EquipmentRequirements requirements, Set<SubjectId> unavailable) {
        if (item == null || !item.equals(state.inventory().items().get(item.id())) || !item.economicOwnerId().equals(owner)
                || unavailable.contains(item.id()) || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !WorkEquipmentStorage.sourceAvailable(state, item, slot.containerId())) return false;
        return requirements.serviceable(state.bootstrap().ruleset().tools(), item);
    }
    private static ShipmentEndpoint endpoint(FrontierWorldState state, ExactItemStack item) {
        return state.inventory().containers().get(((InventoryCustody.ContainerSlot) item.custody()).containerId())
                .storage().orElseThrow().endpoint();
    }
    private static long distance(SurfaceAnchor a, SurfaceAnchor b) {
        return Math.abs((long) a.x() - b.x()) + Math.abs((long) a.y() - b.y()) + Math.abs((long) a.z() - b.z());
    }
    private WorkEquipmentSelection() { }
}

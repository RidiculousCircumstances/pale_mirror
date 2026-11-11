package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Exact equipment shares storage policy and navigation, but requires a whole free item slot. */
public final class WorkEquipmentStorage {
    /** Exact source custody and storage ownership are shared by selection and HOT/COLD issue. */
    public static boolean sourceAvailable(FrontierWorldState state, ExactItemStack item,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId container) {
        return item != null && item.equals(state.inventory().items().get(item.id()))
                && item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(container)
                && ResourceStorageSelection.permitsWithdrawal(state.inventory(), container, item.economicOwnerId(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                && !ReferenceContainerCustody.blocksCanonicalUse(state, container);
    }
    public static boolean available(FrontierWorldState state, ExactItemStack item, ShipmentEndpoint endpoint) {
        var record = state.inventory().containers().get(endpoint.containerId());
        return record != null && record.storage().filter(policy -> policy.endpoint().withStation(endpoint.station()).equals(endpoint)).isPresent()
                && ResourceStorageSelection.permits(state.inventory(), endpoint.containerId(), item.economicOwnerId(),
                    item.itemKind(), Set.of(ResourceStorageRole.WAREHOUSE))
                && ContainerStorageAdmission.first(state, endpoint.containerId(), Optional.empty(), slot -> false).isPresent();
    }
    public static Optional<ShipmentEndpoint> select(FrontierWorldState state, ExactItemStack item, SurfaceAnchor origin, UnitNavigationProfile profile) {
        KnownPedestrianNavigation.RouteUnavailable waiting = null;
        for (var endpoint : ResourceStorageSelection.candidates(state, item.economicOwnerId(), item.itemKind(), origin,
                Set.of(ResourceStorageRole.WAREHOUSE))) {
            if (!available(state, item, endpoint)) continue;
            try {
                var selected = ResourceStorageNavigation.selectApproach(state, origin, profile, endpoint);
                if (selected.isEmpty()) continue;
                ResourceStorageNavigation.plannedPath(state, origin, profile, selected.orElseThrow());
                return selected;
            }
            catch (KnownPedestrianNavigation.RouteUnavailable pending) {
                if (pending.status() != PedestrianRouteResult.Status.NO_PATH) waiting = pending;
            }
        }
        if (waiting != null) throw waiting;
        return Optional.empty();
    }
    /** Producer-retained discovery. An unfinished higher-ranked receiver waits
     * on its addressed route rather than issuing speculative work at every port. */
    public static final class Search {
        private final ExactItemStack item;
        private final SurfaceAnchor origin;
        private final List<ResourceStorageRouteSearch.Candidate<ShipmentEndpoint>> candidates;
        private final ResourceStorageRouteSearch<ShipmentEndpoint> routes;
        private Search(FrontierWorldState state,ExactItemStack item,SurfaceAnchor origin,UnitNavigationProfile profile) {
            this.item=item;this.origin=origin;candidates=candidates(state,item,origin);
            routes=new ResourceStorageRouteSearch<>(state,origin,profile,candidates);
        }
        public boolean advance(int operations){return routes.advance(operations);}
        public boolean waiting(){return routes.waiting();}
        public Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> wakeKeys() {
            var keys=new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();keys.add(item.id());
            candidates.forEach(candidate->keys.add(candidate.endpoint().containerId()));return Set.copyOf(keys);
        }
        public Optional<ShipmentEndpoint> selection(){return routes.found().map(ResourceStorageRouteSearch.Found::endpoint);}
        public java.util.function.Predicate<FrontierWorldState> proof() {
            var selected=selection();var expected=candidates;var exactItem=item;var requestedOrigin=origin;var routeProof=routes.proof();
            return state->exactItem.equals(state.inventory().items().get(exactItem.id()))
                    && (selected.isPresent()?available(state,exactItem,selected.orElseThrow()):expected.equals(candidates(state,exactItem,requestedOrigin)))
                    && routeProof.test(state);
        }
        public boolean current(FrontierWorldState state){return proof().test(state);}
    }
    public static Search search(FrontierWorldState state,ExactItemStack item,SurfaceAnchor origin,UnitNavigationProfile profile) {
        return new Search(state,item,origin,profile);
    }
    private static List<ResourceStorageRouteSearch.Candidate<ShipmentEndpoint>> candidates(FrontierWorldState state,ExactItemStack item,SurfaceAnchor origin) {
        return ResourceStorageSelection.candidates(state,item.economicOwnerId(),item.itemKind(),origin,Set.of(ResourceStorageRole.WAREHOUSE)).stream()
                .filter(endpoint->available(state,item,endpoint)).map(endpoint->new ResourceStorageRouteSearch.Candidate<>(endpoint,endpoint)).toList();
    }
    private WorkEquipmentStorage() { }
}

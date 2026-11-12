package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import java.util.*;

/** Source adapters expose existing custody, never mint stock or infer title from location. */
public final class ResourceSourceDiscovery {
    private record Ground(ResourceCustody.Ground custody, List<PhysicalStackBinding> bindings) {
        Ground { bindings = List.copyOf(bindings); }
        boolean bound() {
            return bindings.size() == 1 && bindings.getFirst().address() instanceof PhysicalStackAddress.WorldEntity address
                    && address.entityId().equals(custody.entityId());
        }
    }
    private record Inputs(SubjectId home, Optional<String> item, boolean buffers,
                          Map<SubjectId, ShipmentEndpoint> storage, Map<SubjectId, Ground> grounds) {
        Inputs { storage = Map.copyOf(storage); grounds = Map.copyOf(grounds); }
        static Inputs capture(FrontierWorldState state, SubjectId home, Optional<String> item, boolean buffers) {
            var storage = new HashMap<SubjectId, ShipmentEndpoint>(); var grounds = new HashMap<SubjectId, Ground>();
            if (buffers) for (var id : ResourceStorageSelection.declaredContainers(state.inventory(), home, Set.of(ResourceStorageRole.LOCAL_BUFFER)))
                storage.put(id, state.inventory().containers().get(id).storage().orElseThrow().endpoint());
            var ledger = state.inventory().fungibleResources();
            for (var account : FungibleResourceReadIndex.groundAccounts(ledger, home))
                if (item.map(kind -> ledger.unclaimedQuantity(account.id(), home, kind) > 0).orElse(true))
                    grounds.put(account.id(), new Ground((ResourceCustody.Ground) account.custody(), FungibleBindingReadIndex.forAccount(ledger, account.id())));
            return new Inputs(home, item, buffers, storage, grounds);
        }
        boolean current(FrontierWorldState state) { return equals(capture(state, home, item, buffers)); }
    }
    public static final class Read {
        private final FrontierBootstrap bootstrap;
        private final Inputs inputs;
        private final List<ResourceSourceEndpoint> endpoints;
        private final Optional<PedestrianGeometryRevision> geometry;
        private final Set<PedestrianGeometryRevision.Region> regions;
        private Read(FrontierBootstrap bootstrap, Inputs inputs, List<ResourceSourceEndpoint> endpoints,
                     Optional<PedestrianGeometryRevision> geometry, Set<PedestrianGeometryRevision.Region> regions) {
            this.bootstrap = bootstrap; this.inputs = inputs; this.endpoints = List.copyOf(endpoints);
            this.geometry = geometry; this.regions = Set.copyOf(regions);
        }
        public List<ResourceSourceEndpoint> endpoints() { return endpoints; }
        /** No interaction-station discovery or route acquisition on publication. */
        public boolean current(FrontierWorldState state) {
            return state.bootstrap() == bootstrap && inputs.current(state) && geometry.map(prior ->
                    KnownPedestrianRouteKnowledge.forPublicJourney(state, inputs.home(), List.of()).geometry().regionalRevision()
                            .map(fresh -> fresh.matches(prior, regions)).orElse(false)).orElse(true);
        }
    }
    public static final class Preparation {
        private final FrontierWorldState snapshot;
        private final SubjectId home;
        private final Optional<String> item;
        private final boolean buffers;
        private Inputs inputs;
        private List<SubjectId> grounds;
        private final List<ResourceSourceEndpoint> endpoints = new ArrayList<>();
        private record Station(SurfaceAnchor anchor, long distance, int ordinal) { }
        private PriorityQueue<Station> stations;
        private int ordinal;
        private final Set<PedestrianGeometryRevision.Region> regions = new HashSet<>();
        private KnownPedestrianRouteKnowledge knowledge;
        private int ground, column, level;
        private List<SurfaceAnchor> levels;
        private Read result;
        private Preparation(FrontierWorldState snapshot, SubjectId home, Optional<String> item, boolean buffers) {
            this.snapshot = snapshot; this.home = home; this.item = item; this.buffers = buffers;
        }
        public boolean advance(PreparationSliceBudget budget) {
            if (result != null) return true;
            if (inputs == null) {
                if (!budget.tryAcquire()) return false;
                inputs = Inputs.capture(snapshot, home, item, buffers);
                inputs.storage().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(row -> endpoints.add(row.getValue()));
                grounds = inputs.grounds().keySet().stream().sorted().toList();
            }
            while (ground < grounds.size()) {
                if (!budget.tryAcquire()) return false;
                var current = inputs.grounds().get(grounds.get(ground));
                if (!current.bound()) { ground++; continue; }
                if (knowledge == null) knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(snapshot, home, List.of());
                if (stations == null) stations = new PriorityQueue<>(Comparator.comparingLong(Station::distance)
                        .thenComparingInt(value -> value.anchor().x()).thenComparingInt(value -> value.anchor().z()).thenComparingInt(Station::ordinal));
                if (column == 49) {
                    if (!stations.isEmpty()) {
                        endpoints.add(new ResourceSourceEndpoint.Ground(home, current.custody(), stations.remove().anchor(),
                                current.bindings().getFirst().authorityEpoch()));
                        continue;
                    }
                    stations = null; ground++; column = level = ordinal = 0; levels = null; continue;
                }
                if (levels == null) {
                    var position = current.custody().position().offset(column / 7 - 3, 0, column % 7 - 3);
                    // Body/contact reads may consult neighbouring collision columns.
                    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                        regions.add(PedestrianGeometryRevision.Region.at(position.offset(x, 0, z)));
                    levels = knowledge.surfacesAt(position.x(), position.z());
                }
                if (level == levels.size()) { column++; level = 0; levels = null; continue; }
                var station = levels.get(level++);
                if (!knowledge.geometry().blocked(station) && BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(station, current.custody().position()))
                    stations.add(new Station(station, Math.abs((long) station.x() - current.custody().position().x())
                            + Math.abs((long) station.y() - current.custody().position().y())
                            + Math.abs((long) station.z() - current.custody().position().z()), ordinal++));
            }
            var revisions = knowledge == null ? Optional.<PedestrianGeometryRevision>empty()
                    : Optional.of(knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions));
            result = new Read(snapshot.bootstrap(), inputs, endpoints, revisions, regions); return true;
        }
        public Read result() {
            if (result == null) throw new IllegalStateException("source discovery is not complete");
            return result;
        }
    }
    public static Preparation prepareLocalHaulSources(FrontierWorldState state, SubjectId home) {
        return new Preparation(state, home, Optional.empty(), true);
    }
    public static List<ResourceSourceEndpoint> localHaulSources(FrontierWorldState state, SubjectId home) {
        return complete(prepareLocalHaulSources(state, home)).endpoints();
    }
    public static List<ResourceSourceEndpoint> groundSources(FrontierWorldState state, SubjectId home, String kind) {
        return complete(new Preparation(state, home, Optional.of(kind), false)).endpoints();
    }
    private static Read complete(Preparation preparation) {
        while (!preparation.advance(PreparationSliceBudget.inline()))
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("source discovery interrupted");
        return preparation.result();
    }
    private ResourceSourceDiscovery() { }
}

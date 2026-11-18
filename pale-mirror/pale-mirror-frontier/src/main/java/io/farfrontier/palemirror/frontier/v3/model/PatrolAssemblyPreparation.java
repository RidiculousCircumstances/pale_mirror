package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Disposable admission search. One caller owns its cursors; only a complete
 * selected immutable assembly can leave this preparation. No bodies move here. */
public final class PatrolAssemblyPreparation {
    private static final ImmutableResultView<TraversalTopologyId, Graph> GRAPHS = new ImmutableResultView<>(16);
    public static final class Selection {
        private final SubjectId owner;
        private final Settlement home;
        private final RouteUnitManifest unit;
        private final TraversalTopology inspection;
        private final PatrolAssembly assembly;
        private Selection(PatrolAssemblyPreparation source, RouteUnitManifest unit, PatrolAssembly assembly) {
            owner = source.owner; home = source.home; inspection = source.inspection; this.unit = unit; this.assembly = assembly;
        }
        public void require(StrategicTask task, Settlement declared) {
            if (task.kind() != StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE || !task.id().equals(owner)
                    || !task.ownerId().equals(home.id()) || !home.equals(declared))
                throw new IllegalArgumentException("patrol assembly selection has a foreign task or home");
        }
        public RouteUnitManifest unit() { return unit; }
        public TraversalTopology inspection() { return inspection; }
        public PatrolAssembly assembly() { return assembly; }
    }
    public record Outcome(Optional<Selection> selected) {
        public Outcome { Objects.requireNonNull(selected); }
    }
    public record Person(ResidentProfile profile, ActorLocation location) {
        public Person { Objects.requireNonNull(profile); Objects.requireNonNull(location); }
    }
    private final Map<SubjectId, Person> people;
    private final SubjectId owner;
    private final Settlement home;
    private final TraversalTopology inspection;
    private final List<SurfaceAnchor> route;
    private final Optional<RouteUnitManifest> directFormation;
    private final GraphBuilder graphBuilder;
    private final List<Object> graphInputs;
    private final TraversalTopologyId graphKey;
    private Graph graph;
    // A captured resident has one origin. This preparation can query no more
    // origins than its immutable home's declared resident roster.
    private final Map<SurfaceAnchor, List<List<SurfaceAnchor>>> paths = new HashMap<>();

    public PatrolAssemblyPreparation(FrontierWorldState state, SubjectId owner, Settlement home, TraversalTopology inspection) {
        this(state.bootstrap(), owner, home, inspection, state.humanPopulation().residents().values().stream()
                .filter(value -> value.settlementId().equals(home.id())).collect(java.util.stream.Collectors.toMap(ResidentProfile::id,
                    value -> new Person(value, state.actorLocations().get(value.id())))));
    }
    /** Independent owners supply current profile/body publications explicitly. */
    public PatrolAssemblyPreparation(FrontierBootstrap bootstrap, SubjectId owner, Settlement home, TraversalTopology inspection,
            Map<SubjectId, Person> people) {
        this(bootstrap, owner, home, inspection, people, Map.of());
    }
    /** Reuse the formation search over complete caller-prepared public approaches.
     * These paths are declared inputs, never permission to discover another task. */
    public PatrolAssemblyPreparation(FrontierBootstrap bootstrap, SubjectId owner, Settlement home, TraversalTopology inspection,
            Map<SubjectId, Person> people, Map<SubjectId, List<SurfaceAnchor>> approaches) {
        this(bootstrap, owner, home, inspection, people, approaches, Optional.empty());
    }
    /** Current roadside guards approach their own final column cells directly;
     * they need not cross the shared Hall port and double back through each other. */
    public static PatrolAssemblyPreparation forFormation(FrontierBootstrap bootstrap, SubjectId owner, Settlement home, TraversalTopology inspection,
            Map<SubjectId, Person> people, RouteUnitManifest unit, Map<SubjectId, List<SurfaceAnchor>> approaches) {
        return new PatrolAssemblyPreparation(bootstrap, owner, home, inspection, people, approaches, Optional.of(unit));
    }
    private PatrolAssemblyPreparation(FrontierBootstrap bootstrap, SubjectId owner, Settlement home, TraversalTopology inspection,
            Map<SubjectId, Person> people, Map<SubjectId, List<SurfaceAnchor>> approaches, Optional<RouteUnitManifest> directFormation) {
        this.owner = Objects.requireNonNull(owner); this.people = Map.copyOf(people);
        this.directFormation = Objects.requireNonNull(directFormation);
        this.home = Objects.requireNonNull(home); this.inspection = Objects.requireNonNull(inspection);
        if (!home.equals(FrontierWorldStateSupport.settlement(bootstrap, home.id()))
                || people.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().profile().id())
                    || !entry.getValue().profile().settlementId().equals(home.id())))
            throw new IllegalArgumentException("patrol preparation has a foreign home declaration");
        route = inspection.linearCorridorSurfaces();
        if (route.size() < 3) throw new IllegalArgumentException("patrol assembly requires a surveyed first route edge");
        if (directFormation.filter(value -> value.kind() != RouteUnitKind.PATROL || !value.ownerId().equals(owner)
                || !Set.copyOf(value.memberIds()).equals(people.keySet()) || !approaches.keySet().equals(people.keySet())).isPresent())
            throw new IllegalArgumentException("direct formation approaches lost their explicitly selected unit");
        if (!approaches.isEmpty()) {
            if (!approaches.keySet().equals(people.keySet())) throw new IllegalArgumentException("incomplete prepared patrol approaches");
            for (var entry : approaches.entrySet()) {
                var path = List.copyOf(entry.getValue()); var origin = people.get(entry.getKey()).location().supportingSurface();
                var target = directFormation.filter(value -> value.leaderId().equals(entry.getKey())).isPresent() ? route.get(1) : route.getFirst();
                if (path.isEmpty() || path.size() > TraversalTopology.MAX_NODES || !path.getFirst().equals(origin) || !path.getLast().equals(target))
                    throw new IllegalArgumentException("patrol approach changed its exact origin or entry");
                paths.put(origin, List.of(path));
            }
            graphInputs = List.of(); graphKey = inspection.id(); graphBuilder = null; return;
        }
        var ingress = SettlementResidentIngressPlan.compile(bootstrap.bounds(), bootstrap.terrain(), home,
                SettlementBeds.declaredCapacity(home));
        graphInputs = List.of(ingress.topology().nodes(), ingress.topology().edges()); graphKey = ingress.topology().id();
        graph = GRAPHS.find(graphInputs, graphKey).orElse(null);
        graphBuilder = graph == null ? new GraphBuilder(ingress.topology()) : null;
    }
    public Pair pair(RouteUnitManifest unit) { return new Pair(unit); }

    public final class Pair {
        private final RouteUnitManifest unit;
        private final SurfaceAnchor leaderOrigin, scoutOrigin;
        private final SubjectId scout;
        private PathsPreparation pathWork;
        private List<List<SurfaceAnchor>> leaderPaths, scoutPaths;
        private int leaderIndex, scoutIndex;
        private Capacity capacity;
        private List<SurfaceAnchor> selectedLeader, selectedScout;
        private Outcome completed;
        private Pair(RouteUnitManifest unit) {
            this.unit = Objects.requireNonNull(unit);
            if (directFormation.filter(value -> !value.equals(unit)).isPresent()) throw new IllegalArgumentException("prepared approaches changed their declared unit");
            if (unit.kind() != RouteUnitKind.PATROL || !unit.ownerId().equals(owner) || unit.memberIds().size() != 2
                    || !unit.id().equals(RouteUnitManifest.idFor(RouteUnitKind.PATROL, owner)))
                throw new IllegalArgumentException("patrol assembly requires its exact two-member unit");
            for (var actor : unit.memberIds()) {
                var person = people.get(actor); var resident = person == null ? null : person.profile(); var body = person == null ? null : person.location();
                if (resident == null || !resident.settlementId().equals(home.id()) || body == null || body.condition().status() != ActorLifeStatus.ALIVE)
                    throw new IllegalArgumentException("patrol assembly actor is missing, dead or foreign");
            }
            scout = unit.memberIds().stream().filter(actor -> !actor.equals(unit.leaderId())).findFirst().orElseThrow();
            leaderOrigin = people.get(unit.leaderId()).location().supportingSurface();
            scoutOrigin = people.get(scout).location().supportingSurface();
            if (leaderOrigin.equals(scoutOrigin)) completed = new Outcome(Optional.empty());
        }
        /** Graph exploration and simulation consume this many work units.
         * Completing a phase yields before the next one. Immutable result
         * construction remains a separately profiled phase. */
        public Optional<Outcome> advance(int allowance) {
            if (allowance < 1) throw new IllegalArgumentException("positive patrol preparation allowance required");
            if (completed != null) return Optional.of(completed);
            if (graph == null && (!paths.containsKey(leaderOrigin) || !paths.containsKey(scoutOrigin))) {
                Objects.requireNonNull(graphBuilder).advance(allowance).ifPresent(value -> graph = GRAPHS.get(graphInputs, graphKey, () -> value));
                return Optional.empty();
            }
            if (leaderPaths == null || scoutPaths == null) {
                var origin = leaderPaths == null ? leaderOrigin : scoutOrigin;
                var cached = paths.get(origin);
                if (cached != null) acceptPaths(cached);
                else {
                    if (pathWork == null) pathWork = new PathsPreparation(graph, origin, route.getFirst());
                    pathWork.advance(allowance).ifPresent(value -> { paths.put(origin, value); acceptPaths(value); pathWork = null; });
                }
                return Optional.empty();
            }
            if (leaderPaths.isEmpty() || scoutPaths.isEmpty() || leaderIndex >= leaderPaths.size()) return finish(Optional.empty());
            if (capacity == null) {
                selectedLeader = leaderPaths.get(leaderIndex); selectedScout = scoutPaths.get(scoutIndex);
                // The original compiler rejects a zero-edge ingress declaration.
                if (selectedScout.size() < 2 && directFormation.isEmpty()) return finish(Optional.empty());
                var members = new LinkedHashMap<SubjectId, PatrolAssembly.Member>();
                members.put(unit.leaderId(), member(unit.leaderId(), selectedLeader, TraversalAvailability.OPEN));
                members.put(scout, member(scout, selectedScout, TraversalAvailability.OPEN));
                capacity = new Capacity(new PatrolAssembly(members));
                return Optional.empty();
            }
            var reached = capacity.advance(allowance);
            if (reached.isEmpty()) return Optional.empty();
            if (reached.orElseThrow()) {
                var members = new LinkedHashMap<SubjectId, PatrolAssembly.Member>();
                members.put(unit.leaderId(), member(unit.leaderId(), selectedLeader, inspection.edgeAfterCursor(0).availability()));
                members.put(scout, member(scout, selectedScout, TraversalAvailability.OPEN));
                return finish(Optional.of(new Selection(PatrolAssemblyPreparation.this, unit, new PatrolAssembly(members))));
            }
            capacity = null;
            if (++scoutIndex == scoutPaths.size()) { scoutIndex = 0; leaderIndex++; }
            return Optional.empty();
        }
        private void acceptPaths(List<List<SurfaceAnchor>> value) { if (leaderPaths == null) leaderPaths = value; else scoutPaths = value; }
        private PatrolAssembly.Member member(SubjectId actor, List<SurfaceAnchor> path, TraversalAvailability availability) {
            if (directFormation.isEmpty()) return PatrolAssemblyCorridor.member(owner, actor, path,
                    actor.equals(unit.leaderId()) ? route.get(1) : null, availability);
            if (path.size() > 1) return PatrolAssemblyCorridor.member(owner, actor, path, null, TraversalAvailability.OPEN);
            // An observed body already at its final cell retains the declared
            // first edge at its terminal cursor; no physical step is fabricated.
            var edge = actor.equals(unit.leaderId()) ? List.of(route.getFirst(), route.get(1)) : List.of(route.get(1), route.getFirst());
            var held = PatrolAssemblyCorridor.member(owner, actor, edge, null, TraversalAvailability.OPEN);
            return new PatrolAssembly.Member(held.topology(), 1);
        }
        private Optional<Outcome> finish(Optional<Selection> selected) { completed = new Outcome(selected); return Optional.of(completed); }
    }
    static boolean canReachFormation(PatrolAssembly assembly) {
        var work = new Capacity(assembly); Optional<Boolean> result;
        do { result = work.advance(512); } while (result.isEmpty());
        return result.orElseThrow();
    }
    private static final class Capacity {
        private PatrolAssembly current;
        private final int limit;
        private int advanced;
        private Boolean completed;
        private Capacity(PatrolAssembly assembly) {
            current = assembly; limit = assembly.members().values().stream().mapToInt(member -> member.corridor().size() - 1).sum();
        }
        Optional<Boolean> advance(int allowance) {
            if (completed != null) return Optional.of(completed);
            var budget = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(allowance);
            while (budget.tryAcquire()) {
                if (current.complete()) { completed = true; return Optional.of(true); }
                if (advanced > limit) throw new IllegalStateException("bounded patrol ingress exceeded its retained transition count");
                var safe = current.safeAdvances();
                if (safe.isEmpty()) { completed = false; return Optional.of(false); }
                current = current.advanceFormation(); advanced++;
            }
            return Optional.empty();
        }
    }
    private record Graph(Map<TraversalNodeId, SurfaceAnchor> nodes, Map<SurfaceAnchor, TraversalNodeId> first,
                         Map<TraversalNodeId, NavigableSet<TraversalNodeId>> children) {
        Iterator<TraversalNodeId> outgoing(TraversalNodeId node, boolean reverse) {
            var found = children.get(node);
            return found == null ? Collections.emptyIterator() : reverse ? found.descendingIterator() : found.iterator();
        }
    }
    private static final class GraphBuilder {
        private final TraversalTopology topology;
        private final Iterator<Map.Entry<TraversalNodeId, SurfaceAnchor>> nodes;
        private final Iterator<TraversalTopology.Edge> edges;
        private final Map<SurfaceAnchor, TraversalNodeId> first = new HashMap<>();
        private final Map<TraversalNodeId, NavigableSet<TraversalNodeId>> children = new HashMap<>();
        private Graph completed;
        private GraphBuilder(TraversalTopology topology) { this.topology = topology; nodes = topology.nodes().entrySet().iterator(); edges = topology.edges().iterator(); }
        Optional<Graph> advance(int allowance) {
            if (completed != null) return Optional.of(completed);
            var budget = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(allowance);
            while (budget.tryAcquire()) {
                if (nodes.hasNext()) { var node = nodes.next(); first.putIfAbsent(node.getValue(), node.getKey()); }
                else if (edges.hasNext()) {
                    var edge = edges.next();
                    if (edge.kind() == TraversalKind.PEDESTRIAN && edge.traversableBy(TraversalCapability.PEDESTRIAN))
                        children.computeIfAbsent(edge.from(), ignored -> new TreeSet<>(Comparator.comparing(TraversalNodeId::value))).add(edge.to());
                } else {
                    // No mutable graph reference escapes this single-owner search.
                    completed = new Graph(topology.nodes(), Collections.unmodifiableMap(first), Collections.unmodifiableMap(children));
                    return Optional.of(completed);
                }
            }
            return Optional.empty();
        }
    }
    private static final class PathSearch {
        private final Graph graph;
        private final TraversalNodeId start, target, prohibited;
        private final boolean reverse;
        private final Map<TraversalNodeId, TraversalNodeId> previous = new HashMap<>();
        private final ArrayDeque<TraversalNodeId> frontier = new ArrayDeque<>();
        private Iterator<TraversalNodeId> outgoing = Collections.emptyIterator();
        private TraversalNodeId current, reconstruct;
        private final ArrayDeque<SurfaceAnchor> route = new ArrayDeque<>();
        private Optional<List<SurfaceAnchor>> completed;
        private PathSearch(Graph graph, SurfaceAnchor origin, SurfaceAnchor destination, boolean reverse, TraversalNodeId prohibited) {
            this.graph = graph; this.reverse = reverse; this.prohibited = prohibited;
            start = graph.first().get(origin); target = graph.first().get(destination);
            if (start == null || target == null) completed = Optional.empty();
            else { frontier.add(start); previous.put(start, start); }
        }
        Optional<Optional<List<SurfaceAnchor>>> advance(int allowance) {
            if (completed != null) return Optional.of(completed);
            var budget = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(allowance);
            while (budget.tryAcquire()) {
                if (reconstruct != null) {
                    route.addFirst(graph.nodes().get(reconstruct));
                    if (reconstruct.equals(start)) { completed = Optional.of(List.copyOf(route)); return Optional.of(completed); }
                    reconstruct = previous.get(reconstruct);
                } else if (outgoing.hasNext()) {
                    var next = outgoing.next();
                    if (!next.equals(prohibited) && previous.putIfAbsent(next, current) == null) frontier.addLast(next);
                } else if (frontier.isEmpty()) { completed = Optional.empty(); return Optional.of(completed); }
                else {
                    current = frontier.removeFirst();
                    if (current.equals(target)) reconstruct = current;
                    else outgoing = graph.outgoing(current, reverse);
                }
            }
            return Optional.empty();
        }
    }
    private static final class PathsPreparation {
        private final Graph graph;
        private final SurfaceAnchor origin, target;
        private final LinkedHashSet<List<SurfaceAnchor>> paths = new LinkedHashSet<>();
        private boolean reverse, alternate;
        private PathSearch search;
        private List<List<SurfaceAnchor>> completed;
        private PathsPreparation(Graph graph, SurfaceAnchor origin, SurfaceAnchor target) { this.graph = graph; this.origin = origin; this.target = target; }
        Optional<List<List<SurfaceAnchor>>> advance(int allowance) {
            if (completed != null) return Optional.of(completed);
            if (search == null) search = new PathSearch(graph, origin, target, reverse, null);
            var ready = search.advance(allowance);
            if (ready.isEmpty()) return Optional.empty();
            var result = ready.orElseThrow();
            if (!alternate && result.isEmpty()) { completed = List.of(); return Optional.of(completed); }
            result.ifPresent(paths::add);
            if (!alternate && result.orElseThrow().size() > 1) {
                alternate = true;
                search = new PathSearch(graph, origin, target, reverse, graph.first().get(result.orElseThrow().get(1)));
                return Optional.empty();
            }
            if (reverse) { completed = List.copyOf(paths); return Optional.of(completed); }
            reverse = true; alternate = false; search = null;
            return Optional.empty();
        }
    }
}

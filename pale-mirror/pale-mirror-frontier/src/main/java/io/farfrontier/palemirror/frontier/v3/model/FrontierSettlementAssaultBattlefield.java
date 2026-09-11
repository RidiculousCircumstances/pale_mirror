package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Pure compiler for the exact, local floor columns of a settlement assault. */
public final class FrontierSettlementAssaultBattlefield {
    private FrontierSettlementAssaultBattlefield() { }

    public static Optional<List<BlockPosition>> attackerFloors(FrontierWorldState state, HiveSettlementKnowledge.Sighting sighting,
                                                         List<SubjectId> defenderIds, int attackerCount) {
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), sighting.settlementId());
        if (!settlement.anchor().equals(sighting.settlementAnchor()) || attackerCount < 1 || attackerCount > SettlementAssault.MAX_ATTACKERS) {
            return Optional.empty();
        }
        Set<BlockPosition> structureCells = FrontierSettlementActorSlots.intactStructureOccupancy(state.bootstrap().terrain(), settlement.structures());
        long settlementEnvelopeSquared = residentEnvelopeSquared(state, settlement);
        List<BlockPosition> declaredFloors = declaredProviderFloors(state, settlement);
        Set<BlockPosition> providerPositions = new LinkedHashSet<>(declaredFloors);
        defenderIds.stream().map(state.actorLocations()::get).filter(java.util.Objects::nonNull)
                .map(location -> location.supportingSurface().support()).forEach(providerPositions::add);
        Map<BlockPosition, GrayboxCell> providerCells = providerView(state, providerPositions).cells();
        Set<BlockPosition> occupied = new LinkedHashSet<>();
        for (SubjectId defender : defenderIds) {
            ActorLocation location = state.actorLocations().get(defender);
            if (location == null || location.condition().status() != ActorLifeStatus.ALIVE
                    || !serviceableFloor(providerCells, location.supportingSurface().support())
                    || !localClearFloor(state.bootstrap().bounds(), settlement.anchor(), settlementEnvelopeSquared, structureCells,
                    location.supportingSurface().support()) || !occupied.add(location.supportingSurface().support())) {
                return Optional.empty();
            }
        }
        List<BlockPosition> choices = declaredFloors.stream()
                .filter(position -> localClearFloor(state.bootstrap().bounds(), settlement.anchor(), settlementEnvelopeSquared, structureCells, position))
                .filter(position -> serviceableFloor(providerCells, position))
                .filter(position -> !occupied.contains(position)).limit(attackerCount).toList();
        return choices.size() == attackerCount ? Optional.of(choices) : Optional.empty();
    }

    public static Optional<SettlementAssaultSceneCandidate> candidate(FrontierWorldState state, SettlementAssault assault) {
        return candidate(state, assault, providerView(state));
    }

    static ProviderView providerView(FrontierWorldState state) {
        Set<BlockPosition> positions = new LinkedHashSet<>();
        state.strategicPlans().settlementAssaults().values().stream()
                .filter(assault -> assault.status() == SettlementAssaultStatus.WAITING_FOR_BATTLE
                        || assault.status() == SettlementAssaultStatus.COLD_COMBAT)
                .forEach(assault -> assault.attackerIds().stream().map(state.actorLocations()::get)
                        .filter(java.util.Objects::nonNull).map(location -> location.supportingSurface().support()).forEach(positions::add));
        state.strategicPlans().settlementAssaults().values().stream()
                .filter(assault -> assault.status() == SettlementAssaultStatus.WAITING_FOR_BATTLE
                        || assault.status() == SettlementAssaultStatus.COLD_COMBAT)
                .forEach(assault -> assault.defenderIds().stream().map(state.actorLocations()::get)
                        .filter(java.util.Objects::nonNull).map(location -> location.supportingSurface().support()).forEach(positions::add));
        return providerView(state, positions);
    }

    private static ProviderView providerView(FrontierWorldState state, Set<BlockPosition> supports) {
        Set<BlockPosition> positions = new LinkedHashSet<>();
        supports.forEach(support -> {
            positions.add(support);
            positions.add(support.offset(0, 1, 0));
            positions.add(support.offset(0, 2, 0));
        });
        return new ProviderView(FrontierGrayboxPlan.currentCellsAt(state, positions), positions.size());
    }

    static Optional<SettlementAssaultSceneCandidate> candidate(FrontierWorldState state, SettlementAssault assault,
                                                                ProviderView providerView) {
        if ((assault.status() != SettlementAssaultStatus.WAITING_FOR_BATTLE && assault.status() != SettlementAssaultStatus.COLD_COMBAT)
                || !FrontierSettlementAssaultSceneSupport.targetIntact(state, assault)) {
            return Optional.empty();
        }
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), assault.settlementId());
        Set<BlockPosition> structureCells = FrontierSettlementActorSlots.intactStructureOccupancy(state.bootstrap().terrain(), settlement.structures());
        long settlementEnvelopeSquared = residentEnvelopeSquared(state, settlement);
        Map<BlockPosition, GrayboxCell> providerCells = providerView.cells();
        Map<SubjectId, BlockPosition> positions = new LinkedHashMap<>();
        List<SubjectId> members = new ArrayList<>(assault.attackerIds()); members.addAll(assault.defenderIds());
        members.sort(Comparator.naturalOrder());
        for (SubjectId member : members) {
            ActorLocation location = state.actorLocations().get(member);
            if (location == null || location.condition().status() != ActorLifeStatus.ALIVE
                    || !serviceableFloor(providerCells, location.supportingSurface().support())
                    || !localClearFloor(state.bootstrap().bounds(), settlement.anchor(), settlementEnvelopeSquared, structureCells,
                    location.supportingSurface().support()) || positions.put(member, location.supportingSurface().support()) != null) {
                return Optional.empty();
            }
        }
        if (positions.values().stream().distinct().count() != positions.size()) return Optional.empty();
        return Optional.of(new SettlementAssaultSceneCandidate(assault.id(), settlement.id(), settlement.anchor(), positions));
    }

    static boolean localClearFloor(FrontierWorldState state, Settlement settlement, BlockPosition position) {
        return localClearFloor(state.bootstrap().bounds(), settlement.anchor(), residentEnvelopeSquared(state, settlement),
                FrontierSettlementActorSlots.intactStructureOccupancy(state.bootstrap().terrain(), settlement.structures()), position);
    }

    /**
     * The graybox plan is the one registered physical provider for the current flat-provider
     * contract.  A battle may use only one of its declared load-bearing surface columns; clear
     * terrain is not a provider and cannot become one when the scene is visited.
     */
    static boolean serviceableFloor(FrontierWorldState state, BlockPosition position) {
        return serviceableFloor(providerView(state, Set.of(position)).cells(), position);
    }

    /** One disposable loss-masked physical-provider observation for one admission derivation. */
    /** Immutable current physical-provider observation used by one admission derivation. */
    public static final class ProviderView {
        private final Map<BlockPosition, GrayboxCell> cells;
        private final int requestedCellCount;

        private ProviderView(Map<BlockPosition, GrayboxCell> cells, int requestedCellCount) {
            this.cells = cells;
            this.requestedCellCount = requestedCellCount;
        }

        private Map<BlockPosition, GrayboxCell> cells() {
            return cells;
        }

        /** Immutable work bound for the actual provider view, not a canonical counter. */
        public int retainedCellCount() { return cells.size(); }

        /** Exact support/headroom query size for this disposable current-state view. */
        public int requestedCellCount() { return requestedCellCount; }
    }

    private static boolean serviceableFloor(Map<BlockPosition, GrayboxCell> cells, BlockPosition position) {
        GrayboxCell support = cells.get(position);
        return support != null && isDeclaredBodySurface(support)
                && !cells.containsKey(position.offset(0, 1, 0))
                && !cells.containsKey(position.offset(0, 2, 0));
    }

    private static List<BlockPosition> declaredProviderFloors(FrontierWorldState state, Settlement settlement) {
        return SettlementResidentIngressPlan.compile(state.bootstrap().bounds(), state.bootstrap().terrain(), settlement,
                state.bootstrap().ruleset().facilityCapacity().intactHousingBeds()).perimeterSurfaces().stream()
                .map(SurfaceAnchor::support).sorted(Comparator.comparingLong((BlockPosition position) -> distanceSquared(settlement.anchor(), position))
                        .thenComparingInt(BlockPosition::x)
                        .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).toList();
    }

    private static boolean isDeclaredBodySurface(GrayboxCell cell) {
        return cell.semanticPart() == GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE
                || cell.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE;
    }

    private static boolean localClearFloor(WorldBounds bounds, BlockPosition anchor, long settlementEnvelopeSquared,
                                           Set<BlockPosition> structureCells, BlockPosition position) {
        return nearby(anchor, position, settlementEnvelopeSquared) && FrontierSettlementActorSlots.clearFloor(bounds, structureCells, position);
    }

    private static long residentEnvelopeSquared(FrontierWorldState state, Settlement settlement) {
        return SettlementResidentIngressPlan.compile(state.bootstrap().bounds(), state.bootstrap().terrain(), settlement,
                        state.bootstrap().ruleset().facilityCapacity().intactHousingBeds()).homeSlots().stream()
                .mapToLong(position -> distanceSquared(settlement.anchor(), position)).max()
                .orElseThrow(() -> new IllegalArgumentException("settlement battlefield requires one planned resident home"));
    }

    private static boolean nearby(BlockPosition anchor, BlockPosition position, long settlementEnvelopeSquared) {
        return distanceSquared(anchor, position) <= settlementEnvelopeSquared;
    }

    private static long distanceSquared(BlockPosition anchor, BlockPosition position) {
        long x = (long) anchor.x() - position.x(), y = (long) anchor.y() - position.y(), z = (long) anchor.z() - position.z();
        return x * x + y * y + z * z;
    }
}

package io.farfrontier.palemirror.frontier.v3.model.seating;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.RestPlaceProfile;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Authored beds as places a person occupies, each with the floor beside it where they lie down and get up.
 * A bed nobody can reach from the entrance is not offered. */
public final class BedPlaces {
    private static final Map<BuildingDefinition, Map<String, BlockPosition>> BESIDE = new ConcurrentHashMap<>();
    private BedPlaces() { }

    /** Homes first, sick beds last; the order never depends on who asks. */
    public static List<SeatPlace> of(FrontierBootstrap bootstrap, SubjectId home) {
        record Entry(boolean medical, SeatPlace place) { }
        var result = new ArrayList<Entry>();
        for (var building : FrontierWorldStateSupport.settlement(bootstrap, home).structures()) {
            var definition = building.definition(); if (definition.beds().isEmpty()) continue;
            var beside = BESIDE.computeIfAbsent(definition, BedPlaces::beside);
            for (var bed : definition.beds().values()) {
                var floor = beside.get(bed.id()); if (floor == null) continue;
                result.add(new Entry(bed.profile().purpose() == RestPlaceProfile.Purpose.MEDICAL, place(home, building, bed, floor)));
            }
        }
        return result.stream().sorted(Comparator.comparing(Entry::medical)
                .thenComparing(entry -> entry.place().id().buildingId().value()).thenComparing(entry -> entry.place().id().localId()))
                .map(Entry::place).toList();
    }
    /** Everyone's own bed. People beyond the number of beds have none and sleep on the floor. */
    public static Map<SubjectId, SeatPlace> assigned(List<SeatPlace> beds, Collection<SubjectId> people) {
        var result = new LinkedHashMap<SubjectId, SeatPlace>(); var next = beds.iterator();
        for (var person : new TreeSet<>(people)) { if (!next.hasNext()) break; result.put(person, next.next()); }
        return Map.copyOf(result);
    }
    private static SeatPlace place(SubjectId home, SettlementStructure building, BuildingDefinition.Bed bed, BlockPosition floor) {
        var placement = building.placement(); var approach = placement.support(floor);
        return new SeatPlace(new SeatPlace.Id(building.id(), bed.id()), home, BuildingSeat.Kind.BED,
                building.definition().blocks().get(bed.head()).state().kind(), placement.world(bed.head()), Optional.empty(),
                approach, approach, placement.direction(facing(bed)));
    }
    private static FacilityFacing facing(BuildingDefinition.Bed bed) {
        for (var value : FacilityFacing.values()) if (bed.foot().offset(value.x(), 0, value.z()).equals(bed.head())) return value;
        throw new IllegalArgumentException("bed halves are not adjacent");
    }
    private static Map<String, BlockPosition> beside(BuildingDefinition definition) {
        var geometry = BuildingGeometryValidation.geometry(definition,
                state -> BuildingCollisionCatalog.standard(state).flatMap(NavigationObservation::cell), workplace -> NavigationCell.SOLID).walking();
        var start = new SurfaceAnchor(definition.primaryEntranceDefinition().supports().getFirst());
        var area = ReachableSurfaceArea.select(geometry, List.of(start), start, 128, 65536, 65536, geometry::clearStation);
        if (area.exhausted()) throw new IllegalArgumentException("bed access exceeds content bound: " + definition.id());
        var halves = new HashSet<BlockPosition>(); definition.beds().values().forEach(bed -> { halves.add(bed.head()); halves.add(bed.foot()); });
        var result = new HashMap<String, BlockPosition>();
        for (var bed : definition.beds().values()) area.selected().stream().map(SurfaceAnchor::support)
                // A bedside carpet lies at the height of the bed and is stood on itself; the beds can be walked over but are nobody's bedside.
                .filter(floor -> (floor.y() == bed.head().y() - 1 || floor.y() == bed.head().y() && !halves.contains(floor))
                        && Math.min(steps(floor, bed.head()), steps(floor, bed.foot())) == 1)
                .min(Comparator.comparingInt((BlockPosition floor) -> steps(floor, bed.head()))
                        .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z))
                .ifPresent(floor -> result.put(bed.id(), floor));
        return Map.copyOf(result);
    }
    private static int steps(BlockPosition left, BlockPosition right) { return Math.abs(left.x() - right.x()) + Math.abs(left.z() - right.z()); }
}

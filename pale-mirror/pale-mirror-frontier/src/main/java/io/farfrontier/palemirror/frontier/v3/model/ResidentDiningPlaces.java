package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** Dining policy and declared-area geometry; no food, actor, movement or table authority. */
public final class ResidentDiningPlaces {
    private static final ImmutableGroupView<SubjectId, ActorLocation, SurfaceAnchor> BODIES = new ImmutableGroupView<>();
    private ResidentDiningPlaces() { }
    /** Standing dining has the same addressed turnover as a reserved chair. This
     * reads actual occupants of legal contacts, never a reservation or arrival. */
    public static List<SubjectId> occupants(FrontierWorldState state, ResidentMeal meal) {
        if (!(meal.destination() instanceof MealDestination.DiningArea)) return List.of();
        var start = state.actorLocations().get(meal.residentId()).supportingSurface();
        var knowledge = ResidentMealKnownNavigation.departureKnowledge(state, meal, start);
        return stations(state, meal.settlementId(), meal.destination(), knowledge).stream()
                .flatMap(surface -> BODIES.keys(state.bootstrap(), state.actorLocations(),
                        body -> body.condition().status() == ActorLifeStatus.ALIVE ? Set.of(body.supportingSurface()) : Set.of(), surface).stream())
                .filter(actor -> !actor.equals(meal.residentId())).distinct().sorted().toList();
    }
    public static List<MealDestination.DiningArea> in(FrontierWorldState state, SubjectId home) {
        return FrontierWorldStateSupport.settlement(state.bootstrap(), home).structures().stream()
                .sorted(Comparator.comparing(SettlementStructure::id))
                .flatMap(s -> s.definition().zones().values().stream().filter(z -> z.use() == BuildingDefinition.ZoneUse.DINING)
                        .sorted(Comparator.comparing(BuildingDefinition.Zone::id)).map(z -> new MealDestination.DiningArea(s.id(), z.id())))
                .toList();
    }
    public static SettlementStructure facility(FrontierWorldState state, SubjectId home, MealDestination.DiningArea place) {
        var structure = FrontierWorldStateSupport.settlement(state.bootstrap(), home).structures().stream()
                .filter(s -> s.id().equals(place.facilityId())).findFirst().orElseThrow(
                        () -> new IllegalArgumentException("dining destination lost its exact home/facility"));
        var zone = structure.definition().zones().get(place.zoneId());
        if (zone == null || zone.use() != BuildingDefinition.ZoneUse.DINING)
            throw new IllegalArgumentException("dining destination lost its declared area");
        return structure;
    }
    /** Eat near the actual pickup, preferring its declared dining facility.
     * These are candidates only: full/unreachable areas keep ordinary fallback. */
    public static List<MealDestination.DiningArea> nearby(FrontierWorldState state, SubjectId home, SurfaceAnchor pickup, Optional<SubjectId> facility) {
        return in(state, home).stream().sorted(Comparator
                .comparingInt((MealDestination.DiningArea area) -> facility.filter(area.facilityId()::equals).isPresent() ? 0 : 1)
                .thenComparingLong(area -> pickup.support().manhattanDistance(hint(state, home, area).support()))
                .thenComparing(MealDestination.DiningArea::facilityId).thenComparing(MealDestination.DiningArea::zoneId)).toList();
    }
    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState state,
            SubjectId home, MealDestination place) {
        if (place instanceof MealDestination.Here || place instanceof MealDestination.Pending) return List.of();
        return List.of(new KnownPedestrianRouteKnowledge.SettlementPassage(home,
                new KnownPedestrianRouteKnowledge.Passage(facility(state, home, area(state, home, place)), KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
    }
    public static MealDestination.DiningArea area(FrontierWorldState state, SubjectId home, MealDestination place) {
        if (place instanceof MealDestination.DiningArea area) return area;
        if (!(place instanceof MealDestination.Seat seat)) throw new IllegalArgumentException("in-place meal has no dining facility");
        var exact = SeatContacts.place(state, home, seat.id());
        var building = FrontierWorldStateSupport.settlement(state.bootstrap(), home).structures().stream()
                .filter(s -> s.id().equals(exact.id().buildingId())).findFirst().orElseThrow();
        return new MealDestination.DiningArea(exact.id().buildingId(), building.definition().seats().get(exact.id().localId()).zoneId());
    }
    /** Choose a free authored seat at admission. Buildings without seats retain their declared standing dining policy. */
    public static Optional<MealDestination> available(FrontierWorldState state, SubjectId actor, SubjectId home, MealDestination.DiningArea area) {
        var building = facility(state, home, area);
        var declared = building.definition().seats().values().stream().filter(s -> s.zoneId().equals(area.zoneId()))
                .sorted(Comparator.comparing(BuildingSeat::id)).toList();
        if (declared.isEmpty()) return Optional.of(area);
        var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state, home, passages(state, home, area)).forActor(state, actor);
        var excluded = ServiceDestinationClaims.excludedFor(state, actor);
        SeatPlace courtesy = null;
        for (var seat : declared) {
            var place = SeatPlace.authored(home, building, seat);
            if (!state.humanPopulation().seats().free(place.id())
                    || !knowledge.clearStation(place.approach()) || !knowledge.clearStation(place.egress())) continue;
            if (!excluded.contains(place.approach()) && !excluded.contains(place.egress()))
                return Optional.of(new MealDestination.Seat(place.id()));
            if (courtesy == null) courtesy = place;
        }
        // When every usable approach has a claim, let the existing courtesy policy work.
        return courtesy == null ? Optional.empty() : Optional.of(new MealDestination.Seat(courtesy.id()));
    }
    public static boolean selectedSeatAvailable(FrontierWorldState state, SubjectId actor, SubjectId home,
            MealDestination.Seat selected) {
        if (!state.humanPopulation().seats().free(selected.id())) return false;
        var exact = SeatContacts.place(state, home, selected.id());
        var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state, home,
                passages(state, home, selected)).forActor(state, actor);
        return knowledge.clearStation(exact.approach()) && knowledge.clearStation(exact.egress());
    }

    public static boolean contains(FrontierWorldState state, SubjectId home, MealDestination place, SurfaceAnchor station) {
        if (place instanceof MealDestination.Here) return true; // Portable food follows its independently inspected eater, not its historical origin.
        if (place instanceof MealDestination.Seat seat) {
            var exact = SeatContacts.place(state, home, seat.id());
            return station.equals(exact.approach()) || station.equals(exact.contact());
        }
        var area = (MealDestination.DiningArea) place; var building = facility(state, home, area);
        return BuildingSpatialPlan.of(building).inZone(building.definition().zones().get(area.zoneId()), station.support().offset(0, 1, 0));
    }
    /** Declared candidate geometry, without route queries or the movement-order batch limit. */
    public static List<SurfaceAnchor> authoredStations(FrontierWorldState state, SubjectId home, MealDestination place) {
        if (place instanceof MealDestination.Here here) return List.of(here.station());
        if (place instanceof MealDestination.Seat seat) return List.of(SeatContacts.place(state, home, seat.id()).approach());
        var area = (MealDestination.DiningArea) place; var building = facility(state, home, area); var plan = BuildingSpatialPlan.of(building);
        return plan.authoredFloors().stream().filter(surface -> contains(state, home, place, surface)).filter(surface -> !plan.circulation().contains(surface))
                .sorted(Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
    }
    /** One candidate at a time lets an independent owner retain its cursor across geometry waits. */
    public static boolean stationEligible(FrontierWorldState state, SubjectId home, MealDestination place, SurfaceAnchor station, KnownPedestrianRouteKnowledge knowledge) {
        if (place instanceof MealDestination.Here || place instanceof MealDestination.Seat) return knowledge.clearStation(station);
        var building = facility(state, home, (MealDestination.DiningArea) place);
        return FacilityFunctionAvailability.assess(state, new FacilityFunctionAvailability.Requirements(building.id(), Set.of(), Set.of(station)), knowledge).status() == FacilityFunctionAvailability.Status.ELIGIBLE;
    }
    public static List<SurfaceAnchor> stations(FrontierWorldState state, SubjectId home, MealDestination place, KnownPedestrianRouteKnowledge knowledge) {
        return authoredStations(state, home, place).stream().filter(station -> stationEligible(state, home, place, station, knowledge))
                .limit(io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.MAX_LEGAL_STATIONS).toList();
    }
    /** Validate the retained declaration, never rank a replacement from its current position. */
    public static boolean validSelection(FrontierWorldState state, ResidentMeal meal) {
        boolean homeFood = ActivityExecutionCapabilities.permitsHomeFood(state,
                HumanAssignmentProjection.compile(state).assignment(meal.residentId()));
        if (meal.destination() instanceof MealDestination.Here here)
            return !homeFood && meal.portable() && here.station().equals(meal.clearingSurface());
        var area = area(state, meal.settlementId(), meal.destination());
        var building = facility(state, meal.settlementId(), area);
        if (!homeFood) return false;
        if (meal.source() instanceof ResidentFoodSource.Storage source) {
            var record = state.inventory().containers().get(source.containerId());
            return record != null && record.storage().isPresent()
                    && record.storage().orElseThrow().endpoint() instanceof ShipmentEndpoint.Storage endpoint
                    && endpoint.facilityId().filter(area.facilityId()::equals).isPresent();
        }
        return true;
    }
    /** Stable semantic hint for the lease; the navigator can select any legal point in this area. */
    public static SurfaceAnchor hint(FrontierWorldState state, SubjectId home, MealDestination place) {
        if (place instanceof MealDestination.Here here) return here.station();
        if (place instanceof MealDestination.Seat seat) return SeatContacts.place(state, home, seat.id()).approach();
        var area = (MealDestination.DiningArea) place;
        var building = facility(state, home, area);
        var zone = building.definition().zones().get(area.zoneId());
        return building.placement().support(zone.volume().min().offset(0, -1, 0));
    }
    public static boolean pantry(FrontierWorldState state, SubjectId home, SubjectId container) {
        var record = state.inventory().containers().get(container);
        if (record == null || record.storage().isEmpty()) return false;
        var endpoint = record.storage().orElseThrow().endpoint();
        return endpoint instanceof ShipmentEndpoint.Storage storage && storage.facilityId().isPresent()
                && in(state, home).stream().anyMatch(place -> place.facilityId().equals(storage.facilityId().orElseThrow()));
    }
}

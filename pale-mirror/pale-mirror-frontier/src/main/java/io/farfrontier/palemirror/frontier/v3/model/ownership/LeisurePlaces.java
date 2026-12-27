package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** Where a person spends their free time: with people who are already there if they can, otherwise on a bench or chair,
 * or standing near a door where others may join them. It reserves nothing and moves nobody. */
public final class LeisurePlaces {
    /** A seat with the floor in front of it, or a place to stand. */
    public record Choice(Optional<SeatPlace> seat, SurfaceAnchor station) {
        public Choice {
            Objects.requireNonNull(seat); Objects.requireNonNull(station);
            if (seat.filter(value -> !value.approach().equals(station)).isPresent()) throw new IllegalArgumentException("leisure stands away from its seat");
        }
    }
    private record Option(Choice choice, int company, long distance) { }
    /** People this close to each other keep company. */
    private static final int COMPANY_DISTANCE = 4;
    private static final int NEAREST = 8;
    /** One spell in five is spent away from everybody else. */
    private static final int ALONE_ONE_IN = 5;
    private static final int[][] CIRCLE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 1}};
    private LeisurePlaces() { }

    /** Seats meant for resting. Dining chairs stay free for people who eat. */
    public static List<SeatPlace> seats(FrontierBootstrap bootstrap, SubjectId home) { return SeatPlace.authored(bootstrap, home, BuildingDefinition.ZoneUse.REST); }

    /** Every place of a home a resting person may occupy: beds to sleep in, seats to sit on. */
    public static Set<SeatPlace> resting(FrontierBootstrap bootstrap, SubjectId home) {
        if (bootstrap.ruleset().residentLife().rest().isEmpty()) return Set.of();
        var result = new HashSet<>(BedPlaces.of(bootstrap, home)); result.addAll(seats(bootstrap, home)); return Set.copyOf(result);
    }
    /** The same people at the same tick always choose the same place. Nothing suitable means staying put. */
    public static Choice choose(FrontierWorldState geometry, SettlementActivityState household, SubjectId actor, SurfaceAnchor here, Set<SeatPlace.Id> unusable, long tick) {
        var home = household.owner().subject(); var rules = geometry.bootstrap().ruleset().residentLife().rest().orElseThrow().leisure();
        var others = household.people().entrySet().stream().filter(entry -> !entry.getKey().equals(actor)).flatMap(entry -> entry.getValue().rest().stream())
                .filter(rest -> !rest.sleeping() && rest.occupies()).toList();
        var options = new ArrayList<Option>();
        for (var seat : seats(geometry.bootstrap(), home)) {
            if (unusable.contains(seat.id()) || others.stream().flatMap(rest -> rest.seat().stream()).anyMatch(use -> use.place().id().equals(seat.id()))
                    || SeatContacts.furnitureKnowledge(geometry, seat) == SeatContacts.FurnitureKnowledge.MISSING) continue;
            options.add(option(new Choice(Optional.of(seat), seat.approach()), others, here));
        }
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(UnitNavigationProfile.VILLAGER);
        var doors = FrontierWorldStateSupport.settlement(geometry.bootstrap(), home).structures().stream()
                .flatMap(building -> BuildingSpatialPlan.of(building).publicEntrances().stream()).map(entrance -> meeting(entrance.exteriorApproach()))
                .sorted(Comparator.comparingLong((SurfaceAnchor point) -> distance(point, here)).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
        var meetings = new LinkedHashSet<>(doors.subList(0, Math.min(NEAREST / 2, doors.size())));
        doors.stream().filter(point -> others.stream().anyMatch(rest -> near(rest.place(), point))).forEach(meetings::add);
        for (var meeting : meetings) for (var step : CIRCLE) {
            int x = meeting.x() + step[0] * 2, z = meeting.z() + step[1] * 2;
            var found = knowledge.surfacesAt(x, z).stream().min(Comparator.comparingInt(point -> Math.abs(point.y() - meeting.y())));
            if (found.isEmpty() || Math.abs(found.orElseThrow().y() - meeting.y()) > 3 || others.stream().anyMatch(rest -> rest.place().equals(found.orElseThrow()))
                    || !knowledge.clearStation(found.orElseThrow()) || !PedestrianLocalDeparture.publicPosition(geometry, found.orElseThrow())) continue;
            options.add(option(new Choice(Optional.empty(), found.orElseThrow()), others, here));
        }
        long mood = Math.floorMod(31L * actor.hashCode() + tick, 1L << 40);
        if (mood % ALONE_ONE_IN != 0) {
            var joined = options.stream().filter(option -> option.company() > 0 && option.company() < rules.companyLimit()).min(ORDER);
            if (joined.isPresent()) return joined.orElseThrow().choice();
        }
        boolean sit = mood / ALONE_ONE_IN % 2 == 0;
        var empty = options.stream().filter(option -> option.company() == 0).sorted(ORDER).toList();
        var preferred = empty.stream().filter(option -> option.choice().seat().isPresent() == sit).limit(NEAREST).toList();
        if (preferred.isEmpty()) preferred = empty;
        return preferred.isEmpty() ? new Choice(Optional.empty(), here) : preferred.get((int) (mood / (2 * ALONE_ONE_IN) % Math.min(NEAREST, preferred.size()))).choice();
    }
    private static final Comparator<Option> ORDER = Comparator.comparingLong(Option::distance).thenComparingInt((Option option) -> option.choice().station().x())
            .thenComparingInt(option -> option.choice().station().y()).thenComparingInt(option -> option.choice().station().z())
            .thenComparing(option -> option.choice().seat().map(seat -> seat.id().localId()).orElse(""));
    private static Option option(Choice choice, List<HouseholdRest> others, SurfaceAnchor here) {
        return new Option(choice, (int) others.stream().filter(rest -> near(rest.place(), choice.station())).count(), distance(choice.station(), here));
    }
    /** A few steps out from the door and beside the way in. */
    private static SurfaceAnchor meeting(List<SurfaceAnchor> approach) {
        var door = approach.getFirst(); var out = approach.getLast();
        int dx = Integer.signum(out.x() - door.x()), dz = dx != 0 ? 0 : Integer.signum(out.z() - door.z());
        return SurfaceAnchor.at(out.x() + 3 * dx + 4 * dz, out.y(), out.z() + 3 * dz + 4 * dx);
    }
    private static boolean near(SurfaceAnchor left, SurfaceAnchor right) { return Math.abs(left.y() - right.y()) <= 3 && distance(left, right) <= COMPANY_DISTANCE; }
    private static long distance(SurfaceAnchor left, SurfaceAnchor right) { return Math.max(Math.abs((long) left.x() - right.x()), Math.abs((long) left.z() - right.z())); }
}

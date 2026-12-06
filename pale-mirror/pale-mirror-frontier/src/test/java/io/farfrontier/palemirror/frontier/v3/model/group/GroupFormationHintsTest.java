package io.farfrontier.palemirror.frontier.v3.model.group;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroupFormationHintsTest {
    @Test void retainedAssemblyRejectsABrokenApproachEvenWhenItsStationRemainsClear() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:retained-formation"), 41,
                FrontierRulesets.installed("frontier-v3-expedition-candidate-r1")));
        var asset = state.transportFleet().assets().values().iterator().next();
        var mission = new SubjectId("transport:retained-formation");
        var members = List.of(new UnitGroup.Member(asset.actorId(), UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, mission),
                new UnitGroup.Member(new SubjectId("resident:guide"), UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, mission));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        java.util.function.Function<UnitGroup.Member, UnitNavigationProfile> profiles = member ->
                member.actorId().equals(asset.actorId()) ? UnitNavigationProfile.DONKEY : UnitNavigationProfile.VILLAGER;
        var prepared = GroupFormation.prepareStaging(members, asset.homeStation(), knowledge, 3, profiles, (member, point) -> true);
        assertTrue(prepared.current(members, knowledge, profiles, (member, point) -> true));
        assertFalse(prepared.current(members, knowledge, profiles, (member, point) -> false), "public parking is current permission");
        var entry = prepared.paths().entrySet().stream().filter(value -> value.getValue().size() > 1).findFirst().orElseThrow();
        var path = entry.getValue();
        assertFalse(prepared.current(members, member -> {
            var base = knowledge.forProfile(profiles.apply(member)).geometry();
            return new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return base.bounds(); }
                public SurfaceAnchor supportAt(int x, int z) { return base.supportAt(x, z); }
                public boolean knowsSupport(SurfaceAnchor point) { return base.knowsSupport(point); }
                public boolean blocked(SurfaceAnchor point) { return base.blocked(point); }
                public boolean clearStation(SurfaceAnchor point) { return base.clearStation(point); }
                public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                    return !(member.actorId().equals(entry.getKey()) && from.equals(path.get(0)) && to.equals(path.get(1)))
                            && base.canTraverse(from, to);
                }
            };
        }, (member, point) -> true), "an unchanged clear endpoint cannot hide a severed directed approach");
    }
    @Test void mixedCrewHintsFitIndividualOrdersIncludingOffRouteShortLegAssembly() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:formation-hints"), 41,
                FrontierRulesets.installed("frontier-v3-expedition-candidate-r1")));
        var asset = state.transportFleet().assets().values().iterator().next();
        var person = new SubjectId("resident:formation-guide"); var mission = new SubjectId("transport:formation-hints");
        var members = List.of(new UnitGroup.Member(asset.actorId(), UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, mission),
                new UnitGroup.Member(person, UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, mission));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(UnitNavigationProfile.enclosing(List.of(UnitNavigationProfile.DONKEY, UnitNavigationProfile.VILLAGER)));
        var origin = asset.homeStation();
        var path = knowledge.localMovementRoutes(origin).values().stream().max(Comparator.comparingInt(List::size)).orElseThrow();
        assertTrue(path.size() > 3, "the fixture needs a real known leg with two separated stations");
        for (var route : List.of(path, List.of(origin))) {
            var journey = GroupFormation.first(members, route.getLast(), route, knowledge, 3);
            assertNotEquals(journey.stations().get(person), journey.stations().get(asset.actorId()));
            for (var member : members) {
                var station = journey.stations().get(member.actorId());
                var order = new MovementOrder(mission, member.actorId(), 1, 1, List.of(station), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
                var hint = GroupFormation.routeHint(journey, member.actorId());
                if (hint.isEmpty()) assertFalse(route.contains(station), "an off-route station needs an actual planned approach");
                else {
                    assertTrue(order.arrivedAt(hint.getLast()), "a guide cannot inherit the animal's terminal station");
                    assertEquals(hint, route.subList(0, hint.size()), "an advisory prefix cannot fabricate a lateral connector");
                }
            }
            if (route.size() == 1) assertTrue(GroupFormation.routeHint(journey, person).isEmpty());
        }
    }
}

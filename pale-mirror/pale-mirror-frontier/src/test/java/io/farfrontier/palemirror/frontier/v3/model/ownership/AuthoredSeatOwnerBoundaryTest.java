package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentBehaviourCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

class AuthoredSeatOwnerBoundaryTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:authored-seat-owner"), 139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
    private static ResidentBehaviourState reserved(SubjectId home, SubjectId actor, SeatPlace place) {
        var owner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, home);
        var authority = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var request = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.LEISURE, new SubjectId("activity:authored-seat-owner"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.LEISURE).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var job = new Job(Purpose.LEISURE, Optional.of(ResidentRoutine.Kind.SIT), request, place.approach(), place.approach(),
                Phase.ADMITTING, 1000, 1000, 1, Optional.of(SeatUse.reserve(request.successor(), place, 1000)), Optional.empty());
        return new ResidentBehaviourState(owner, 1, Set.of(actor), Map.of(actor, job), Map.of(), Map.of(), 1);
    }
    @Test void authoredDiningAndRestSeatsAreDisjointEvenInsideTheSameBuilding() {
        int restCount = 0, diningCount = 0; boolean sharedBuilding = false;
        for (var home : BOOT.settlements()) {
            var rest = SeatPlace.authored(BOOT, home.id(), ZoneUse.REST);
            var dining = SeatPlace.authored(BOOT, home.id(), ZoneUse.DINING);
            restCount += rest.size(); diningCount += dining.size();
            var ids = new HashSet<SeatPlace.Id>();
            rest.forEach(place -> assertTrue(ids.add(place.id())));
            dining.forEach(place -> assertTrue(ids.add(place.id()), "exclusive owners may not share the same exact chair"));
            sharedBuilding |= rest.stream().anyMatch(r -> dining.stream().anyMatch(d -> r.id().buildingId().equals(d.id().buildingId())));
        }
        assertTrue(restCount > 0 && diningCount > 0, "both actual authored purposes must participate");
        assertTrue(sharedBuilding, "partition must follow the zone, not the building kind");
    }
    @Test void personalOwnerRejectsDiningAndChangedDeclarationsAtAdmissionAndRecovery() {
        var home = BOOT.settlements().stream().filter(h -> !SeatPlace.authored(BOOT, h.id(), ZoneUse.REST).isEmpty()
                && !SeatPlace.authored(BOOT, h.id(), ZoneUse.DINING).isEmpty()).findFirst().orElseThrow();
        var rest = Set.copyOf(SeatPlace.authored(BOOT, home.id(), ZoneUse.REST)); var place = rest.iterator().next();
        var actor = home.residents().getFirst().id(); var state = reserved(home.id(), actor, place);
        assertSame(state, state.requireSeats(rest));
        assertEquals(state, ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state)).requireSeats(rest));
        var dining = reserved(home.id(), actor, SeatPlace.authored(BOOT, home.id(), ZoneUse.DINING).getFirst());
        assertThrows(IllegalArgumentException.class, () -> dining.requireSeats(rest));
        assertThrows(IllegalArgumentException.class, () -> ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(dining)).requireSeats(rest));
        var altered = new SeatPlace(place.id(), place.home(), place.kind(), place.chairBlock().equals("handcrafted:oak_chair") ? "handcrafted:spruce_chair" : "handcrafted:oak_chair", place.chair(),
                place.table(), place.approach(), place.egress(), place.facing());
        assertNotEquals(place, altered);
        assertThrows(IllegalArgumentException.class, () -> reserved(home.id(), actor, altered).requireSeats(rest));
    }
}

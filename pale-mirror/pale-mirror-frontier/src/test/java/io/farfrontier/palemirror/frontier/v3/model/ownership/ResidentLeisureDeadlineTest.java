package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRules;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentBehaviourCodec;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

/** Regression for actual arrival being discarded after a delayed ownership admission. */
class ResidentLeisureDeadlineTest {
    @Test void delayedAdmissionDoesNotConsumeWalkingOrSeatPreparationButEachPhaseStillExpires() {
        var boot = FrontierBootstrapper.create(new WorldId("test:leisure-deadline"), 140);
        var home = boot.settlements().getFirst(); var resident = home.residents().getFirst(); var actor = resident.id();
        var owner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, home.id());
        var authorityOwner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var bodyOwner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var authority = ResidentAuthorityState.vacant(authorityOwner, Map.of(owner, Set.of(ActorActivityKind.LEISURE)))
                .withInitialProfile(HumanPopulation.initialProfile(boot, resident, 0));
        var acquire = new ResidentAuthorityChange.Acquire(authorityOwner, new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.LEISURE, new SubjectId("personal:delayed-rest"),
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.LEISURE).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        authority = authority.opened(acquire);
        for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                party == ResidentAuthorityChange.Party.PHYSICAL ? bodyOwner : owner));
        authority = authority.completed();
        var origin = SurfaceAnchor.at(0, 70, 0); var target = SurfaceAnchor.at(1, 70, 0);
        var place = new SeatPlace(new SeatPlace.Id(new SubjectId("building:rest"), "bench"), home.id(), BuildingSeat.Kind.HANDCRAFTED_CHAIR,
                "handcrafted:spruce_chair", new BlockPosition(1, 71, 1), Optional.empty(), target, target, FacilityFacing.NORTH);
        var job = new Job(Purpose.LEISURE, Optional.of(ResidentRoutine.Kind.SIT), acquire, target, origin, Phase.ADMITTING, 1000, 1000, 1,
                Optional.of(SeatUse.reserve(acquire.successor(), place, 1000)), Optional.empty(), Optional.of(PedestrianPathProof.from(List.of(origin, target))));
        var state = new ResidentBehaviourState(owner, 1, Set.of(actor), Map.of(actor, job), Map.of(), Map.of(), 1);
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertEquals(List.of(origin, target), state.jobs().get(actor).routeHint().orElseThrow().surfaces(), "recovery retains prepared movement rather than only its target");
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(target, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var bounds = new WorldBounds(-10, -10, 20, 20);
        body = body.apply(new ActorBodyOwnerEvent(bodyOwner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Prepared(new ActorBodyId(actor, 1))), bounds);
        var location = body.body().location();
        body = body.apply(new ActorBodyOwnerEvent(bodyOwner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(actor, 1),
                location.body(), location.condition().health(), location.body(), location.condition().health(), Optional.empty(), Optional.empty()))), bounds);
        var admitted = new ResidentBehaviourReview.Person(authority, body, Optional.empty(), Optional.empty());
        state = review(state, admitted, 1500);
        assertEquals(Phase.WALKING, state.jobs().get(actor).phase());
        var arrival = new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(actor, 1), acquire.successor()), body.sequence()), target);
        var arrived = new ResidentBehaviourReview.Person(authority, body, Optional.of(arrival), Optional.empty());
        state = review(state, arrived, 2099);
        assertEquals(Phase.SEATING, state.jobs().get(actor).phase(), "arrival inside the walking window must reach seat preparation despite earlier admission wait");
        state = review(state, arrived, 2698);
        assertEquals(Phase.SEATING, state.jobs().get(actor).phase(), "seat preparation has its own bounded phase window");
        state = review(state, arrived, 2699);
        assertEquals(Phase.RELEASING, state.jobs().get(actor).phase(), "an uncompleted seat preparation must still retire its reservation");
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertEquals(job.routeHint(), state.jobs().get(actor).routeHint(), "phase transitions and terminal release keep the exact prepared hint");
    }
    private static ResidentBehaviourState review(ResidentBehaviourState state, ResidentBehaviourReview.Person person, long tick) {
        return ResidentBehaviourReview.review(state, ResidentRoutineRules.initial().withSeatedRest(), EvasionRules.initial(),
                new ResidentBehaviourReview.Input(person, Optional.empty(), Optional.empty(), false, Optional.empty(), Optional.empty(), Set.of(), tick))
                .map(event -> event.apply(state)).orElse(state);
    }
}

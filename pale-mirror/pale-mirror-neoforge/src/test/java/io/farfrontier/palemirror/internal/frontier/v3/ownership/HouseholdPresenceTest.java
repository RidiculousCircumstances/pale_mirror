package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdPresenceTest {
    @Test void abandonedNativeDemandReleasesRecoveredPresenceOnlyAfterBothCheckpointsAndCannotStealWork() {
        var world = new WorldId("test:household-presence"); var actor = new SubjectId("test:resident"); var homeId = new SubjectId("test:home");
        var home = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, homeId);
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var physical = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var household = SettlementActivityState.fresh(home, List.of(actor), FrontierRulesets.installed("frontier-v3-ranged-guards-r34").residentLife());
        var initial = ResidentAuthorityState.vacant(owner, Map.of(home, Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.PRODUCTION)));
        try (var rules = new ResidentAuthorityRules(1)) {
            assertTrue(HouseholdPresence.request(household, initial, false).isEmpty());
            var acquire = (ResidentAuthorityChange.Acquire) HouseholdPresence.request(household, initial, true).orElseThrow();
            assertTrue(rules.admits(initial, acquire));
            var present = initial.opened(acquire).completed(); var execution = present.current().orElseThrow().execution();
            assertTrue(HouseholdPresence.request(household, present, true).isEmpty(), "a repeated obstruction cannot renew its permission generation");
            var recovered = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(present));
            var release = (ResidentAuthorityChange.Release) HouseholdPresence.request(household, recovered, false).orElseThrow();
            assertTrue(rules.admits(recovered, release));
            var pending = recovered.opened(release);
            assertFalse(pending.permitsActuation(execution), "a released passage cannot keep steering while handoff is pending");
            var activity = new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, home);
            assertTrue(rules.admits(pending, activity)); pending = pending.checkpointed(activity);
            assertFalse(pending.pending().orElseThrow().ready());
            var body = new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, physical);
            assertTrue(rules.admits(pending, body)); pending = pending.checkpointed(body);
            var vacant = pending.completed(); assertTrue(vacant.current().isEmpty()); assertFalse(rules.admits(vacant, acquire));
            var work = new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(home, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 3), vacant.generation(), Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("test:work"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            assertTrue(rules.admits(vacant, work)); var working = vacant.opened(work).completed();
            assertTrue(HouseholdPresence.request(household, working, true).isEmpty(), "a physical request cannot replace or release the worker's grant");
            assertTrue(HouseholdPresence.request(household, working, false).isEmpty());
            var undeclared = ResidentAuthorityState.vacant(owner, Map.of(home, Set.of(ActorActivityKind.PRODUCTION)));
            assertTrue(HouseholdPresence.request(household, undeclared, true).isEmpty());
        }
    }
}

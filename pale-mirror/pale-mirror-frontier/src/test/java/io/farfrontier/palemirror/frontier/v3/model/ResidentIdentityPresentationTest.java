package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ResidentIdentityPresentationTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("frontier:names"), 91L);
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOT,
            BOOT.settlements().getFirst().residents().getFirst(), 0);

    @Test
    void explicitNamesSurviveRecoveryAndChangingBootstrapAffinityDoesNotAssignWork() {
        assertEquals(ResidentNames.create(91L, PERSON.id()), PERSON.name());
        assertFalse(PERSON.name().isBlank());
        var owner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON.id());
        var household = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, PERSON.settlementId());
        var authority = ResidentAuthorityState.vacant(owner, Map.of(household, Set.of(ActorActivityKind.MEAL)))
                .withInitialProfile(PERSON.withRole(ResidentRole.GUARD));
        var recovered = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority));
        assertEquals(authority, recovered);
        assertEquals(PERSON.name(), recovered.profile().orElseThrow().name());
        assertEquals(ResidentRole.GUARD, recovered.profile().orElseThrow().role());
        assertTrue(recovered.current().isEmpty(), "profile affinity grants no activity authority");
        assertTrue(recovered.pending().isEmpty());
        var renamed = withName("Another Name");
        assertThrows(IllegalArgumentException.class, () -> recovered.withInitialProfile(renamed),
                "a recovered identity cannot be replaced through genesis admission");
    }

    @Test
    void profileRejectsUnboundedOrControlCharacterNames() {
        for (String invalid : new String[]{"", " leading", "line\nname", "a".repeat(49)}) {
            var failure = assertThrows(IllegalArgumentException.class, () -> withName(invalid));
            assertEquals("resident name must be 1..48 printable characters", failure.getMessage());
        }
    }

    private static ResidentProfile withName(String name) {
        return new ResidentProfile(PERSON.id(), PERSON.householdId(), PERSON.settlementId(), PERSON.role(), name,
                PERSON.birthTick(), PERSON.skills(), PERSON.capabilities(), PERSON.characteristics(),
                PERSON.combatStyle(), PERSON.combatProfile());
    }
}

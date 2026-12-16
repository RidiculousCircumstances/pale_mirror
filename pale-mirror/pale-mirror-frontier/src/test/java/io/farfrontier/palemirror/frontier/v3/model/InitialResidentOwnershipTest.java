package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Genesis and world recovery cannot manufacture a competing resident owner. */
class InitialResidentOwnershipTest {
    private static final FrontierBootstrap GENESIS = FrontierBootstrapper.create(new WorldId("test:initial-ownership"), 91L);
    private static final SubjectId RESIDENT = GENESIS.settlements().getFirst().residents().getLast().id();

    @Test void residentIdentityCannotAcquireWorldBodyOrWorkAuthority() {
        var bootstrap = GENESIS;
        var state = FrontierWorldState.initial(bootstrap);
        assertFalse(state.actorLocations().containsKey(RESIDENT));
        assertNull(state.humanPopulation().resident(RESIDENT));
        assertFalse(state.actorExecutions().actors().containsKey(RESIDENT));
        assertTrue(DecisionAuthorityState.initial(bootstrap).authorities().values().stream()
                .flatMap(owner -> owner.workPermissions().priorities().values().stream()).noneMatch(people -> people.containsKey(RESIDENT)));
        assertTrue(FrontierWorldProcessCatalog.initialSchedule(bootstrap).stream().noneMatch(action -> action.subject().equals(RESIDENT)));
        assertThrows(IllegalArgumentException.class, () -> ActorBodyAuthority.demand(state, RESIDENT));
        var stolen = new LinkedHashMap<>(state.actorLocations());
        var person = GENESIS.settlements().getFirst().residents().getLast();
        stolen.put(RESIDENT, ActorLocation.standingOn(new SurfaceAnchor(person.home()), ActorKind.RESIDENT,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER));
        assertThrows(IllegalArgumentException.class, () -> state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(stolen)));
        var profile = HumanPopulation.initialProfile(GENESIS, person, GENESIS.settlements().getFirst().residents().size() - 1);
        // add() is a birth API: construct a valid newborn outside the rejection assertion.
        var newborn = new ResidentProfile(profile.id(), profile.householdId(), profile.settlementId(), profile.role(), profile.name(), 0,
                profile.skills(), profile.capabilities(), profile.characteristics(), profile.combatStyle(), profile.combatProfile());
        var foreignPopulation = HumanPopulation.bootstrap(GENESIS).add(newborn, GENESIS.ruleset().residentLife());
        assertThrows(IllegalArgumentException.class,
                () -> state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(stolen).humanPopulation(foreignPopulation)));

    }

    @Test void independentResidentCannotAcquireAGlobalEconomicAccount() {
        var state = FrontierWorldState.initial(GENESIS);
        var codec = new FrontierWorldStateCodec(GENESIS);
        var before = codec.encode(state);
        for (var id : List.of(RESIDENT, new SubjectId("resident:unknown-title"))) {
            var account = new EconomicAccount(id, EconomicOwnerKind.RESIDENT,
                    EconomicAccountStatus.ACTIVE, FixedScalar.ZERO, FixedScalar.ZERO);
            var inventory = state.inventory().withEconomics(state.inventory().economics().register(account));
            var failure = assertThrows(IllegalArgumentException.class, () -> state.withInventory(inventory));
            assertEquals("resident resource-title registration must name a known person", failure.getMessage());
            assertArrayEquals(before, codec.encode(state));
            assertEquals(state, codec.decode(before));
        }
    }
    @Test void worldRecoveryRetainsResidentDeclarationsWithoutCreatingTheirMutableState() {
        var bootstrap = GENESIS;
        var state = FrontierWorldState.initial(bootstrap);
        var codec = new FrontierWorldStateCodec(bootstrap); var bytes = codec.encode(state);
        var recovered = new FrontierWorldStateCodec().decode(bytes);
        assertEquals(state, recovered);
        assertNull(recovered.humanPopulation().resident(RESIDENT));
        assertFalse(recovered.actorLocations().containsKey(RESIDENT));
        assertEquals(GENESIS.independentlyOwnedResidents(), recovered.bootstrap().independentlyOwnedResidents());
    }
    @Test void worldReservesHomesWithoutCreatingHiveOrResidentBodies() {
        var state = FrontierWorldState.initial(GENESIS);
        assertTrue(state.humanPopulation().residents().isEmpty());
        assertTrue(state.actorLocations().values().stream().noneMatch(body -> body.kind() == ActorKind.RESIDENT));
        assertTrue(GENESIS.hive().seedNests().isEmpty());
        assertTrue(GENESIS.hive().organs().isEmpty());
        assertTrue(GENESIS.hive().bioforms().isEmpty());
        assertTrue(state.hiveColony().bioformLifecycles().isEmpty());
        for (var home : GENESIS.settlements()) {
            assertEquals(home.residents().size(), state.bootstrap().independentHomeReservations(home.id()));
            assertTrue(SettlementFacilityCapability.legacyHousingCapacity(state, home.id())
                    < SettlementFacilityCapability.housingCapacity(state, home.id()));
        }
    }
}

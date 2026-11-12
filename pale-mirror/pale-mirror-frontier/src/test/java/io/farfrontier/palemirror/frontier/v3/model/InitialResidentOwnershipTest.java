package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A fresh genesis assignment cannot leave a competing legacy resident or recover one from a snapshot. */
class InitialResidentOwnershipTest {
    private static final FrontierBootstrap GENESIS = FrontierBootstrapper.create(new WorldId("test:initial-ownership"), 91L);
    private static final SubjectId RESIDENT = GENESIS.settlements().getFirst().residents().getLast().id();

    @Test void aTransferredIdentityRetainsItsHomeButCannotAcquireLegacyBodyOrWorkAuthority() {
        var bootstrap = GENESIS.withIndependentResidents(Set.of(RESIDENT));
        var state = FrontierWorldState.initial(bootstrap);
        assertEquals(GENESIS.settlements(), bootstrap.settlements(), "ownership cannot alter residents' identities, layout or reserved homes");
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
        assertThrows(IllegalArgumentException.class, () -> state.withChanges(FrontierWorldStateUpdate.begin().humanPopulation(HumanPopulation.bootstrap(GENESIS))));
    }
    @Test void recoveryRequiresTheExactOwnerAssignmentRatherThanRecreatingLegacyPeople() {
        var bootstrap = GENESIS.withIndependentResidents(Set.of(RESIDENT));
        var state = FrontierWorldState.initial(bootstrap);
        var codec = new FrontierWorldStateCodec(bootstrap); var bytes = codec.encode(state);
        var recovered = new FrontierWorldStateCodec().decode(bytes);
        assertEquals(state, recovered);
        assertNull(recovered.humanPopulation().resident(RESIDENT));
        assertFalse(recovered.actorLocations().containsKey(RESIDENT));
        assertThrows(IllegalArgumentException.class, () -> new FrontierWorldStateCodec(GENESIS).decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> codec.encode(FrontierWorldState.initial(GENESIS)));
        assertThrows(IllegalArgumentException.class, () -> GENESIS.withIndependentResidents(Set.of(new SubjectId("resident:foreign"))));
    }
    @Test void assigningAllResidentsDoesNotRemoveTheHiveOrHandTheirHomesToTheLegacyAllocator() {
        var people = GENESIS.settlements().stream().flatMap(home -> home.residents().stream()).map(Resident::id)
                .collect(java.util.stream.Collectors.toSet());
        var state = FrontierWorldState.initial(GENESIS.withIndependentResidents(people));
        assertTrue(state.humanPopulation().residents().isEmpty());
        assertTrue(state.actorLocations().values().stream().noneMatch(body -> body.kind() == ActorKind.RESIDENT));
        assertEquals(GENESIS.bioformCount(), state.hiveColony().bioformLifecycles().size());
        for (var home : GENESIS.settlements()) {
            assertEquals(home.residents().size(), state.bootstrap().independentHomeReservations(home.id()));
            assertTrue(SettlementFacilityCapability.legacyHousingCapacity(state, home.id())
                    < SettlementFacilityCapability.housingCapacity(state, home.id()));
        }
    }
}

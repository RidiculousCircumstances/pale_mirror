package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ActorIdentityDeclarationsTest {
    private static final FrontierBootstrap GENESIS = FrontierBootstrapper.create(new WorldId("test:actor-producers"), 140);

    @ParameterizedTest
    @EnumSource(value = ActorKind.class, names = {"RESIDENT", "PACK_ANIMAL"})
    void producersDeclareKindUpdatesRetainItAndForeignDeclarationFailsClosed(ActorKind kind) {
        var declaration = OwnedActorDeclaration.of(GENESIS).values().stream()
                .filter(value -> value.initialLocation().kind() == kind).findFirst().orElseThrow();
        var owner = new CanonicalOwnerId(GENESIS.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, declaration.id());
        var state = new ActorBodyOwnerState(new ActorBodyState(owner, declaration.initialLocation(), FencedRecoveryState.empty()), Optional.empty());
        var body = new ActorBodyId(declaration.id(), 1);
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Prepared(body)), GENESIS.bounds());
        var at = state.body().location();
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyPresent(body, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), GENESIS.bounds());
        var observed = at.body().offset(1, 0, 0);
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyInspected(body, ActorBodyInspected.Source.INDEXED_LIVING, at.body(), at.condition().health(), observed,
                        FixedScalar.whole(7), Optional.empty(), Optional.empty(), Optional.empty()))), GENESIS.bounds());
        state = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state));
        assertEquals(kind, state.body().location().kind());
        assertEquals(declaration.initialLocation().navigationProfile(), state.body().location().navigationProfile());
        assertEquals(observed, state.body().location().body()); assertEquals(FixedScalar.whole(7), state.body().location().condition().health());
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyDied(body, observed, FixedScalar.whole(7), Optional.empty(), Optional.empty(), "test:declared-actor-death"))), GENESIS.bounds());
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state));
        assertEquals(kind, recovered.body().location().kind()); assertEquals(ActorLifeStatus.DEAD, recovered.body().location().condition().status());
    }

    @Test void residentProfilesAndAttachedStorageCannotExchangeTheirDeclaredIdentityOrHome() {
        var declarations = OwnedActorDeclaration.of(GENESIS);
        var residents = declarations.values().stream().filter(value -> value.initialLocation().kind() == ActorKind.RESIDENT).toList();
        var animals = declarations.values().stream().filter(value -> value.initialLocation().kind() == ActorKind.PACK_ANIMAL).toList();
        assertEquals(GENESIS.residentCount(), residents.size()); assertFalse(residents.isEmpty());
        assertEquals(GENESIS.settlements().size(), animals.size()); assertFalse(animals.isEmpty());
        var resident = residents.getFirst(); var animal = animals.getFirst();
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(resident.id(), resident.settlementId(),
                ActorLocation.standingOn(resident.initialLocation().supportingSurface(), ActorKind.BIOFORM, UnitNavigationProfile.ZOMBIE), resident.profile(), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(resident.id(), resident.settlementId(), animal.initialLocation(), resident.profile(), animal.attachedStorage()));
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(new SubjectId("resident:foreign"), resident.settlementId(), resident.initialLocation(), resident.profile(), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(resident.id(), new SubjectId("settlement:foreign"), resident.initialLocation(), resident.profile(), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(animal.id(), new SubjectId("settlement:foreign"), animal.initialLocation(), Optional.empty(), animal.attachedStorage()));
        assertThrows(IllegalArgumentException.class, () -> new OwnedActorDeclaration(new SubjectId("animal:foreign"), animal.settlementId(), animal.initialLocation(), Optional.empty(), animal.attachedStorage()));
        assertThrows(IllegalArgumentException.class, () -> FrontierWireTags.require(ActorKind.class, 127));
    }
}

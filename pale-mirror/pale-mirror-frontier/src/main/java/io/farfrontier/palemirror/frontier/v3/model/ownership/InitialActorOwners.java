package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Identical immutable genesis for event-only owner recovery and native cold start. */
public record InitialActorOwners(ResidentAuthorityState authority, ActorBodyOwnerState body) {
    public static InitialActorOwners of(FrontierBootstrap bootstrap, OwnedActorDeclaration resident) {
        var authorityId = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, resident.id());
        var bodyId = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, resident.id());
        var behaviourOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, resident.settlementId());
        var activityOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, resident.settlementId());
        var securityOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, resident.settlementId());
        var cultivationOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.CULTIVATION, resident.settlementId());
        var extractionOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.EXTRACTION, resident.settlementId());
        var tradeOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRADE, resident.settlementId());
        var logisticsOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, resident.settlementId());
        var clinicalOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.CLINICAL, resident.settlementId());
        var forestryOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.FORESTRY, resident.settlementId());
        var transportOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRANSPORT, resident.settlementId());
        var permissions = resident.profile().isEmpty()
                ? Map.of(transportOwner, Set.of(ActorActivityKind.GROUP_MEMBER))
                : Map.of(activityOwner, bootstrap.ruleset().residentLife().rest().isPresent()
                        ? Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.MEAL, ActorActivityKind.PRODUCTION, ActorActivityKind.REST, ActorActivityKind.LEISURE)
                        : Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.MEAL, ActorActivityKind.PRODUCTION),
                securityOwner, Set.of(ActorActivityKind.GUARD), cultivationOwner, Set.of(ActorActivityKind.FIELD_HARVEST), forestryOwner, Set.of(ActorActivityKind.FORESTRY), extractionOwner,
                        Set.of(ActorActivityKind.EXTRACTION), clinicalOwner, Set.of(ActorActivityKind.CLINICAL_CARE), logisticsOwner, Set.of(ActorActivityKind.COURIER), tradeOwner,
                            Set.of(ActorActivityKind.TRADE_TRANSPORT), behaviourOwner, Set.of(ActorActivityKind.LEISURE, ActorActivityKind.SAFETY), transportOwner, Set.of(ActorActivityKind.GROUP_MEMBER));
        var initialAuthority = ResidentAuthorityState.vacant(authorityId, permissions);
        if (resident.profile().isPresent()) initialAuthority = initialAuthority.withInitialProfile(resident.profile().orElseThrow());
        var initialBody = new ActorBodyOwnerState(new ActorBodyState(bodyId,
                resident.initialLocation(),
                FencedRecoveryState.empty()), Optional.empty());
        return new InitialActorOwners(initialAuthority, initialBody);
    }
}

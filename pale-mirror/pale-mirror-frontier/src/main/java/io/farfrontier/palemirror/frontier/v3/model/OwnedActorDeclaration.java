package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;

/** Immutable producer census for the shared body/authority directory.
 * A pack animal is a declared actor, never a synthetic human or a transport job. */
public record OwnedActorDeclaration(SubjectId id, SubjectId settlementId, ActorLocation initialLocation,
        Optional<ResidentProfile> profile, Optional<TransportAsset> attachedStorage) {
    private static final ImmutableInputView<Map<SubjectId, OwnedActorDeclaration>> DECLARED = new ImmutableInputView<>();
    public OwnedActorDeclaration {
        Objects.requireNonNull(id); Objects.requireNonNull(settlementId); Objects.requireNonNull(initialLocation);
        Objects.requireNonNull(profile); Objects.requireNonNull(attachedStorage);
        if ((initialLocation.kind() == ActorKind.RESIDENT) != profile.isPresent()
                || (initialLocation.kind() == ActorKind.PACK_ANIMAL) != attachedStorage.isPresent()
                || initialLocation.kind() == ActorKind.BIOFORM
                || profile.filter(value -> !value.id().equals(id) || !value.settlementId().equals(settlementId)).isPresent()
                || attachedStorage.filter(value -> !value.actorId().equals(id) || !value.homeSettlementId().equals(settlementId)
                    || value.missionId().isPresent()).isPresent())
            throw new IllegalArgumentException("shared actor declaration lost its explicit producer or home");
    }
    public static Map<SubjectId, OwnedActorDeclaration> of(FrontierBootstrap bootstrap) {
        return DECLARED.get(List.of(bootstrap), () -> {
            var values = new LinkedHashMap<SubjectId, OwnedActorDeclaration>();
            for (var home : bootstrap.settlements()) for (int i = 0; i < home.residents().size(); i++) {
                var person = home.residents().get(i);
                if (bootstrap.independentlyOwnedResidents().contains(person.id())) add(values, new OwnedActorDeclaration(person.id(), home.id(),
                        ActorLocation.standingOn(new SurfaceAnchor(person.home()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                        Optional.of(HumanPopulation.initialProfile(bootstrap, person, i)), Optional.empty()));
            }
            for (var asset : TransportFleetBootstrap.initial(bootstrap).assets().values()) add(values,
                    new OwnedActorDeclaration(asset.actorId(), asset.homeSettlementId(),
                            ActorLocation.standingOn(asset.homeStation(), ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY), Optional.empty(), Optional.of(asset)));
            return Map.copyOf(values);
        });
    }
    private static void add(Map<SubjectId, OwnedActorDeclaration> values, OwnedActorDeclaration actor) {
        if (values.putIfAbsent(actor.id(), actor) != null) throw new IllegalArgumentException("competing shared actor producers");
    }
}

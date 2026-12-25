package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.util.*;
import java.util.function.Function;

/** Shared native equipment read port. The borrowing domain supplies actual body
 * facts; no guard, household or field assignment is queried here. */
final class FrontierV3OwnedEquipmentSources {
    private FrontierV3OwnedEquipmentSources() { }
    static FrontierV3OwnedEquipmentExecutor.Source source(FrontierV3SecurityOwners.Bindings addresses,
            FrontierV3SecurityOwners.EquipmentHandle item, Function<SubjectId, Optional<ActorActuationFacts>> actors) {
        return source(addresses, item, actors, ignored -> Optional.empty());
    }
    record CanonicalActor(ResidentAuthorityState authority, ActorBodyOwnerState body) { }
    static Optional<CanonicalActor> canonicalActor(FrontierV3ResidentOwners.ResidentHandle person) {
        return person == null ? Optional.empty() : person.authorityView().flatMap(authority -> person.bodyView()
                .map(body -> new CanonicalActor(authority.state(), body.state())));
    }
    static FrontierV3OwnedEquipmentExecutor.Source source(FrontierV3SecurityOwners.Bindings addresses,
            FrontierV3SecurityOwners.EquipmentHandle item, Function<SubjectId, Optional<ActorActuationFacts>> actors,
            Function<SubjectId, Optional<CanonicalActor>> canonical) {
        return new FrontierV3OwnedEquipmentExecutor.Source() {
            public Optional<EquipmentContainerMove.Source> storage(ExactEquipmentChange.TransferRequest request) {
                return Optional.ofNullable(addresses.equipmentSources().get(request.slot().containerId()));
            }
            public Optional<FrontierV3OwnedEquipmentExecutor.Access> current() {
                return item.state().map(state -> {
                    var request = state.transfer().map(ExactEquipmentState.PendingTransfer::request).orElse(null);
                    var storage = request == null ? null : addresses.equipmentSources().get(request.slot().containerId());
                    var access = !(request instanceof ExactEquipmentChange.Transfer nativeRequest) || storage == null ? Optional.<FrontierV3OwnedEquipmentExecutor.NativeAccess>empty()
                            : actors.apply(nativeRequest.execution().actorId()).map(actor -> new FrontierV3OwnedEquipmentExecutor.NativeAccess(actor,
                                storage.container(), storage.surface(), storage.custody(), request.visit().service().identity(), request.endpoint().station()));
                    return new FrontierV3OwnedEquipmentExecutor.Access(state, access);
                });
            }
            public Optional<EquipmentContainerMove.Source> storageFor(SubjectId container) { return Optional.ofNullable(addresses.equipmentSources().get(container)); }
            public Optional<ResourceStockSource> stockSource(SubjectId container) {
                var provider = addresses.equipmentSources().get(container);
                var stock = provider == null ? null : addresses.resources().get(provider.container().ownerId());
                return stock == null ? Optional.empty() : stock.state().map(value -> value.sources().containers().get(container));
            }
            public boolean canonicalActorCurrent(net.minecraft.server.level.ServerLevel level, ResidentAuthorityState.Grant grant, ResourceStockColdChange.Actor actor) {
                return canonical.apply(actor.id()).filter(current -> current.authority().permitsActuation(grant.execution())
                        && current.authority().current().equals(Optional.of(grant)) && current.body().equals(actor.state())
                        && FrontierV3BodyVacancy.read(level, actor.state()).equals(Optional.of(actor.vacancy()))).isPresent();
            }
            public void published(PersistentExactEquipment.Receipt receipt) { item.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state())); }
        };
    }
}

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
        return new FrontierV3OwnedEquipmentExecutor.Source() {
            public Optional<EquipmentContainerMove.Storage> storage(ExactEquipmentChange.Transfer request) {
                return Optional.ofNullable(addresses.equipmentStorages().get(request.slot().containerId()));
            }
            public Optional<FrontierV3OwnedEquipmentExecutor.Access> current() {
                return item.state().map(state -> {
                    var request = state.transfer().map(ExactEquipmentState.PendingTransfer::request).orElse(null);
                    var storage = request == null ? null : addresses.equipmentStorages().get(request.slot().containerId());
                    var access = request == null || storage == null ? Optional.<FrontierV3OwnedEquipmentExecutor.NativeAccess>empty()
                            : actors.apply(request.actuation().body().actorId()).map(actor -> new FrontierV3OwnedEquipmentExecutor.NativeAccess(actor,
                                storage.container(), storage.surface(), storage.custody(), request.intent().equipmentServiceRequest().orElseThrow().identity(), request.endpoint().station()));
                    return new FrontierV3OwnedEquipmentExecutor.Access(state, access);
                });
            }
            public void published(PersistentExactEquipment.Receipt receipt) { item.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state())); }
        };
    }
}

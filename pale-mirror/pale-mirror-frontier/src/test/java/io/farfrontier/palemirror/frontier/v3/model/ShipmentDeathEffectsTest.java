package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Modeled domain cut points through the real command planner, not native/crash evidence. */
class ShipmentDeathEffectsTest {
    static void checkPreparedMobileDeath(FrontierWorldState prepared, ShipmentHotTransferred receipt) {
        var identity = receipt.step().observation().actuation(); var actor = identity.body().actorId();
        var shipment = prepared.shipments().shipments().get(receipt.shipmentId());
        assertTrue(shipment.mobileContainerId().isPresent());
        var dead = ActorBodyAuthority.died(prepared, ModeledActorBodyFacts.death(prepared, actor, prepared.actorLocations().get(actor).body(),
                "fixture:attached-shipment-death"), FrontierActorDeathConsequences.INSTANCE, 10);
        for (boolean applied : List.of(false, true)) {
            var effect = applied ? receipt : new ShipmentHotTransferred(shipment.id(), receipt.step(), List.of(), List.of());
            var observation = new ShipmentRetiredEffectObserved(effect, applied);
            var next = ShipmentConfirmationFixture.apply(dead, observation);
            assertEquals(total(dead), total(next));
            assertEquals(dead.inventory().economics(), next.inventory().economics());
            assertTrue(ReferenceContainerCustody.hasLiveCustody(next, shipment.mobileContainerId().orElseThrow()),
                    "dead attachment must retain exact native custody for its subsequent resource drop");
            assertTrue(next.inventory().fungibleResources().bindings().values().stream().anyMatch(binding ->
                            binding.address() instanceof PhysicalStackAddress.ContainerSlot slot
                                    && slot.slot().containerId().equals(shipment.mobileContainerId().orElseThrow())),
                    "closing transfer must not discard the attachment owner's drop preimage");
            assertThrows(IllegalArgumentException.class, () -> ShipmentConfirmationFixture.apply(next, observation));
            roundTrip(next);
        }
    }
    private static long total(FrontierWorldState state) {
        return state.inventory().fungibleResources().accounts().values().stream()
                .flatMap(a -> a.lotQuantities().values().stream()).mapToLong(Integer::longValue).sum();
    }
    private static void roundTrip(FrontierWorldState state) {
        var codec = new FrontierWorldStateCodec(); assertEquals(state, codec.decode(codec.encode(state)));
    }
}

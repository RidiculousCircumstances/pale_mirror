package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Explicit live source for a container-to-person take. The donor retains its
 * own body/activity identity; a mobile compartment never borrows a building lease. */
public record ResourceStockMobileAccess(ResourceStockLayout.Attached source, ResidentAuthorityState.Grant donor) {
    public ResourceStockMobileAccess {
        Objects.requireNonNull(source); Objects.requireNonNull(donor);
        if (!source.carrier().body().actorId().equals(donor.execution().actorId()) || !source.world().equals(donor.controller().world()))
            throw new IllegalArgumentException("mobile source lost its exact live body and activity grant");
    }
    public void require(ResourceStockChange.Borrow access, ActorContainerItemOrder order, ActorItemTransferStep step) {
        require(access, order, source.carrier().body().actorId(), donor, source.carrier().authority().body().location());
        if (step.sourceEpoch() != source.epoch()) throw new IllegalArgumentException("mobile take changed its source body incarnation");
    }
    static void require(ResourceStockChange.Borrow access, ActorContainerItemOrder order, SubjectId donor, ResidentAuthorityState.Grant grant, ActorLocation body) {
        if (!grant.controller().equals(access.activity().controller()) || !grant.execution().activityOwnerId().equals(order.ownerId())
                || !grant.execution().actorId().equals(donor) || donor.equals(order.actorId()) || !access.client().subject().equals(access.target().subject())
                || order.direction() != ActorContainerItemOrder.Direction.TAKE || !(order.actorSlot() instanceof ActorItemSlot.Pocket)
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || portion.claimId().isPresent()
                || body.condition().status() != ActorLifeStatus.ALIVE || body.kind() != ActorKind.PACK_ANIMAL
                || body.supportingSurface().equals(order.station()) || !MobileContainerAccess.reachable(order.station().standingBody(), body.body()))
            throw new IllegalArgumentException("mobile take requires an owned stationary donor and a reachable distinct personal recipient");
    }
    public boolean declared(ResourceStockState stock) {
        var asset = stock.mobile().get(source.custody().containerId());
        return asset != null && asset.actorId().equals(source.carrier().body().actorId()) && asset.stackSlots() == source.slots();
    }
}

package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** Allocation needs current native authority; release needs the exact durable terminal move, even after unload. */
public record IndependentContainerSlotChanged(IndependentContainerSlot grant,Transition transition) implements FrontierPayload {
    public static final String TYPE="frontier.independent_container_slot_changed";
    public sealed interface Transition permits Delegated,Released { }
    public record Delegated(long authorityEpoch) implements Transition {
        public Delegated {if(authorityEpoch<1)throw new IllegalArgumentException("slot allocation requires an acquired provider epoch");}
    }
    public record Released(ReleaseProof proof) implements Transition {
        public Released {Objects.requireNonNull(proof);}
    }
    public sealed interface ReleaseProof permits MenuRelease,TransferRelease { void requireGrant(IndependentContainerSlot grant); }
    public record MenuRelease(EquipmentContainerMove.Observed observed) implements ReleaseProof {
        public MenuRelease {Objects.requireNonNull(observed);}
        @Override public void requireGrant(IndependentContainerSlot grant) {
            var request=observed.request();
            if(request instanceof EquipmentContainerMove.Prepared menu && menu.direction()==EquipmentContainerMove.Direction.RETURN) {
                if(observed.outcome()!=ExactEquipmentChange.Outcome.UNUSED || !grant.equals(IndependentContainerSlot.returned(menu)))
                    throw new IllegalArgumentException("unused menu return cannot release another allocation");
            }else if(observed.outcome()!=ExactEquipmentChange.Outcome.APPLIED || !request.target().equals(grant.receiver())
                    || !request.expectedItem().custody().equals(grant.slot()))
                throw new IllegalArgumentException("menu departure requires the applied exact source move");
        }
    }
    public record TransferRelease(ExactEquipmentChange.Observed observed) implements ReleaseProof {
        public TransferRelease {Objects.requireNonNull(observed);}
        @Override public void requireGrant(IndependentContainerSlot grant) {
            var request=observed.transfer();
            if(!request.target().equals(grant.receiver()) || !request.slot().equals(grant.slot()))
                throw new IllegalArgumentException("equipment slot release changed its receiver or provider");
            if(request.visit().direction()==ActorContainerItemOrder.Direction.PLACE) {
                if(observed.outcome()!=ExactEquipmentChange.Outcome.UNUSED || !(grant.cause() instanceof IndependentContainerSlot.Move move)
                        || !move.operation().equals(request.operation()))throw new IllegalArgumentException("unused equipment return cannot release another allocation");
            }else if(request.visit().direction()!=ActorContainerItemOrder.Direction.TAKE || observed.outcome()!=ExactEquipmentChange.Outcome.APPLIED
                    || !request.expectedItem().custody().equals(grant.slot()))throw new IllegalArgumentException("equipment departure requires the applied exact source move");
        }
    }
    public IndependentContainerSlotChanged {
        Objects.requireNonNull(grant);Objects.requireNonNull(transition);
        if(!(grant.cause() instanceof IndependentContainerSlot.Move))throw new IllegalArgumentException("native slot allocation requires its addressed move");
        if(transition instanceof Released released)released.proof().requireGrant(grant);
    }
    @Override public String type(){return TYPE;}
    @Override public boolean requiresDurableBeforeEffect(){return true;}
    public FrontierWorldState apply(FrontierWorldState state,SubjectId subject) {
        var id=grant.slot().containerId();var provider=state.inventory().containers().get(id);
        if(provider==null || !subject.equals(provider.ownerId()) || !grant.economicOwner().equals(subject)
                || !grant.receiver().world().equals(state.bootstrap().worldId()))throw new IllegalArgumentException("slot allocation lost its declared provider or world");
        if(transition instanceof Delegated delegated) {
            var lease=state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id));
            if(lease==null || !lease.objectId().equals(id) || !lease.providerId().equals(ReferenceContainerCustody.PROVIDER_ID)
                    || lease.status()!=PhysicalCustodyLeaseStatus.ACQUIRED || lease.authorityEpoch()!=delegated.authorityEpoch()
                    || state.inventory().surfaces().get(id).status()!=ContainerSurfaceStatus.ACTIVE)
                throw new IllegalArgumentException("independent slot allocation lost its active native provider epoch");
        }
        var inventory=transition instanceof Delegated?state.inventory().delegateSlot(grant):state.inventory().releaseSlot(grant);
        return inventory==state.inventory()?state:state.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory));
    }
}

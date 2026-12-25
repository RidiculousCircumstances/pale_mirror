package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import java.util.*;

/** A positively observed current source, not permission to create or repair physical stock. */
public record ResourceStockLayout(CustodyAccount expected,List<PhysicalStackBinding> bindingsBefore,
        Source source,List<FungiblePhysicalObservation.Stack> observed) {
    public sealed interface Source permits Actor,Container,Attached {
        WorldId world();ResourceCustody custody();long epoch();
    }
    public record Actor(ActorBodyId body,ActorBodyOwnerState authority) implements Source {
        public Actor {
            Objects.requireNonNull(body);Objects.requireNonNull(authority);
            if(authority.body().require(body).phase()!=FencedRecoveryPhase.RUNNING || authority.travel().filter(value->value.coldAuthority().isPresent()).isPresent()
                    || authority.body().location().condition().status()!=ActorLifeStatus.ALIVE)
                throw new IllegalArgumentException("resource layout requires its admitted live body incarnation");
        }
        @Override public WorldId world(){return authority.body().owner().world();}
        @Override public ResourceCustody custody(){return new ResourceCustody.Actor(body.actorId());}
        @Override public long epoch(){return body.physicalEpoch();}
    }
    public record Container(CanonicalOwnerId stock,ResourceCustody.Container custody,PhysicalCustodyLease authority) implements Source {
        public Container {
            Objects.requireNonNull(stock);Objects.requireNonNull(custody);Objects.requireNonNull(authority);
            if(stock.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !authority.objectId().equals(custody.containerId())
                    || authority.status()!=PhysicalCustodyLeaseStatus.ACQUIRED)
                throw new IllegalArgumentException("resource layout requires its declared current container custody");
        }
        @Override public WorldId world(){return stock.world();}
        @Override public long epoch(){return authority.authorityEpoch();}
    }
    /** A mobile compartment follows its exact live body, not a fixed-building lease. */
    public record Attached(Actor carrier, ResourceCustody.Container custody, int slots) implements Source {
        public Attached {
            Objects.requireNonNull(carrier); Objects.requireNonNull(custody);
            if (carrier.authority().body().location().kind() != ActorKind.PACK_ANIMAL
                    || !custody.section().equals(ContainerSectionId.STOCK) || slots < 1 || slots > 15)
                throw new IllegalArgumentException("attached stock requires its explicit pack body and finite compartment");
        }
        @Override public WorldId world() { return carrier.world(); }
        @Override public long epoch() { return carrier.epoch(); }
    }
    public ResourceStockLayout {
        Objects.requireNonNull(expected);Objects.requireNonNull(source);
        bindingsBefore=List.copyOf(bindingsBefore);observed=List.copyOf(observed);
        if(!expected.custody().equals(source.custody()) || bindingsBefore.size()>27 || observed.isEmpty() || observed.size()>27
                || bindingsBefore.stream().anyMatch(binding->!binding.accountId().equals(expected.id()))
                || bindingsBefore.stream().map(PhysicalStackBinding::id).distinct().count()!=bindingsBefore.size()
                || observed.stream().map(FungiblePhysicalObservation.Stack::address).distinct().count()!=observed.size()
                || bindingsBefore.stream().map(PhysicalStackBinding::authorityEpoch).distinct().count()>1)
            throw new IllegalArgumentException("resource layout lost its exact account, source or bounded preimage");
        if(source instanceof Actor actor) {
            if(observed.size()!=1 || expected.actorPresentation().isEmpty())throw new IllegalArgumentException("personal layout lost its sole declared presentation");
            var address=observed.getFirst().address();
            if(!(address instanceof PhysicalStackAddress.ActorStack stack) || !stack.actorId().equals(actor.body().actorId())
                    || !stack.entityId().equals(ActorBodyId.entityId(actor.world(),actor.body().actorId()))
                    || !expected.actorPresentation().orElseThrow().equals(switch(address) {
                        case PhysicalStackAddress.ActorPocket pocket -> new ActorItemSlot.Pocket(pocket.slot());
                        case PhysicalStackAddress.ActorHand hand -> new ActorItemSlot.Hand(hand.hand());
                        default -> throw new IllegalArgumentException("personal layout uses a foreign physical address");
                    }))throw new IllegalArgumentException("personal layout changed its actor, native body or declared slot");
        }
        if (source instanceof Attached attached && observed.stream().anyMatch(stack -> !(stack.address() instanceof PhysicalStackAddress.ContainerSlot slot)
                || !slot.slot().containerId().equals(attached.custody().containerId()) || slot.slot().slot() < 0 || slot.slot().slot() >= attached.slots()))
            throw new IllegalArgumentException("attached layout names another container or cargo slot");
    }
    public List<PhysicalStackBinding> bindings(FungibleResourceLedger ledger){return FungiblePhysicalObservation.bind(ledger,expected.id(),source.epoch(),observed);}
    public boolean current(FungibleResourceLedger ledger) {
        return expected.equals(ledger.accounts().get(expected.id())) && new HashSet<>(bindingsBefore).equals(new HashSet<>(ledger.bindingsAtAccount(expected.id())));
    }
    public FungibleResourceLedger apply(FungibleResourceLedger ledger) {
        if(!current(ledger))throw new IllegalArgumentException("observed layout has a stale canonical account or physical preimage");
        var replacements=bindings(ledger);
        if(!bindingsBefore.isEmpty() && bindingsBefore.getFirst().authorityEpoch()!=source.epoch()) {
            if(!(source instanceof Actor || source instanceof Attached) || bindingsBefore.getFirst().authorityEpoch()>=source.epoch())
                throw new IllegalArgumentException("resource layout cannot replace foreign/stale source custody");
            // The same body owner has durably retired the older incarnation and
            // admitted this one. Releasing its old bindings does not spend stock.
            ledger=ledger.releaseBindings(expected.id(),bindingsBefore.getFirst().authorityEpoch());
        }
        return ledger.rebind(expected.id(),source.epoch(),replacements);
    }
}

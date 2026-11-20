package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Exact quantity consequences, reusing the established ledger arithmetic.
 * No old WorldState, activity grant or native effect is manufactured here. */
public sealed interface ResourceStockNativeEffect permits ResourceStockNativeEffect.BodyDrop,
        ResourceStockNativeEffect.GroundExit, ResourceStockNativeEffect.GroundHandoff, ResourceStockNativeEffect.ContainerDrop, StationStockNative, PlayerStockContainerMove {
    default SubjectId sourceAccount() {
        return switch (this) {
            case PlayerStockContainerMove move -> move.sourceAccount();
            case StationStockNative station -> station.expected().id();
            case CorpseDrop drop -> drop.expected().id();
            case AttachedCorpseDrop drop -> drop.expected().id();
            case GroundExit exit -> exit.expected().id();
            case GroundHandoff handoff -> handoff.expected().id();
            case ContainerDrop drop -> drop.expected().id();
        };
    }
    Set<SubjectId> accounts();
    Set<SubjectId> containers();
    Optional<SubjectId> actor();
    void requireScope(CanonicalOwnerId owner);
    void requirePreimage(CanonicalOwnerId owner,FungibleResourceLedger resources);
    FungibleResourceLedger apply(CanonicalOwnerId owner,FungibleResourceLedger resources);

    sealed interface BodyDrop extends ResourceStockNativeEffect permits CorpseDrop, AttachedCorpseDrop {
        ActorBodyDied death(); UUID fatalityTicket(); long fatalitySequence();
    }
    record CorpseDrop(CustodyAccount expected,PhysicalStackBinding binding,ActorBodyDied death,
            UUID fatalityTicket,long fatalitySequence,long sourceIncarnation,ResourceCustody.Ground destination,long carrierIncarnation)
            implements BodyDrop {
        public CorpseDrop {
            Objects.requireNonNull(expected);Objects.requireNonNull(binding);Objects.requireNonNull(death);
            Objects.requireNonNull(fatalityTicket);Objects.requireNonNull(destination);
            if (!expected.custody().equals(new ResourceCustody.Actor(death.body().actorId()))
                    || !(binding.address() instanceof PhysicalStackAddress.ActorStack address)
                    || !address.actorId().equals(death.body().actorId())
                    || binding.authorityEpoch()!=death.body().physicalEpoch() || fatalitySequence<1 || sourceIncarnation<1 || carrierIncarnation<1)
                throw new IllegalArgumentException("corpse quantity drop lost its exact body/epoch/native births");
            whole(expected,binding);
        }
        public SubjectId destinationAccountId(){return new SubjectId("custody:world-"+destination.entityId());}
        @Override public Set<SubjectId> accounts(){return Set.of(expected.id(),destinationAccountId());}
        @Override public Set<SubjectId> containers(){return Set.of();}
        @Override public Optional<SubjectId> actor(){return Optional.of(death.body().actorId());}
        @Override public void requireScope(CanonicalOwnerId owner) {
            var address=(PhysicalStackAddress.ActorStack)binding.address();
            if (!address.entityId().equals(ActorBodyId.entityId(owner.world(),death.body().actorId())))
                throw new IllegalArgumentException("corpse quantity drop belongs to a foreign native world/body");
        }
        @Override public void requirePreimage(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requireScope(owner);current(owner,resources,expected,List.of(binding));
            if (resources.accounts().containsKey(new SubjectId("custody:world-"+destination.entityId())))
                throw new IllegalArgumentException("corpse quantity drop carrier already has canonical custody");
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requirePreimage(owner,resources);
            return resources.releaseObservedActorAccountToGround(expected.id(),death.body().actorId(),
                    ActorBodyId.entityId(owner.world(),death.body().actorId()),binding.authorityEpoch(),destination);
        }
    }
    /** One complete account in the declared mobile compartment. All of its
     * physical slots leave together, through the existing conservation arithmetic. */
    record AttachedCorpseDrop(CustodyAccount expected, List<PhysicalStackBinding> bindings,
            io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset asset, ActorBodyDied death,
            UUID fatalityTicket, long fatalitySequence, long sourceIncarnation, List<DropPortion> portions) implements BodyDrop {
        public AttachedCorpseDrop {
            Objects.requireNonNull(expected); bindings = List.copyOf(bindings); Objects.requireNonNull(asset); Objects.requireNonNull(death);
            Objects.requireNonNull(fatalityTicket); portions = List.copyOf(portions);
            if (!asset.actorId().equals(death.body().actorId()) || !expected.custody().equals(new ResourceCustody.Container(asset.containerId()))
                    || !expected.claimQuantities().isEmpty() || bindings.isEmpty() || bindings.size() > asset.stackSlots() || bindings.size() != portions.size()
                    || fatalitySequence < 1 || sourceIncarnation < 1 || bindings.stream().map(PhysicalStackBinding::address).distinct().count() != bindings.size()
                    || portions.stream().map(DropPortion::slot).distinct().count() != portions.size()
                    || portions.stream().map(DropPortion::carrier).distinct().count() != portions.size())
                throw new IllegalArgumentException("attached corpse drop lost its declared body, compartment or bounded births");
            var quantities = new HashMap<SubjectId, Integer>();
            for (var binding : bindings) {
                if (!binding.accountId().equals(expected.id()) || binding.authorityEpoch() != death.body().physicalEpoch() || !binding.claimQuantities().isEmpty()
                        || !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) || !slot.slot().containerId().equals(asset.containerId())
                        || slot.slot().slot() >= asset.stackSlots() || portions.stream().noneMatch(part -> part.slot() == slot.slot().slot() && part.quantity() == binding.quantity()))
                    throw new IllegalArgumentException("attached corpse drop changed a retained slot, epoch or quantity");
                binding.lotQuantities().forEach((lot, quantity) -> quantities.merge(lot, quantity, Math::addExact));
            }
            if (!quantities.equals(expected.lotQuantities())) throw new IllegalArgumentException("attached corpse drop omitted account quantities");
        }
        @Override public Set<SubjectId> accounts() {
            var result = new HashSet<SubjectId>(); result.add(expected.id()); portions.forEach(part -> result.add(part.account())); return Set.copyOf(result);
        }
        @Override public Set<SubjectId> containers() { return Set.of(asset.containerId()); }
        @Override public Optional<SubjectId> actor() { return Optional.of(asset.actorId()); }
        @Override public void requireScope(CanonicalOwnerId owner) { Objects.requireNonNull(owner); }
        @Override public void requirePreimage(CanonicalOwnerId owner, FungibleResourceLedger resources) {
            current(owner, resources, expected, bindings);
            if (portions.stream().anyMatch(part -> resources.accounts().containsKey(part.account()))) throw new IllegalArgumentException("attached corpse reused a ground carrier");
            moved(resources);
        }
        private FungibleResourceLedger moved(FungibleResourceLedger resources) { return dropped(resources, expected, portions); }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId owner, FungibleResourceLedger resources) { requirePreimage(owner, resources); return moved(resources); }
    }
    enum Exit { PLAYER_PICKUP, DESTROYED }
    enum Removal { KILLED,DISCARDED }
    record GroundExit(CustodyAccount expected,PhysicalStackBinding binding,long sourceIncarnation,
            Exit exit,Optional<UUID> player,Map<SubjectId,Integer> departed,Optional<Removal> removal) implements ResourceStockNativeEffect {
        public GroundExit {
            Objects.requireNonNull(expected);Objects.requireNonNull(binding);Objects.requireNonNull(exit);Objects.requireNonNull(player);
            departed=Map.copyOf(departed);Objects.requireNonNull(removal);ground(expected,binding);whole(expected,binding);
            if (sourceIncarnation<1 || player.isPresent()!=(exit==Exit.PLAYER_PICKUP) || removal.isPresent()!=(exit==Exit.DESTROYED)
                    || departed.isEmpty() || departed.entrySet().stream().anyMatch(e->e.getValue()<1 || e.getValue()>binding.lotQuantities().getOrDefault(e.getKey(),0))
                    || exit==Exit.DESTROYED && !departed.equals(binding.lotQuantities()))
                throw new IllegalArgumentException("ground exit lacks its exact native participant or bounded debit");
        }
        @Override public Set<SubjectId> accounts(){return Set.of(expected.id());}
        @Override public Set<SubjectId> containers(){return Set.of();}
        @Override public Optional<SubjectId> actor(){return Optional.empty();}
        @Override public void requireScope(CanonicalOwnerId owner){Objects.requireNonNull(owner);}
        @Override public void requirePreimage(CanonicalOwnerId owner,FungibleResourceLedger resources){current(owner,resources,expected,List.of(binding));}
        public List<FungiblePhysicalObservation.Stack> remaining() {
            int quantity=binding.quantity()-departed.values().stream().mapToInt(Integer::intValue).sum();
            return quantity==0?List.of():List.of(new FungiblePhysicalObservation.Stack(binding.address(),binding.itemKind(),quantity));
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requirePreimage(owner,resources);
            return switch(exit) {
                case PLAYER_PICKUP -> resources.departObserved(expected.id(),binding.authorityEpoch(),departed,remaining());
                case DESTROYED -> resources.departObserved(expected.id(),binding.authorityEpoch(),departed,List.of());
            };
        }
    }
    sealed interface Destination permits GroundDestination,ContainerDestination {
        CustodyAccount expected();List<PhysicalStackBinding> bindings();long epoch();
    }
    record GroundDestination(CustodyAccount expected,PhysicalStackBinding binding,long incarnation) implements Destination {
        public GroundDestination {
            Objects.requireNonNull(expected);Objects.requireNonNull(binding);ground(expected,binding);whole(expected,binding);
            if(incarnation<1)throw new IllegalArgumentException("ground merge lost its native destination incarnation");
        }
        @Override public List<PhysicalStackBinding> bindings(){return List.of(binding);}
        @Override public long epoch(){return binding.authorityEpoch();}
    }
    record ContainerDestination(CustodyAccount expected,List<PhysicalStackBinding> bindings,
            ResourceStockLayout.Container authority,List<FungiblePhysicalHandoff.SlotAmount> slots) implements Destination {
        public ContainerDestination {
            Objects.requireNonNull(expected);bindings=List.copyOf(bindings);Objects.requireNonNull(authority);slots=List.copyOf(slots);
            if(!expected.custody().equals(authority.custody()) || bindings.size()>27 || slots.isEmpty() || slots.size()>27
                    || bindings.stream().map(PhysicalStackBinding::id).distinct().count()!=bindings.size()
                    || bindings.stream().map(PhysicalStackBinding::address).distinct().count()!=bindings.size()
                    || bindings.stream().anyMatch(b->!b.accountId().equals(expected.id()) || b.authorityEpoch()!=authority.epoch())
                    || slots.stream().map(FungiblePhysicalHandoff.SlotAmount::address).distinct().count()!=slots.size()
                    || slots.stream().anyMatch(s->!(s.address() instanceof PhysicalStackAddress.ContainerSlot slot)
                        || !slot.slot().containerId().equals(authority.custody().containerId())))
                throw new IllegalArgumentException("ground inventory handoff lost its declared container lease/layout");
        }
        @Override public long epoch(){return authority.epoch();}
    }
    record GroundHandoff(CustodyAccount expected,PhysicalStackBinding binding,long sourceIncarnation,Destination destination)
            implements ResourceStockNativeEffect {
        public GroundHandoff {
            Objects.requireNonNull(expected);Objects.requireNonNull(binding);Objects.requireNonNull(destination);
            ground(expected,binding);whole(expected,binding);
            if(sourceIncarnation<1 || expected.id().equals(destination.expected().id())
                    || !destination.expected().claimQuantities().isEmpty()
                    || destination instanceof GroundDestination target && binding.quantity()+target.binding().quantity()>64)
                throw new IllegalArgumentException("ground handoff lost its distinct unclaimed native endpoints");
        }
        @Override public Set<SubjectId> accounts(){return Set.of(expected.id(),destination.expected().id());}
        @Override public Set<SubjectId> containers(){return destination instanceof ContainerDestination container ? Set.of(container.authority().custody().containerId()) : Set.of();}
        @Override public Optional<SubjectId> actor(){return Optional.empty();}
        @Override public void requireScope(CanonicalOwnerId owner) {
            if(destination instanceof ContainerDestination container && !container.authority().stock().equals(owner))
                throw new IllegalArgumentException("ground inventory destination belongs to another declared stock owner");
        }
        @Override public void requirePreimage(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requireScope(owner);current(owner,resources,expected,List.of(binding));
            current(owner,resources,destination.expected(),destination.bindings());
        }
        public FungibleResourceHandoffObserved transfer(FungibleResourceLedger resources) {
            return switch(destination) {
                case GroundDestination ground -> FungiblePhysicalHandoff.returnToExisting(resources,expected.id(),binding.authorityEpoch(),binding,
                        ground.expected().id(),ground.epoch(),ground.binding());
                case ContainerDestination container -> FungiblePhysicalHandoff.transferToSlots(resources,binding,
                        container.expected().id(),container.expected().custody(),container.epoch(),container.slots());
            };
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requirePreimage(owner,resources);var result=transfer(resources);
            return resources.transferObservedToExistingAccount(expected.id(),destination.expected().id(),result.sourceEpoch(),result.destinationEpoch(),
                    result.lotQuantities(),Map.of(),result.remainingSource(),result.destinationBindings());
        }
    }
    /** A single account-wide native drop. All slots are fenced together, so
     * separately prepared slot requests cannot invalidate each other's preimage. */
    record DropPortion(int slot,int quantity,UUID carrier,long incarnation,BlockPosition position) {
        public DropPortion {
            Objects.requireNonNull(carrier);Objects.requireNonNull(position);
            if(slot<0 || slot>=54 || quantity<1 || quantity>64 || incarnation<1)throw new IllegalArgumentException("invalid native storage drop portion");
        }
        public SubjectId account(){return new SubjectId("custody:world-"+carrier);}
    }
    record ContainerDrop(CustodyAccount expected,List<PhysicalStackBinding> bindings,EquipmentContainerMove.Storage storage,
            long sourceIncarnation,List<DropPortion> portions,EquipmentContainerMove.ProviderRemoval removal) implements ResourceStockNativeEffect {
        public ContainerDrop {
            Objects.requireNonNull(expected);Objects.requireNonNull(storage);Objects.requireNonNull(removal);bindings=List.copyOf(bindings);portions=List.copyOf(portions);
            if(removal.authority()!=storage.capacityAuthority())throw new IllegalArgumentException("quantity departure changed its declared provider-removal authority");
            if((!(expected.custody() instanceof ResourceCustody.Container container) || !container.containerId().equals(storage.container().id())) || sourceIncarnation<1
                    || !expected.claimQuantities().isEmpty() || bindings.isEmpty() || bindings.size()>54 || portions.isEmpty() || portions.size()>256
                    || bindings.stream().map(PhysicalStackBinding::id).distinct().count()!=bindings.size()
                    || bindings.stream().map(PhysicalStackBinding::address).distinct().count()!=bindings.size()
                    || portions.stream().map(DropPortion::carrier).distinct().count()!=portions.size())
                throw new IllegalArgumentException("native storage drop lost its bounded account/layout or distinct births");
            var quantities=new HashMap<Integer,Integer>();portions.forEach(part->quantities.merge(part.slot(),part.quantity(),Math::addExact));
            for(var binding:bindings) {
                if(!binding.accountId().equals(expected.id()) || binding.authorityEpoch()!=storage.custody().authorityEpoch()
                        || !binding.claimQuantities().isEmpty() || !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot)
                        || !slot.slot().containerId().equals(storage.container().id()) || slot.slot().slot()>=storage.container().slotCount()
                        || quantities.getOrDefault(slot.slot().slot(),0)!=binding.quantity())
                    throw new IllegalArgumentException("native storage drop changed its slot, lease or quantity");
                quantities.remove(slot.slot().slot());
            }
            if(!quantities.isEmpty())throw new IllegalArgumentException("native storage drop invented a source slot");
        }
        public PhysicalStackBinding binding(){return bindings.getFirst();}
        @Override public Set<SubjectId> accounts(){var accounts=new HashSet<SubjectId>();accounts.add(expected.id());portions.forEach(p->accounts.add(p.account()));return Set.copyOf(accounts);}
        @Override public Set<SubjectId> containers(){return Set.of(((ResourceCustody.Container)expected.custody()).containerId());}
        @Override public Optional<SubjectId> actor(){return Optional.empty();}
        @Override public void requireScope(CanonicalOwnerId owner) {
            if(!owner.subject().equals(storage.container().ownerId()))throw new IllegalArgumentException("native storage drop changed economic title");
        }
        @Override public void requirePreimage(CanonicalOwnerId owner,FungibleResourceLedger resources) {
            requireScope(owner);current(owner,resources,expected,bindings);
            if(portions.stream().anyMatch(p->resources.accounts().containsKey(p.account())))throw new IllegalArgumentException("native storage drop reused a ground account");
            // Exercise the existing conservation arithmetic before accepting any native intent.
            moved(resources);
        }
        private FungibleResourceLedger moved(FungibleResourceLedger resources) {
            return dropped(resources, expected, portions);
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId owner,FungibleResourceLedger resources){requirePreimage(owner,resources);return moved(resources);}
    }
    private static FungibleResourceLedger dropped(FungibleResourceLedger resources, CustodyAccount expected, List<DropPortion> portions) {
        var custody = (ResourceCustody.Container) expected.custody();
        for (var portion : portions) {
            var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(custody.containerId(), portion.slot()));
            var source = resources.bindingsAtAccount(expected.id()).stream().filter(binding -> binding.address().equals(address)).findFirst().orElseThrow();
            var receipt = FungiblePhysicalHandoff.transferToSlot(resources, source, portion.quantity(), portion.account(),
                    new ResourceCustody.Ground(portion.carrier(), portion.position()), 1, new PhysicalStackAddress.WorldEntity(portion.carrier()));
            resources = resources.transferObservedToNewAccount(expected.id(), receipt.destinationAccount(), receipt.sourceEpoch(), receipt.destinationEpoch(),
                    receipt.lotQuantities(), receipt.claimQuantities(), receipt.remainingSource(), receipt.destinationBindings());
        }
        return resources;
    }
    private static void whole(CustodyAccount account,PhysicalStackBinding binding) {
        if(!binding.accountId().equals(account.id()) || !binding.lotQuantities().equals(account.lotQuantities())
                || !binding.claimQuantities().isEmpty() || !account.claimQuantities().isEmpty() || binding.quantity()>64)
            throw new IllegalArgumentException("native quantity effect requires its exact whole unclaimed stack");
    }
    private static void ground(CustodyAccount account,PhysicalStackBinding binding) {
        if(!(account.custody() instanceof ResourceCustody.Ground ground)
                || !binding.address().equals(new PhysicalStackAddress.WorldEntity(ground.entityId())))
            throw new IllegalArgumentException("native ground effect changed its exact carrier address");
    }
    private static void current(CanonicalOwnerId owner,FungibleResourceLedger resources,CustodyAccount account,List<PhysicalStackBinding> bindings) {
        if(!account.equals(resources.accounts().get(account.id())) || !new HashSet<>(bindings).equals(new HashSet<>(resources.bindingsAtAccount(account.id())))
                || !account.claimQuantities().isEmpty() || account.lotQuantities().keySet().stream()
                    .anyMatch(id->!resources.lots().get(id).economicOwnerId().equals(owner.subject())))
            throw new IllegalArgumentException("native quantity effect changed its account, binding, claims or economic title");
    }
}

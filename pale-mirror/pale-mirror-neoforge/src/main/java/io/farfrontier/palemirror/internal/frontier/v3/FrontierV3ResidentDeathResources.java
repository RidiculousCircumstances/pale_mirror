package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import org.apache.pekko.actor.typed.ActorSystem;

/** Resource-family adapter. Complete item-owner addresses come from the admitted loan,
 * are retained in the fatality image, and never rediscovered from a corpse/item tag. */
final class FrontierV3ResidentDeathResources implements FrontierV3ResidentBodies.Resources {
    private final Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final Supplier<FrontierV3SecurityOwners.Bindings> bindings;
    private final ActorSystem<?> system;
    private java.util.function.Consumer<io.farfrontier.palemirror.frontier.v3.api.SubjectId> actorReady;
    private final Supplier<FrontierV3OwnedStockNative> stockNative;
    private final Map<CanonicalOwnerId, FrontierV3OwnedEquipmentDeath> disposals = new HashMap<>();
    private final Map<CanonicalOwnerId, java.util.concurrent.CompletableFuture<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>> retirements = new HashMap<>();
    FrontierV3ResidentDeathResources(Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            Supplier<FrontierV3SecurityOwners.Bindings> bindings,Supplier<FrontierV3OwnedStockNative> stockNative,ActorSystem<?> system) {
        this.residents = residents; this.bindings = bindings;this.stockNative=stockNative; this.system = system;
    }
    @Override public String diagnostic(ServerLevel level, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        var owners = bindings.get(); return owners == null ? "" : FrontierV3OwnedAttachedStock.diagnostic(level, owners, actor);
    }
    @Override public void bindReady(java.util.function.Consumer<io.farfrontier.palemirror.frontier.v3.api.SubjectId> ready) {
        if(actorReady!=null)throw new IllegalStateException("body resource readiness already bound");actorReady=java.util.Objects.requireNonNull(ready);
    }
    @Override public io.farfrontier.palemirror.frontier.v3.api.SubjectId pollReadyActor() {
        var current=bindings.get();return current==null?null:current.pollNativeBodyReady();
    }
    @Override public FrontierV3NativeEffect.Admission prepareBirth(ServerLevel level, Mob body, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        var person = residents.get(actor); var authority = person == null ? null : person.authorityView().map(view -> view.state()).orElse(null);
        return authority == null ? FrontierV3NativeEffect.Admission.waiting("RESIDENT_AUTHORITY_PUBLICATION")
                : FrontierV3ResidentBodyActivities.prepareBirth(level, bindings.get(), authority, body);
    }
    @Override public boolean departureReady(ResidentAuthorityState authority, FrontierV3ActorBodyDeparture departure) {
        return FrontierV3ResidentBodyActivities.departureReady(bindings.get(), authority, departure);
    }
    @Override public List<CanonicalOwnerId> capture(ServerLevel level, Mob corpse, ActorBodyDied death) {
        var addresses = bindings.get(); if (addresses == null) return List.of();
        var owners=new LinkedHashSet<CanonicalOwnerId>();
        // These are read-only incoming edges published by the actual custody
        // owners. A late security projection cannot erase a live loan/stack.
        for(var item:addresses.actorEquipment(death.body().actorId()))owners.add(item.owner);
        for(var stock:addresses.stockInputs(death.body().actorId())) {
            owners.add(stock.owner);
            stock.state().ifPresent(value -> owners.addAll(value.cargo().retainedCustodians(death.body().actorId())));
        }
        // The vanilla hand loop skips chance=0 entirely, including damage randomization.
        // Change it only after the fatality snapshot/intent is durable (caller owns timing).
        return List.copyOf(owners);
    }
    @Override public void beforeNativeDeath(Mob corpse, List<CanonicalOwnerId> owners) {
        if(owners.stream().anyMatch(owner->owner.kind()==CanonicalOwnerId.Kind.EXACT_CUSTODY))corpse.setDropChance(EquipmentSlot.MAINHAND, 0);
    }
    /** Keep the parent's bounded receipt until stock owners consume their terminal acknowledgements.
     * The stopped point can retain this wait; no historical retired-ticket index is needed. */
    @Override public boolean released(FrontierV3OperationReceipt fatality,FrontierV3BodyResourceSnapshot snapshot) {
        var addresses=bindings.get();if(addresses==null)return false;
        for(var address:snapshot.resourceOwners())if(address.kind()==CanonicalOwnerId.Kind.RESOURCE_CUSTODY) {
            var resource=addresses.resources().get(address.subject());var read=resource==null?null:resource.read().orElse(null);
            if(read==null || !resource.owner.equals(address))return false;
            if(read.nativeIntentions().stream().anyMatch(request->request.effect() instanceof ResourceStockNativeEffect.BodyDrop drop
                    && drop.fatalityTicket().equals(fatality.ticket())))return false;
        }
        return true;
    }
    @Override public boolean settled(ServerLevel level, ActorBodyDied death, FrontierV3OperationReceipt fatality, FrontierV3BodyResourceSnapshot snapshot) {
        var owners = snapshot.resourceOwners();
        if (owners.isEmpty()) return snapshot.slots(level).values().stream().allMatch(net.minecraft.world.item.ItemStack::isEmpty);
        var slots = snapshot.slots(level); var hand = new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN);
        var addresses = bindings.get(); if (addresses == null) return false;
        var accounted=new HashSet<ActorItemSlot>();var attachedAccounted=new HashSet<PhysicalStackAddress.ContainerSlot>();var exact=new ArrayList<CanonicalOwnerId>();
        for(var owner:owners)switch(owner.kind()) {
            case EXACT_CUSTODY -> exact.add(owner);
            case RESOURCE_CUSTODY -> {
                var service=stockNative.get();if(service==null || !service.settledBody(level,owner,death,fatality,snapshot,accounted))return false;
                var asset = addresses.attachedStorage(death.body().actorId());
                if (asset.isPresent() && !FrontierV3AttachedStockDeath.settled(level, addresses.resources().get(owner.subject()), service, asset.orElseThrow(), death, fatality, snapshot, attachedAccounted)) return false;
            }
            default -> throw new IllegalStateException("unsupported declared resident death resource owner");
        }
        if (!snapshot.attached().isEmpty()) {
            var observed = FrontierV3StoredAttachedStorage.load(snapshot.attached());
            for (var slot : observed.slots()) if (!slot.empty() && !attachedAccounted.contains(new PhysicalStackAddress.ContainerSlot(
                    new InventoryCustody.ContainerSlot(observed.containerId(), slot.slot())))) return false;
        }
        if(exact.size()>1)throw new IllegalStateException("resident fatality retained competing exact item owners");
        if(slots.entrySet().stream().anyMatch(entry->!entry.getValue().isEmpty() && !accounted.contains(entry.getKey())
                && (exact.isEmpty() || !entry.getKey().equals(hand))))return false;
        if(exact.isEmpty())return true;
        var owner = exact.getFirst(); var resource = addresses.equipment().get(owner.subject());
        if (resource == null || !resource.owner.equals(owner)) throw new IllegalStateException("retained death resource address changed");
        var person = residents.get(death.body().actorId());
        var item = resource.state().orElse(null);
        if (item != null && item.bodyCustodyReleased(death.body().actorId()) && slots.get(hand).isEmpty())
            return storedDeath(level, person, resource, death);
        if (person.bodyView().map(value -> value.state().body().location().condition().status() == ActorLifeStatus.DEAD).orElse(false)
                && person.authorityView().flatMap(value -> value.state().death()).filter(value -> value.body().equals(death.body())).isPresent()) {
            if (!disposals.computeIfAbsent(owner, ignored -> new FrontierV3OwnedEquipmentDeath(resource, system, ()->actorReady.accept(death.body().actorId()))).advance(level, death, fatality)) return false;
            return settleClosedEquipment(resource.state().orElseThrow(), death, fatality.ticket(),
                    person.authorityView().orElseThrow().state().death().orElseThrow());
        }
        return false;
    }
    /** A closed item disposal is common to every borrower. Only security owns a guard retirement. */
    boolean settleClosedEquipment(ExactEquipmentState item, ActorBodyDied death, UUID fatalityTicket, ResidentDeathNotice notice) {
        var closed = item.death().lastClosed().filter(value -> value.target().equals(item.owner())
                && value.observed().request().death().equals(death)
                && value.observed().request().fatalityTicket().equals(fatalityTicket)).orElse(null);
        if (closed == null || !notice.body().equals(death.body()) || !notice.target().world().equals(item.owner().world())) return false;
        var owner = item.owner();
        if (closed.observed().request().reservation().producer().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY) {
            disposals.remove(owner); retirements.remove(owner); return true;
        }
        var addresses = bindings.get(); if (addresses == null) return false;
        var home = addresses.homes().get(closed.observed().request().reservation().producer().subject());
        if (home == null || !home.owner().equals(closed.observed().request().reservation().producer()) || home.view().isEmpty()) return false;
        var appointment = home.view().orElseThrow().state().appointments().values().stream()
                .filter(value -> value.equipmentOwner().equals(owner) && value.reservation().equals(closed.observed().request().reservation())
                        && value.duty().execution().actorId().equals(death.body().actorId())).findFirst().orElse(null);
        if (appointment == null) {
            disposals.remove(owner); retirements.remove(owner); return true;
        }
        var duty = appointment.duty().id();
        var pending = retirements.get(owner);
        if (pending != null) {
            if (!pending.isDone()) return false;
            retirements.remove(owner);
            try {
                var reply = pending.join();
                if (reply.status() == io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Status.REFUSED)
                    throw new IllegalStateException("security refused its released dead guard");
                home.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Projection(reply.state().revision(), reply.state()));
                var current=home.view().orElseThrow().state().appointments().get(duty);
                boolean retired = current==null;
                if (retired) disposals.remove(owner);
                else if(current.stock().filter(stock->!stock.closed()).isEmpty())
                    actorReady.accept(death.body().actorId()); // Known next step, not an outstanding peer wait.
                return retired;
            } catch (java.util.concurrent.CompletionException unavailable) { actorReady.accept(death.body().actorId());return false; }
        }
        var event = new GuardRecruitmentEvent.Died(duty, notice, closed);
        var future = org.apache.pekko.actor.typed.javadsl.AskPattern.<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Command,
                io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.RetireDead(event, reply),
                    java.time.Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        retirements.put(owner, future); future.whenComplete((ignored, error) -> actorReady.accept(death.body().actorId())); return false;
    }
    private boolean storedDeath(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle person,
            FrontierV3SecurityOwners.EquipmentHandle resource, ActorBodyDied death) {
        var notice = person.authorityView().flatMap(value -> value.state().death()).filter(value -> value.body().equals(death.body())).orElse(null);
        if (notice == null) return false;
        var item = resource.state().orElseThrow();
        if (item.reservation().filter(loan -> loan.operation().producer().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY).isPresent()) return true;
        var home = bindings.get().homes().get(person.declaration().settlementId()); if (home == null || home.view().isEmpty()) return false;
        var appointment = home.view().orElseThrow().state().appointments().values().stream()
                .filter(value -> value.equipmentOwner().equals(resource.owner) && value.duty().execution().actorId().equals(death.body().actorId()))
                .findFirst().orElse(null);
        if (appointment == null) { retirements.remove(resource.owner); return true; }
        var duty = appointment.duty().id();
        if (appointment.equipmentTransfer().isPresent()) return false;
        var pending = retirements.get(resource.owner);
        if (pending != null) {
            if (!pending.isDone()) return false;
            retirements.remove(resource.owner);
            try {
                var receipt = pending.join(); home.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Projection(receipt.state().revision(), receipt.state()));
            } catch (java.util.concurrent.CompletionException unavailable) { actorReady.accept(death.body().actorId());return false; }
            var retained=home.view().orElseThrow().state().appointments().get(duty);
            if(retained==null || retained.storedDeath().isEmpty() && retained.retirement().isEmpty() && retained.storedRecall().isEmpty())
                actorReady.accept(death.body().actorId());
            return false;
        }
        if (appointment.storedDeath().isPresent() || appointment.retirement().isPresent() || appointment.storedRecall().isPresent()) return false; // The owner resumes its retained release and publishes readiness.
        var future = org.apache.pekko.actor.typed.javadsl.AskPattern.<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Command,
                io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.RetireStoredDead(duty,
                        appointment.duty().revision(), notice, resource.state().orElseThrow(), reply), java.time.Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        retirements.put(resource.owner, future); future.whenComplete((ignored, error) -> actorReady.accept(death.body().actorId())); return false;
    }

}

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
    private final Runnable ready;
    private final Map<CanonicalOwnerId, FrontierV3OwnedEquipmentDeath> disposals = new HashMap<>();
    private final Map<CanonicalOwnerId, java.util.concurrent.CompletableFuture<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>> retirements = new HashMap<>();
    FrontierV3ResidentDeathResources(Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            Supplier<FrontierV3SecurityOwners.Bindings> bindings, ActorSystem<?> system, Runnable ready) {
        this.residents = residents; this.bindings = bindings; this.system = system; this.ready = ready;
    }
    @Override public boolean prepareBirth(ServerLevel level, Mob body, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        return FrontierV3ResidentBodyActivities.prepareBirth(level, bindings.get(), actor, body);
    }
    @Override public boolean departureReady(io.farfrontier.palemirror.frontier.v3.api.SubjectId actor, FrontierV3ActorBodyDeparture departure) {
        return FrontierV3ResidentBodyActivities.departureReady(bindings.get(), actor, departure);
    }
    @Override public List<CanonicalOwnerId> capture(ServerLevel level, Mob corpse, ActorBodyDied death) {
        var addresses = bindings.get(); if (addresses == null) return List.of();
        var person = residents.get(death.body().actorId());
        var home = addresses.homes().get(person.declaration().settlementId()); if (home == null || home.view().isEmpty()) return List.of();
        var appointments = home.view().orElseThrow().state().appointments().values().stream()
                .filter(appointment -> death.expectedExecution().equals(Optional.of(appointment.duty().execution()))).toList();
        if (appointments.isEmpty()) return List.of();
        if (appointments.size() != 1) throw new IllegalStateException("resident death has competing equipment appointments");
        var appointment = appointments.getFirst(); var resource = addresses.equipment().get(appointment.equipmentOwner().subject());
        if (resource == null || !resource.owner.equals(appointment.equipmentOwner())) throw new IllegalStateException("death lost its declared item owner address");
        // The vanilla hand loop skips chance=0 entirely, including damage randomization.
        // Change it only after the fatality snapshot/intent is durable (caller owns timing).
        return List.of(appointment.equipmentOwner());
    }
    @Override public void beforeNativeDeath(Mob corpse, List<CanonicalOwnerId> owners) {
        if (!owners.isEmpty()) corpse.setDropChance(EquipmentSlot.MAINHAND, 0);
    }
    @Override public boolean settled(ServerLevel level, ActorBodyDied death, FrontierV3OperationReceipt fatality, FrontierV3BodyResourceSnapshot snapshot) {
        var owners = snapshot.resourceOwners();
        if (owners.isEmpty()) return snapshot.slots(level).values().stream().allMatch(net.minecraft.world.item.ItemStack::isEmpty);
        if (owners.size() != 1 || !snapshot.attached().isEmpty() || !snapshot.effects().isEmpty()) return false;
        var slots = snapshot.slots(level); var hand = new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN);
        if (slots.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(hand) && !entry.getValue().isEmpty())) return false;
        var addresses = bindings.get(); if (addresses == null) return false;
        var owner = owners.getFirst(); var resource = addresses.equipment().get(owner.subject());
        if (resource == null || !resource.owner.equals(owner)) throw new IllegalStateException("retained death resource address changed");
        var person = residents.get(death.body().actorId());
        var item = resource.state().orElse(null);
        if (item != null && item.item().custody() instanceof InventoryCustody.ContainerSlot
                && slots.get(hand).isEmpty() && item.transfer().isEmpty() && item.meleeUse().pending().isEmpty() && item.death().pending().isEmpty())
            return storedDeath(level, person, resource, death);
        if (person.bodyView().map(value -> value.state().body().location().condition().status() == ActorLifeStatus.DEAD).orElse(false)
                && person.authorityView().flatMap(value -> value.state().death()).filter(value -> value.body().equals(death.body())).isPresent()) {
            if (!disposals.computeIfAbsent(owner, ignored -> new FrontierV3OwnedEquipmentDeath(resource, system, ready)).advance(level, death, fatality)) return false;
            var closed = resource.state().orElseThrow().death().lastClosed().orElseThrow();
            var home = addresses.homes().get(closed.observed().request().reservation().producer().subject());
            if (home == null || !home.owner().equals(closed.observed().request().reservation().producer()) || home.view().isEmpty()) return false;
            var duty = death.expectedExecution().orElseThrow().activityOwnerId();
            if (!home.view().orElseThrow().state().appointments().containsKey(duty)) {
                disposals.remove(owner); retirements.remove(owner); return true;
            }
            var pending = retirements.get(owner);
            if (pending != null) {
                if (!pending.isDone()) return false;
                retirements.remove(owner);
                try {
                    var reply = pending.join();
                    if (reply.status() == io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Status.REFUSED)
                        throw new IllegalStateException("security refused its released dead guard");
                    home.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Projection(reply.state().revision(), reply.state()));
                    boolean retired = !reply.state().appointments().containsKey(duty);
                    if (retired) disposals.remove(owner);
                    return retired;
                } catch (java.util.concurrent.CompletionException unavailable) { return false; }
            }
            var notice = person.authorityView().orElseThrow().state().death().orElseThrow();
            var event = new GuardRecruitmentEvent.Died(duty, notice, closed);
            var future = org.apache.pekko.actor.typed.javadsl.AskPattern.<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Command,
                    io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply -> new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.RetireDead(event, reply),
                        java.time.Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            retirements.put(owner, future); future.whenComplete((ignored, error) -> ready.run()); return false;
        }
        return false;
    }    private boolean storedDeath(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle person,
            FrontierV3SecurityOwners.EquipmentHandle resource, ActorBodyDied death) {
        var notice = person.authorityView().flatMap(value -> value.state().death()).filter(value -> value.body().equals(death.body())).orElse(null);
        if (notice == null) return false;
        var home = bindings.get().homes().get(person.declaration().settlementId()); if (home == null || home.view().isEmpty()) return false;
        var duty = death.expectedExecution().orElseThrow().activityOwnerId(); var appointment = home.view().orElseThrow().state().appointments().get(duty);
        if (appointment == null) { retirements.remove(resource.owner); return true; }
        if (appointment.equipmentTransfer().isPresent()) return false;
        var pending = retirements.get(resource.owner);
        if (pending != null) {
            if (!pending.isDone()) return false;
            retirements.remove(resource.owner);
            try {
                var receipt = pending.join(); home.published(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Projection(receipt.state().revision(), receipt.state()));
            } catch (java.util.concurrent.CompletionException unavailable) { return false; }
            return false;
        }
        if (appointment.storedDeath().isPresent() || appointment.retirement().isPresent() || appointment.storedRecall().isPresent()) return false; // The owner resumes its retained release and publishes readiness.
        var future = org.apache.pekko.actor.typed.javadsl.AskPattern.<io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Command,
                io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity.RetireStoredDead(duty,
                        appointment.duty().revision(), notice, resource.state().orElseThrow(), reply), java.time.Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        retirements.put(resource.owner, future); future.whenComplete((ignored, error) -> ready.run()); return false;
    }

}

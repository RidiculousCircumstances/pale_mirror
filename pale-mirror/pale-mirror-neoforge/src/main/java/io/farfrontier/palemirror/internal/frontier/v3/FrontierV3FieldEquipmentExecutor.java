package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import java.util.*;

/** Field adapter for the shared inventory and durable Minecraft operation protocol. No independent tick loop. */
final class FrontierV3FieldEquipmentExecutor {
    private record ReturnSelection(FieldEquipment.ReturnBasis basis,
            java.util.concurrent.Future<Optional<FieldEquipmentChanged>> future) { }
    private static final Map<FrontierV3ServerRuntime<?, ?>, Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ReturnSelection>> RETURNS = new IdentityHashMap<>();
    static void forget(FrontierV3ServerRuntime<?, ?> runtime) {
        var pending = RETURNS.remove(runtime);
        if (pending != null) pending.values().forEach(value -> value.future().cancel(false));
    }
    /** Immutable endpoint search uses the bounded auxiliary worker, never the native effect lane. */
    private static void selectReturn(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierWorldState state, ResourceSiteHarvestJob job) {
        var pending = RETURNS.computeIfAbsent(runtime, ignored -> new LinkedHashMap<>());
        pending.entrySet().removeIf(entry -> {
            if (entry.getValue().basis().current(state)) return false;
            entry.getValue().future().cancel(false); return true;
        });
        var selection = pending.get(job.id());
        if (selection == null) {
            if (pending.size() >= 32) return;
            runtime.prepareReadOnly(() -> {
                try { return FieldEquipment.selectReturn(state, job); }
                catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    return Optional.<FieldEquipmentChanged>empty();
                }
            }).ifPresent(future -> pending.put(job.id(), new ReturnSelection(FieldEquipment.ReturnBasis.capture(state, job), future)));
            return;
        }
        if (!selection.future().isDone()) return;
        pending.remove(job.id());
        try {
            selection.future().get().filter(event -> WorkEquipmentStorage.available(state,
                    FieldEquipment.held(state, job), event.returnTarget().orElseThrow())).ifPresent(event ->
                        FrontierV3CommandSubmission.submit(runtime, "field-equipment-return-storage", job.id().value(), event));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("field endpoint preparation interrupted", error);
        } catch (java.util.concurrent.ExecutionException error) {
            throw new IllegalStateException("field endpoint preparation failed", error.getCause());
        }
    }
    /** Saved body evidence drains an unused preparation before its body/container fences.
     * Also accepts that exact retired incarnation to recover an already-stranded preparation;
     * a new body epoch, loaded/returning entity or attempted effect can never use this path. */
    static void recoverDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        runtime.decodedState().ifPresent(state -> reconcileDeparture(level, runtime, state));
    }
    private static boolean reconcileDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierWorldState state) {
        for (var site : state.resourceSites().sites().values()) for (var job : site.harvestJobs().values()) {
            var step = job.equipment().pending().orElse(null);
            if (step != null && FrontierV3DepartedBodyEvidence.absent(level, runtime, state,
                    step.observation().actuation().body()) && abortUnused(level, runtime, job, step)) return true;
        }
        return false;
    }
    static boolean abortUnused(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            ResourceSiteHarvestJob job, WorkEquipmentStep step) {
        var preparation = new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(),
                FieldEquipmentChanged.Action.PREPARE, Optional.of(step));
        var unused = FrontierV3MinecraftOperation.cancelUnusedPreparation(level,
                FrontierV3OperationReceipt.Protocol.FIELD_EQUIPMENT, job.id(), preparation);
        if (unused.isEmpty()) return false;
        var aborted = new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(),
                FieldEquipmentChanged.Action.ABORT_UNATTEMPTED, Optional.of(step));
        if (unused.orElseThrow().cancelledTicket().isPresent())
            FrontierV3OperationConfirmation.submitRecovery(level, runtime,
                    unused.orElseThrow().cancelledTicket().orElseThrow(), aborted, Optional.empty());
        else FrontierV3CommandSubmission.submit(runtime, "field-equipment-departure-abort", job.id().value(), aborted);
        return true;
    }
    static Optional<FrontierV3OperationAftermath> deathEffect(ServerLevel level, FrontierWorldState state,
            ResourceSiteHarvestJob job, net.minecraft.world.entity.Mob body) {
        var step = job.equipment().pending().orElse(null);
        if (step == null || !(body instanceof Villager worker)) return Optional.empty();
        var physical = FrontierV3PhysicalContainer.loaded(level, state, step.slot().containerId()).orElse(null);
        if (physical == null) return Optional.empty();
        var order = FieldEquipment.order(state, job, Optional.of(step.slot()));
        var adapter = new FrontierV3EquipmentItemTransfer(physical.inventory(), worker, step.item(), step.slot(), order.direction());
        var participants = List.of(physical.persistence().get(),
                FrontierV3OperationEntityParticipant.current(worker, step.observation().actuation().body().physicalEpoch()));
        var declaration = FrontierV3MinecraftOperation.declaration(FrontierV3OperationReceipt.Protocol.FIELD_EQUIPMENT,
                job.id(), new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(),
                        FieldEquipmentChanged.Action.PREPARE, Optional.of(step)), participants);
        boolean applied = adapter.after();
        if (!applied && !adapter.before()) return Optional.empty();
        var consequence = new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(), applied
                ? FieldEquipmentChanged.Action.RETIRED_APPLIED : FieldEquipmentChanged.Action.RETIRED_UNAPPLIED, Optional.of(step));
        return FrontierV3OperationAftermath.capture(level, declaration, participants, consequence, applied,
                applied ? adapter::after : adapter::before);
    }
    static boolean progress(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierWorldState state, ResourceSiteHarvestJob job, Villager worker) {
        var execution = state.actorExecutions().current(ActorActivityKind.FIELD_HARVEST).get(job.workerId());
        if (execution == null || !execution.activityOwnerId().equals(job.id())) return false;
        if (FieldEquipment.needsService(state, job)) {
            FrontierV3CommandSubmission.submit(runtime, "field-equipment-service-required", job.id().value(),
                    new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(),
                            FieldEquipmentChanged.Action.SERVICE_REQUIRED, Optional.empty()));
            return true;
        }
        if (FieldEquipment.needsReturnStorage(state, job)) {
            selectReturn(runtime, state, job);
            return true;
        }
        if (!FieldEquipment.transferring(job)) return false;
        var step = job.equipment().pending().orElse(null);
        var endpoint = FieldEquipment.endpoint(state, job);
        if (step == null && (!FrontierV3SemanticMovement.arrived(level, worker, endpoint.station())
                || !state.actorLocations().get(job.workerId()).supportingSurface().equals(endpoint.station()))) return false;
        var physical = FrontierV3PhysicalContainer.loaded(level, state, endpoint.containerId()).orElse(null);
        if (physical == null) return true;
        var actuation = FrontierV3ActorActuation.capture(state, worker, execution, runtime::decodedState);
        if (!actuation.current(worker)) return true;
        if (step == null) {
            if (!HarvestServiceAccess.available(state, job) || !ReferenceContainerCustody.hasOperationalCustody(state, endpoint.containerId())
                    || !FieldEquipment.transferAvailable(state, job)
                    || FrontierV3ContainerEffectFence.pending(level, state, endpoint.containerId())) return true;
            var order = FieldEquipment.order(state, job, Optional.empty());
            var item = ((ActorContainerItemOrder.Portion.Exact) order.portion()).item();
            var adapter = new FrontierV3EquipmentItemTransfer(physical.inventory(), worker, item, order.exactSlot(), order.direction());
            if (!adapter.before()) return true;
            long epoch = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(endpoint.containerId())).authorityEpoch();
            step = new WorkEquipmentStep(new ActorHotObservation(actuation.id(), job.storageRevision()), item, order.exactSlot(), epoch);
            FrontierV3CommandSubmission.submit(runtime, "field-equipment-prepare", job.id().value(),
                    new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(), FieldEquipmentChanged.Action.PREPARE, Optional.of(step)));
            return true;
        }
        if (!step.observation().actuation().equals(actuation.id())) return true;
        var order = FieldEquipment.order(state, job, Optional.of(step.slot()));
        var adapter = new FrontierV3EquipmentItemTransfer(physical.inventory(), worker, step.item(), step.slot(), order.direction());
        var prepare = new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(), FieldEquipmentChanged.Action.PREPARE, Optional.of(step));
        var participants = List.of(physical.persistence().get(),
                FrontierV3OperationEntityParticipant.current(worker, actuation.id().body().physicalEpoch()));
        var declaration = FrontierV3MinecraftOperation.declaration(FrontierV3OperationReceipt.Protocol.FIELD_EQUIPMENT,
                job.id(), prepare, participants);
        var result = FrontierV3MinecraftOperation.applyDeferred(level, declaration, participants, adapter::before, FrontierV3NativeEffect.observed(adapter::apply), adapter::after);
        if (result.complete()) FrontierV3OperationConfirmation.submit(level, runtime, result.ticket(),
                new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(), FieldEquipmentChanged.Action.CONFIRM, Optional.of(step)),
                () -> FrontierV3ActorCarryProjection.rememberConfirmed(runtime.decodedState().orElseThrow(), job.workerId(), worker));
        return true;
    }
    private FrontierV3FieldEquipmentExecutor() { }
}

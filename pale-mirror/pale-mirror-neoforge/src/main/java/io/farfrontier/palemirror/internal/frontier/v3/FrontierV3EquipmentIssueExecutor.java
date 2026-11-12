package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurface;
import io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceStatus;
import io.farfrontier.palemirror.frontier.v3.model.EquipmentIssueObservation;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.EquipmentIssueStateSupport;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalEffectObservation;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalIntentTransition;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.Container;
import io.farfrontier.palemirror.frontier.v3.model.EquipmentServiceBoundary;
import io.farfrontier.palemirror.frontier.v3.model.EquipmentPhysicalAuthority;

import java.util.List;
import java.util.Optional;

/**
 * One loaded-chunk, durable-before-effect declared-storage-to-Villager equipment hand-off.
 *
 * <p>The canonical item remains in its source slot until an exact tagged stack is observed in
 * the exact deterministic resident body hand. The common native journal owns attempt permission;
 * matching preimages after a crash never authorize replay. Mixed results remain unresolved.</p>
 */
final class FrontierV3EquipmentIssueExecutor {
    private FrontierV3EquipmentIssueExecutor() { }

    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null); if (state == null) return;
        // A naturally unloaded earlier depot or resident is a deferral.  It
        // must not prevent a later loaded exact hand-off from making progress.
        // The canonical ledger has an explicit 4,096-intent retention bound;
        // this family scan is therefore deterministic and bounded.
        FrontierV3EquipmentServicePort.resumeConfirmations(level, runtime);
        state = runtime.decodedState().orElseThrow();
        var pending = pendingIntents(state);
        final var current = state;
        FrontierV3PhysicalIntentScheduling.firstActionable(pending, intent -> readiness(level, current, intent))
                .ifPresent(intent -> execute(level, runtime, current, intent));
    }

    static List<PhysicalIntent> pendingIntents(FrontierWorldState state) {
        return state.physicalIntents().values().stream()
                .filter(intent -> intent.kind() == PhysicalIntentKind.EQUIPMENT_ISSUE)
                .filter(intent -> intent.status() == PhysicalIntentStatus.PREPARED || intent.status() == PhysicalIntentStatus.RUNNING
                        || intent.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART)
                .toList();
    }

    static FrontierV3PhysicalIntentScheduling.Readiness readiness(ServerLevel level, FrontierWorldState state, PhysicalIntent intent) {
        return readinessDetail(level, state, intent).selection();
    }

    /** Read-only explanation of the exact same physical admission predicate used by {@link #readiness}. */
    static Readiness readinessDetail(ServerLevel level, FrontierWorldState state, PhysicalIntent intent) {
        if (FrontierV3EquipmentServicePort.awaitingConfirmation(level, intent))
            return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "AWAITING_RETAINED_NATIVE_CONFIRMATION");
        Target target = target(state, intent);
        if (target == null) return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.INVALID, "CANONICAL_TARGET_INVALID");
        if (!FrontierV3LoadedWorld.ready(level, target.chestPosition())) return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "STORAGE_CHUNK_UNLOADED");
        Container chest = FrontierV3PhysicalContainer.loaded(level, state, target.sourceSlot().containerId())
                .map(FrontierV3PhysicalContainer::inventory).orElse(null);
        if (chest == null) return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "OWNED_STORAGE_UNAVAILABLE");
        Villager resident = resident(level, state, target.residentId());
        if (resident == null) return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "EXACT_HOT_RESIDENT_UNAVAILABLE");
        if (intent.status() == PhysicalIntentStatus.PREPARED && !FrontierV3EquipmentServicePort.ready(state, intent, resident))
            return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "RESIDENT_NOT_AT_DECLARED_STORAGE_PORT");
        if (intent.status() != PhysicalIntentStatus.PREPARED && sourceMatches(chest, target)
                && resident.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()
                && !FrontierV3EquipmentServicePort.readyForInspection(state, intent, resident))
            return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "INSPECTION_RETRY_PORT_UNAVAILABLE");
        if (intent.status() == PhysicalIntentStatus.PREPARED
                && FrontierV3ContainerEffectFence.pending(level, state, EquipmentPhysicalAuthority.container(intent)))
            return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.DEFERRED, "CONTAINER_PHYSICAL_EFFECT_UNSETTLED");
        return new Readiness(FrontierV3PhysicalIntentScheduling.Readiness.RUNNABLE, "READY");
    }

    private static void execute(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                FrontierWorldState state, PhysicalIntent intent) {
        Target target = target(state, intent);
        if (target == null) { unknown(runtime, intent.id(), "canonical-conflict"); return; }
        var physical = FrontierV3PhysicalContainer.loaded(level, state, target.sourceSlot().containerId()).orElse(null);
        Villager resident = resident(level, state, target.residentId());
        if (physical == null || resident == null) return;
        if (intent.status() == PhysicalIntentStatus.PREPARED) {
            if (!FrontierV3EquipmentServicePort.ready(state, intent, resident)
                    || FrontierV3ContainerEffectFence.pending(level, state, target.sourceSlot().containerId())) return;
            transition(runtime, intent.id(), PhysicalIntentStatus.RUNNING, Optional.empty(), "running");
            return; // The canonical continuation must be durable before native admission.
        }
        var storage = state.replicaCustody().custodyByScope().get(
                io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody.scopeId(target.sourceSlot().containerId()));
        if (storage == null) return;
        var body = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state, target.residentId());
        var transfer = FrontierV3EquipmentTransferOperation.prepare(level, state.bootstrap().worldId(), intent, target.item(),
                target.sourceSlot(), physical, resident, body.physicalEpoch(), storage.authorityEpoch());
        var result = transfer.apply(level, () -> FrontierV3EquipmentServicePort.readyForInspection(
                runtime.decodedState().orElseThrow(), intent, resident));
        if (result.complete()) confirm(level, runtime, intent, target, result.ticket());
        else if (!result.pending() && intent.status() != PhysicalIntentStatus.UNKNOWN_AFTER_RESTART)
            unknown(runtime, intent.id(), "native-" + result.status().name().toLowerCase(java.util.Locale.ROOT));
    }

    private static Target target(FrontierWorldState state, PhysicalIntent intent) {
        final io.farfrontier.palemirror.frontier.v3.model.EquipmentServiceCapabilities.Capability declaration;
        try { declaration = EquipmentServiceBoundary.capability(intent); }
        catch (IllegalArgumentException invalid) { return null; }
        SubjectId ownerId = declaration.ownerId(intent);
        SubjectId residentId = declaration.actorId(intent);
        SubjectId itemId = intent.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.EQUIPMENT);
        ExactItemStack item = state.inventory().items().get(itemId);
        try {
            if (intent.status() == PhysicalIntentStatus.PREPARED) EquipmentIssueStateSupport.validateIntent(state, intent);
            else EquipmentServiceBoundary.validateInspection(state, intent);
        }
        catch (IllegalArgumentException invalid) { return null; }
        if (item == null || !(item.custody() instanceof InventoryCustody.ContainerSlot source)) return null;
        ContainerSurface surface = state.inventory().surfaces().get(source.containerId());
        if (surface == null || surface.status() != ContainerSurfaceStatus.ACTIVE) return null;
        return new Target(ownerId, residentId, item, source, new BlockPos(surface.position().x(), surface.position().y(), surface.position().z()));
    }

    private static Villager resident(ServerLevel level, FrontierWorldState state, SubjectId residentId) {
        if (state.ambientLeases().get(residentId) == null || state.ambientLeases().get(residentId).status() != AmbientLeaseStatus.HOT) return null;
        var body = level.getEntity(FrontierV3AmbientActorExecutor.entityId(state, residentId));
        return body instanceof Villager villager && FrontierV3AmbientActorExecutor.owned(villager, residentId,
                io.farfrontier.palemirror.frontier.v3.model.ActorKind.RESIDENT) ? villager : null;
    }

    private static boolean sourceMatches(Container chest, Target target) {
        return target.sourceSlot().slot() >= 0 && target.sourceSlot().slot() < chest.getContainerSize()
                && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(target.sourceSlot().slot()), target.item());
    }

    private static void confirm(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntent intent, Target target, java.util.UUID ticket) {
        EquipmentIssueObservation observation = new EquipmentIssueObservation(FrontierV3EquipmentServicePort.observationId(intent),
                intent.id(), target.ownerId(), target.residentId(), target.item().id(), target.sourceSlot());
        var physical = FrontierV3PhysicalContainer.loaded(level, runtime.decodedState().orElseThrow(), target.sourceSlot().containerId())
                .orElseThrow(() -> new IllegalStateException("confirmed equipment transfer lost its exact physical storage"));
        var result = FrontierV3OperationConfirmation.submitOutcome(level, runtime, ticket,
                FrontierV3EquipmentServicePort.storageReceipt(runtime.decodedState().orElseThrow(), intent, observation, physical));
        if(result == FrontierV3OperationConfirmation.Outcome.REJECTED)throw new IllegalStateException("equipment issue confirmation was rejected: "+result);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.debug("PMV3_EQUIPMENT_TRANSFER intent={} item={} nativeTicket={} confirmation={}",
                intent.id(), target.item().id(), ticket, result);
    }

    private static void unknown(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntentId id, String phase) {
        transition(runtime, id, PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, Optional.empty(), phase);
    }

    private static boolean transition(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntentId id, PhysicalIntentStatus status,
                                      Optional<PhysicalEffectObservation> observation, String phase) {
        return transitionResult(runtime, id, status, observation, phase) instanceof CommandResult.Accepted;
    }

    private static CommandResult transitionResult(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntentId id, PhysicalIntentStatus status,
                                                   Optional<PhysicalEffectObservation> observation, String phase) {
        io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalState<?> checkpoint = runtime.canonicalState().orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
        CommandId command = commandId(phase, checkpoint.revision());
        return runtime.submit(new FrontierCommand(1, command, checkpoint.worldId(), checkpoint.revision(), checkpoint.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(command), new PhysicalIntentTransition(id, status, observation)))
                .orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
    }

    /** Revision makes each accepted executor command unique without embedding an unbounded semantic ID. */
    static CommandId commandId(String phase, io.farfrontier.palemirror.frontier.v3.api.Revision revision) {
        return new CommandId("executor:equipment-issue-" + phase + "-r" + revision.value());
    }

    record Target(SubjectId ownerId, SubjectId residentId, ExactItemStack item, InventoryCustody.ContainerSlot sourceSlot,
                  BlockPos chestPosition) { }

    /** Bounded physical readiness for one exact equipment issue; diagnostics never invent a second predicate. */
    record Readiness(FrontierV3PhysicalIntentScheduling.Readiness selection, String detail) {
        Readiness {
            java.util.Objects.requireNonNull(selection, "equipment issue readiness selection");
            if (detail == null || detail.isBlank()) throw new IllegalArgumentException("equipment issue readiness detail is required");
        }
    }
}

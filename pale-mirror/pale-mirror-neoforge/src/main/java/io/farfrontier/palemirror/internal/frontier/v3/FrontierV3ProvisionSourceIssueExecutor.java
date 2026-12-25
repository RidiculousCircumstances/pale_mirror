package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.Comparator;
import java.util.Optional;

/**
 * The physical source side of an exact meal batch.  It deliberately observes only the named
 * depot slot: the following semantic receipt is what moves the issued quantity into the retained
 * batch bearer, so a chest mutation can never silently feed a different resident.
 */
final class FrontierV3ProvisionSourceIssueExecutor {
    private FrontierV3ProvisionSourceIssueExecutor() { }

    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null);
        if (state == null) return;
        state.physicalIntents().values().stream().sorted(Comparator.comparing(PhysicalIntent::id))
                .filter(intent -> intent.kind() == PhysicalIntentKind.PROVISION_SOURCE_ISSUE)
                .filter(intent -> intent.status() == PhysicalIntentStatus.PREPARED || intent.status() == PhysicalIntentStatus.RUNNING
                        || intent.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART)
                .findFirst().ifPresent(intent -> execute(level, runtime, state, intent));
    }

    private static void execute(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                FrontierWorldState state, PhysicalIntent intent) {
        Target target = target(state, intent);
        // A prepared source issue may legitimately retain COLD container custody.  In
        // particular, bootstrap must not turn an unmaterialized depot into a terminal
        // ambiguity before the naturally loaded station can establish its owned chest.
        // The intent is already reducer-validated; wait for the active retained surface
        // instead of manufacturing UNKNOWN from a missing projection.
        if (target == null) return;
        if (!level.hasChunkAt(target.position())) return;
        if (ReferenceContainerCustody.isReferenceContainer(state, target.slot().containerId())
                && !ReferenceContainerCustody.hasOperationalCustody(state, target.slot().containerId())) return;
        ChestBlockEntity chest = FrontierV3ContainerSurfaceExecutor.activeChest(level, target.position(), target.slot().containerId());
        if (chest == null) return;
        if (intent.status() != PhysicalIntentStatus.PREPARED) {
            if (issued(chest, target)) confirm(runtime, intent, target, chest);
            else unknown(runtime, intent.id(), "restart-postcondition-conflict");
            return;
        }
        if (!FrontierV3CargoHandoffExecutor.exactMatch(chest.getItem(target.slot().slot()), target.source())) {
            unknown(runtime, intent.id(), "source-precondition-conflict"); return;
        }
        if (!transition(runtime, intent.id(), PhysicalIntentStatus.RUNNING, Optional.empty(), "running")) return;
        ItemStack physical = chest.getItem(target.slot().slot());
        physical.shrink(target.count()); chest.setItem(target.slot().slot(), physical); chest.setChanged();
        if (!issued(chest, target)) { unknown(runtime, intent.id(), "source-effect-conflict"); return; }
        confirm(runtime, intent, target, chest);
    }

    private static Target target(FrontierWorldState state, PhysicalIntent intent) {
        try {
            SettlementProvision provision = ProvisionSourceIssueStateSupport.validateIntent(state, intent);
            SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
            ExactItemStack source = state.inventory().items().get(allocation.itemId());
            if (!(source.custody() instanceof InventoryCustody.ContainerSlot slot)) return null;
            ContainerSurface surface = state.inventory().surfaces().get(slot.containerId());
            if (surface == null || surface.status() != ContainerSurfaceStatus.ACTIVE) return null;
            return new Target(provision, allocation, source, slot,
                    new BlockPos(surface.position().x(), surface.position().y(), surface.position().z()));
        } catch (IllegalArgumentException invalid) { return null; }
    }

    private static boolean issued(ChestBlockEntity chest, Target target) {
        ItemStack stack = chest.getItem(target.slot().slot());
        int remaining = target.source().count() - target.count();
        return remaining == 0 ? stack.isEmpty() : FrontierV3CargoHandoffExecutor.exactMatch(stack,
                new ExactItemStack(target.source().id(), target.source().economicOwnerId(), target.source().itemKind(), remaining, target.source().custody()));
    }

    private static void confirm(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntent intent, Target target, ChestBlockEntity chest) {
        ProvisionSourceIssueObservation receipt = new ProvisionSourceIssueObservation(
                new PhysicalObservationId("observation:" + intent.id().value().replace(':', '-')), intent.id(), target.provision().settlementId(),
                target.allocation().allocationId(), target.source().id(), target.allocation().issuedItemId(), target.allocation().batchBearerId(),
                target.slot(), target.source().count(), target.source().count() - target.count());
        if (!transition(runtime, intent.id(), PhysicalIntentStatus.CONFIRMED, Optional.of(receipt), "confirmed")) {
            throw new IllegalStateException("provision source issue confirmation was rejected");
        }
        if (ReferenceContainerCustody.isReferenceContainer(runtime.decodedState().orElseThrow(), target.slot().containerId())) {
            // A source issue and the reference-custody reconciler are independent EFFECT
            // executors.  If its acquired epoch is still completing the ordinary same-tick
            // checkpoint, retain the confirmed receipt and let that owner close/re-emit on its
            // next bounded turn; a second source issue is impossible after CONFIRMED.
            FrontierV3ReferenceContainerCustodyExecutor.checkpointConfirmedMutation(runtime, target.slot().containerId(), chest);
        }
    }

    private static void unknown(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntentId id, String phase) {
        transition(runtime, id, PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, Optional.empty(), phase);
    }

    private static boolean transition(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, PhysicalIntentId id,
                                      PhysicalIntentStatus status, Optional<PhysicalEffectObservation> observation, String phase) {
        var checkpoint = runtime.canonicalState().orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
        CommandId command = new CommandId("executor:provision-source-issue-" + phase + "-" + id.value().replace(':', '-'));
        return runtime.submit(new FrontierCommand(1, command, checkpoint.worldId(), checkpoint.revision(), checkpoint.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(command), new PhysicalIntentTransition(id, status, observation)))
                .orElseThrow(() -> new IllegalStateException("v3 runtime is inactive")) instanceof CommandResult.Accepted;
    }

    private record Target(SettlementProvision provision, SettlementRationAllocation allocation, ExactItemStack source,
                          InventoryCustody.ContainerSlot slot, BlockPos position) {
        int count() { return allocation.count(); }
    }
}

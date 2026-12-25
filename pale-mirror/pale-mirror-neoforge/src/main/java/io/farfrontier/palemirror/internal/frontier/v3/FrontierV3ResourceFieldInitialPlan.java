package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldPhysicalSurface;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSite;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.Optional;

/** Bounded, restart-reconstructible first-field writes; no per-tick whole-layout plan allocation. */
final class FrontierV3ResourceFieldInitialPlan {
    enum Disposition { UNLOADED, BEFORE, APPLIED, FOREIGN }
    record Step(SubjectId siteId, long layoutRevision, String layoutFingerprint, int index,
                BlockPosition position, BlockState target) {
        Step {
            Objects.requireNonNull(siteId, "initial field site");
            Objects.requireNonNull(layoutFingerprint, "initial field layout fingerprint");
            Objects.requireNonNull(position, "initial field block");
            Objects.requireNonNull(target, "initial field target block");
            if (index < 0 || layoutRevision < 1 || !layoutFingerprint.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("initial field step has invalid layout identity");
        }
    }
    static final class Review {
        private final Step step;
        private final Disposition disposition;
        private final Optional<BlockState> observed;
        private final boolean writtenThisCall;
        private final boolean reconciledProjection;
        private final boolean neutralPredecessor;

        private Review(Step step, Disposition disposition, Optional<BlockState> observed, boolean writtenThisCall) {
            this(step, disposition, observed, writtenThisCall, false);
        }
        private Review(Step step, Disposition disposition, Optional<BlockState> observed, boolean writtenThisCall,
                       boolean reconciledProjection) {
            this(step, disposition, observed, writtenThisCall, reconciledProjection, false);
        }
        private Review(Step step, Disposition disposition, Optional<BlockState> observed, boolean writtenThisCall,
                       boolean reconciledProjection, boolean neutralPredecessor) {
            this.step = step; this.disposition = disposition; this.observed = observed;
            this.writtenThisCall = writtenThisCall;
            this.reconciledProjection = reconciledProjection;
            this.neutralPredecessor = neutralPredecessor;
        }
        Step step() { return step; }
        Disposition disposition() { return disposition; }
        Optional<BlockState> observed() { return observed; }
        boolean writtenThisCall() { return writtenThisCall; }
        boolean reconciledProjection() { return reconciledProjection; }
        /** An unchanged admitted ground block is not evidence of unrecorded crop work. */
        boolean preparationPermitted() {
            return observed.isPresent() && (disposition == Disposition.BEFORE
                    || disposition == Disposition.APPLIED && neutralPredecessor);
        }
        boolean matches(ResourceSite site, int nextWrite, Disposition expected) {
            return disposition == expected && step.equals(stepAt(site, nextWrite));
        }
        boolean matches(ResourceSite site, FrontierV3ResourceSiteLedger.InitialCursor cursor, Disposition expected) {
            return disposition == expected && step.equals(stepAt(site, cursor.nextWrite(), cursor.target()));
        }
    }

    private FrontierV3ResourceFieldInitialPlan() { }

    static int writeCount(ResourceSite site) {
        ResourceFieldLayout layout = Objects.requireNonNull(site, "initial field site").layout();
        return Math.addExact(layout.irrigationSlots().size(), Math.multiplyExact(layout.cells().size(), 2));
    }

    static Step stepAt(ResourceSite site, int index) {
        return stepAt(site, index, FrontierV3ResourceFieldWitness.claimed(site.id(), 1,
                ResourceFieldPhysicalSurface.fromCycle(ResourceFieldCycle.seeded(site.id(), site.layout(), 1))));
    }

    static Step stepAt(ResourceSite site, int index, FrontierV3ResourceFieldWitness snapshot) {
        Objects.requireNonNull(site, "initial field site");
        ResourceFieldLayout layout = site.layout();
        if (!snapshot.matchesLayout(site.id(), layout))
            throw new IllegalArgumentException("initial projection target has a foreign layout or owner");
        if (index < 0 || index >= writeCount(site)) throw new IllegalArgumentException("initial field write is outside its declared layout");
        int water = layout.irrigationSlots().size();
        BlockPosition position;
        BlockState target;
        if (index < water) {
            position = layout.irrigationSlots().get(index);
            target = Blocks.WATER.defaultBlockState();
        } else {
            int cellIndex = (index - water) >>> 1;
            ResourceFieldLayout.Cell cell = layout.cells().get(cellIndex);
            var condition = snapshot.cell(cell.id()).committed();
            if (((index - water) & 1) == 0) {
                position = cell.soil().support();
                target = FrontierV3FieldBlocks.soil(condition.soil());
            } else {
                position = cell.crop();
                target = switch (condition.crop()) {
                    case GROWING, MATURE -> FrontierV3FieldBlocks.crop(site.kind(), condition.growthStage());
                    case ABSENT -> Blocks.AIR.defaultBlockState();
                    default -> throw new IllegalArgumentException("initial projection cannot invent an unknown plant");
                };
            }
        }
        return new Step(site.id(), layout.revision(), layout.fingerprint(), index, position, target);
    }

    /** Read only the declared step; an unloaded position is never queried or forced into memory. */
    static Review observe(ServerLevel level, ResourceSite site, int index) {
        return observe(level, site, stepAt(site, index));
    }

    static Review observe(ServerLevel level, ResourceSite site, Step step) {
        Objects.requireNonNull(level, "initial field world");
        BlockPos position = new BlockPos(step.position().x(), step.position().y(), step.position().z());
        var chunk = FrontierV3LoadedWorld.chunk(level, position);
        if (chunk == null) return new Review(step, Disposition.UNLOADED, Optional.empty(), false);
        BlockState current = chunk.getBlockState(position);
        int water = site.layout().irrigationSlots().size();
        boolean cropStep = step.index() >= water && ((step.index() - water) & 1) == 1;
        boolean baseline = cropStep ? current.isAir()
                : (current.is(Blocks.DIRT) || current.is(Blocks.GRASS_BLOCK)
                        || current.is(Blocks.LIGHT_GRAY_CONCRETE)
                        || current.isSolidRender(level, position)
                            && io.farfrontier.palemirror.internal.world.GeneratedTerrainBaseline.matches(level, position, current))
                        && !chunk.getBlockState(position.below()).isAir();
        if (step.index() >= water) {
            var id = site.layout().cells().get((step.index() - water) >>> 1).id();
            var admitted = site.layout().extensions().stream().filter(extension -> extension.ground().containsKey(id))
                    .map(extension -> extension.ground().get(id)).findFirst();
            // Newly acquired land has an exact ground predecessor, not the authored graybox replacement policy.
            if (admitted.isPresent()) baseline = cropStep ? current.is(Blocks.AIR)
                    : FrontierV3FieldBlocks.soil(current) == admitted.orElseThrow();
        }
        Disposition disposition = current.equals(step.target()) ? Disposition.APPLIED
                : baseline ? Disposition.BEFORE : Disposition.FOREIGN;
        return new Review(step, disposition, Optional.of(current), false, false, baseline);
    }

    /** Prepared replay-safe projection accepts an observed target or writes its retained predecessor.
     * Neither path is evidence of crop work, custody transfer or a resource-producing effect. */
    static Review applyPrepared(ServerLevel level, ResourceSite site,
                                FrontierV3ResourceSiteLedger ledger) {
        if (!(ledger.fieldClaim(site.id()) instanceof FrontierV3ResourceSiteLedger.FieldInitialization claim))
            throw new IllegalStateException("initial field write has no current SavedData claim");
        FrontierV3ResourceSiteLedger.InitialCursor cursor = claim.cursor();
        if (!claim.siteId().equals(site.id()) || claim.status() != FrontierV3ResourceSiteLedger.Status.PENDING
                || !cursor.matches(site) || !cursor.prepared() || cursor.complete())
            throw new IllegalArgumentException("initial field write has no prepared SavedData cursor");
        int index = cursor.nextWrite();
        Step step = stepAt(site, index, cursor.target());
        Review before = observe(level, site, step);
        if (before.disposition() == Disposition.APPLIED) {
            // Only replay-safe current-state block projection is reconciled here.
            // This does not prove who wrote it, award work or replay an inventory effect.
            return new Review(step, Disposition.APPLIED, before.observed(), false, true);
        }
        if (before.disposition() != Disposition.BEFORE) return before;
        if (!before.observed().orElseThrow().equals(cursor.predecessor()))
            return new Review(step, Disposition.FOREIGN, before.observed(), false);
        BlockPos position = new BlockPos(step.position().x(), step.position().y(), step.position().z());
        if (!FrontierV3FieldBlocks.updateLoaded(level, position, step.target())) return observe(level, site, step);
        Review after = observe(level, site, step);
        return after.disposition() == Disposition.APPLIED
                ? new Review(after.step(), after.disposition(), after.observed(), true) : after;
    }

    /** A completed cursor is not proof that the complete field still exists at activation. */
    static void requireCompletePhysicalField(ServerLevel level, ResourceSite site,
                                             ResourceFieldCycle target,
                                             FrontierV3ResourceFieldWitness witness) {
        Objects.requireNonNull(level, "initial field world");
        Objects.requireNonNull(site, "initial field site");
        Objects.requireNonNull(target, "initial field target");
        Objects.requireNonNull(witness, "initial field witness");
        if (!site.id().equals(target.siteId()) || !witness.matchesCycle(target)
                || !site.layout().equals(target.layout()))
            throw new IllegalArgumentException("initial field physical completion has a foreign owner or layout");
        for (BlockPosition position : site.layout().irrigationSlots()) {
            BlockPos water = new BlockPos(position.x(), position.y(), position.z());
            if (!FrontierV3LoadedWorld.ready(level, water) || !level.getBlockState(water).is(Blocks.WATER))
                throw new IllegalStateException("initial field irrigation is unloaded or no longer present");
        }
        for (ResourceFieldLayout.Cell cell : site.layout().cells()) {
            var observed = FrontierV3ResourceFieldObservation.read(level, site.kind(), cell, "field-initial-activation:" + site.id().value());
            if (!(observed instanceof FrontierV3ResourceFieldObservation.Owned owned)
                    || !owned.condition().equals(ResourceFieldPhysicalSurface.Condition.of(target.cell(cell.id()))))
                throw new IllegalStateException("initial field cell is unloaded or differs from the seeded target: " + cell.id().value());
        }
    }
}

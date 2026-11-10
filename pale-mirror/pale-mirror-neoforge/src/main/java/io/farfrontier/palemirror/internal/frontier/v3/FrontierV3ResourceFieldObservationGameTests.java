package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalState;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCellTransition;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldPhysicalSurface;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSite;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/** Native evidence for the read-only, one-cell loaded-world classification seam. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ResourceFieldObservationGameTests {
    private static final SubjectId SITE = new SubjectId("site:field-observation-test");
    private FrontierV3ResourceFieldObservationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void firstSurveyedIngressRetainsExactSoilAndRejectsForeignPreimages(GameTestHelper helper) {
        var level = helper.getLevel();
        for (boolean changed : List.of(false, true)) {
            var soil = helper.absolutePos(new BlockPos(changed ? 6 : 4, 8, 4));
            level.setBlock(soil.below(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(soil, changed ? Blocks.STONE.defaultBlockState() : Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(soil.above(), Blocks.AIR.defaultBlockState(), 3);
            var id = new SubjectId("site:surveyed-ingress-" + changed);
            var layout = new ResourceFieldLayout(1, 2, List.of(cell(1, soil)), List.of());
            var declaration = new io.farfrontier.palemirror.frontier.v3.model.ResourceSiteDeclaration(id,
                    new SubjectId("settlement:surveyed-ingress"), new SubjectId("structure:surveyed-ingress"),
                    ResourceSiteKind.WHEAT_FIELD, new io.farfrontier.palemirror.frontier.v3.model.FieldLandOrigin(
                            io.farfrontier.palemirror.frontier.v3.model.FieldLandOrigin.Kind.SURVEYED,
                            Map.of(cell(1, soil).id(), ResourceFieldCycle.Soil.DIRT)));
            var site = declaration.describe(layout);
            var target = ResourceFieldCycle.restore(id, layout, 3, Map.of(cell(1, soil).id(),
                    new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND,
                            ResourceFieldCycle.Crop.MATURE, 7, false, false)));
            helper.assertTrue(!FrontierV3ResourceSiteExecutor.baseline(level, site)
                            && FrontierV3ResourceSiteRestartDispatcher.awaitingCellInitialization(level, site, declaration, null)
                            && !FrontierV3ResourceSiteRestartDispatcher.awaitingCellInitialization(level, site,
                                    io.farfrontier.palemirror.frontier.v3.model.ResourceSiteDeclaration.of(site), null),
                    "surveyed ownership reaches its exact cell owner, while ambiguous legacy ground stays refused");
            var ledger = FrontierV3ResourceSiteLedger.get(level);
            ledger.adoptSurveyedField(declaration, target,
                    new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:surveyed-ingress-" + changed));
            ledger.persist(level);
            var accepted = new FrontierCanonicalState<>(new WorldId("frontier:surveyed-ingress"),
                    new Revision(3), new SimInstant(30), target);
            var result = FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, accepted, cell(1, soil).id());
            if (changed) {
                helper.assertTrue(result == FrontierV3ResourceFieldGrowthProjector.Result.PHYSICAL_CONFLICT
                                && level.getBlockState(soil).is(Blocks.STONE) && level.getBlockState(soil.above()).isAir(),
                        "surveyed handoff never authorizes replacement of a foreign block");
            } else {
                for (int step = 0; step < 3 && !level.getBlockState(soil.above()).is(Blocks.WHEAT); step++)
                    result = FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, accepted, cell(1, soil).id());
                helper.assertTrue(result == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED
                                && level.getBlockState(soil).is(Blocks.FARMLAND)
                                && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 7
                                && ((FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, id))
                                        .witness().cell(cell(1, soil).id()).pending().isEmpty(),
                        "the retained COLD target projects from real soil over a cave through durable per-cell operations");
            }
        }
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void firstProjectionWritesMatureAndAbsentColdCellsWithoutHistoricalGrowth(GameTestHelper helper) {
        var level = helper.getLevel();
        var first = helper.absolutePos(new BlockPos(4, 8, 4));
        var second = helper.absolutePos(new BlockPos(5, 8, 4));
        for (var soil : List.of(first, second)) {
            level.setBlock(soil.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(soil.above(), Blocks.AIR.defaultBlockState(), 3);
        }
        var siteId = new SubjectId("site:field-current-initial-test");
        var layout = new ResourceFieldLayout(1, 3, List.of(cell(1, first), cell(2, second)), List.of());
        var site = new ResourceSite(siteId, new SubjectId("settlement:field-current-initial-test"),
                new SubjectId("structure:field-current-initial-test"), ResourceSiteKind.WHEAT_FIELD, layout);
        var target = ResourceFieldCycle.restore(siteId, layout, 3, Map.of(
                layout.cells().getFirst().id(), new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND,
                        ResourceFieldCycle.Crop.MATURE, 7, false, false),
                layout.cells().getLast().id(), new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT,
                        ResourceFieldCycle.Crop.ABSENT, 0, true, false)));
        helper.runAtTickTime(1, () -> {
            FrontierV3ResourceFieldInitialWriter.reserve(level, site,
                    new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:field-current-initial-test"), target);
            rejectInitialPreparationBeforeEffect(helper, site, () -> finishInitialProjection(helper, site, () -> {
                var witness = FrontierV3ResourceFieldWitness.claimed(siteId, target.epoch(), ResourceFieldPhysicalSurface.fromCycle(target));
                FrontierV3ResourceFieldInitialWriter.activate(level, site, target, witness);
                helper.assertTrue(level.getBlockState(first.above()).getValue(CropBlock.AGE) == 7
                        && level.getBlockState(second).is(Blocks.DIRT) && level.getBlockState(second.above()).isAir()
                        && persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldOwnership owner
                        && owner.witness().matchesCycle(target) && target.harvestedCount() == 0,
                        "initial materialization shows the retained mature/absent COLD surface and awards no crop work");
                helper.succeed();
            }));
        });
    }

    private static final class RefusedPreparation extends RuntimeException { }
    private static void rejectInitialPreparationBeforeEffect(GameTestHelper helper, ResourceSite site, Runnable completed) {
        try {
            FrontierV3ResourceFieldInitialWriter.writePreparedBatch(helper.getLevel(), site, writes -> {
                helper.assertTrue(!writes.isEmpty() && writes.size() <= FrontierV3ResourceFieldInitialWriter.MAX_BATCH_WRITES,
                        "initial field passes its exact bounded range to the registered before-write owner");
                throw new RefusedPreparation();
            });
            helper.runAfterDelay(1, () -> rejectInitialPreparationBeforeEffect(helper, site, completed));
        } catch (RefusedPreparation refused) {
            var persisted = (FrontierV3ResourceSiteLedger.FieldInitialization) persistedField(helper.getLevel(), site.id());
            helper.assertTrue(persisted.cursor().prepared() && persisted.cursor().nextWrite() == 0,
                    "failed cross-owner preparation retains the durable unapplied field range");
            for (var soil : site.soilSlots()) helper.assertTrue(helper.getLevel().getBlockState(
                    new BlockPos(soil.x(), soil.y(), soil.z())).is(Blocks.DIRT), "no soil write precedes the before-write fence");
            for (var crop : site.cropSlots()) helper.assertTrue(helper.getLevel().getBlockState(
                    new BlockPos(crop.x(), crop.y(), crop.z())).isAir(), "no crop write precedes the before-write fence");
            helper.runAfterDelay(1, completed);
        }
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void growthBatchRecoversIndividuallyAfterPartialPhysicalApplication(GameTestHelper helper) {
        var level = helper.getLevel();
        var first = helper.absolutePos(new BlockPos(4, 8, 4));
        var second = helper.absolutePos(new BlockPos(5, 8, 4));
        for (var soil : List.of(first, second)) {
            level.setBlock(soil.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(soil.above(), Blocks.AIR.defaultBlockState(), 3);
        }
        var siteId = new SubjectId("site:field-growth-batch-test");
        var layout = new ResourceFieldLayout(1, 3, List.of(cell(1, first), cell(2, second)), List.of());
        var site = new ResourceSite(siteId, new SubjectId("settlement:field-growth-batch-test"),
                new SubjectId("structure:field-growth-batch-test"), ResourceSiteKind.WHEAT_FIELD, layout);
        helper.runAtTickTime(1, () -> {
            FrontierV3ResourceFieldInitialWriter.reserve(level, site,
                    new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:field-growth-batch-test"));
            finishInitialProjection(helper, site, () -> {
            var seeded = ResourceFieldCycle.seeded(siteId, layout, 1);
            FrontierV3ResourceFieldInitialWriter.activate(level, site, seeded,
                    FrontierV3ResourceFieldWitness.claimed(siteId, 1, ResourceFieldPhysicalSurface.fromCycle(seeded)));
            var ids = layout.cells().stream().map(ResourceFieldLayout.Cell::id).toList();
            var grown = seeded.advanceGrowth(ids.getFirst()).advanceGrowth(ids.getLast());
            var accepted = new FrontierCanonicalState<>(new WorldId("frontier:field-growth-batch-test"),
                    new Revision(5), new SimInstant(5), grown);
            FrontierV3ResourceFieldGrowthProjector.projectAcceptedBatch(level, site, accepted, ids);
            var ledger = FrontierV3ResourceSiteLedger.get(level);
            var owner = (FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId);
            helper.assertTrue(ids.stream().allMatch(id -> owner.witness().cell(id).pending().isEmpty()
                            && owner.witness().cell(id).committed().growthStage() == 1)
                            && level.getBlockState(first.above()).getValue(CropBlock.AGE) == 1
                            && level.getBlockState(second.above()).getValue(CropBlock.AGE) == 1,
                    "bounded batch publishes separate real-cell results");
            var next = grown.advanceGrowth(ids.getFirst()).advanceGrowth(ids.getLast());
            var acceptedNext = new FrontierCanonicalState<>(accepted.worldId(), new Revision(6), new SimInstant(6), next);
            var witness = owner.witness();
            for (var id : ids) {
                var before = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, next, witness, id, "batch:before-crash");
                var transition = ResourceFieldCellTransition.between(siteId, 1, layout.revision(), id,
                        witness.cell(id).committed(), ResourceFieldPhysicalSurface.Condition.of(next.cell(id)));
                witness = witness.beginCanonicalProjection(acceptedNext, transition, "batch:prepared:" + id.value(), before);
            }
            var live = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
            ledger.replaceFieldClaim(live, live.withWitness(witness)); ledger.persist(level);
            helper.assertTrue(FrontierV3FieldProjectionOperation.apply(level, siteId, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, layout.requireCell(ids.getFirst()),
                    witness.cell(ids.getFirst()).pending().orElseThrow()).complete(), "first real operation applied before owner confirmation");
            // Restore the actual persisted pending claims: first physical effect applied, second not.
            var saved = (FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId);
            ledger.replaceFieldClaim((FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId), saved);
            boolean completed = false;
            for (int attempt = 0; attempt < 4 && !completed; attempt++) {
                FrontierV3ResourceFieldGrowthProjector.projectAcceptedBatch(level, site, acceptedNext, ids, true);
                // Resolve genuine storage receipts, never substitute a physical or canonical result.
                ledger.persist(level); FrontierV3OperationLedger.get(level).persist(level);
                var progress = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
                completed = ids.stream().allMatch(id -> progress.witness().cell(id).pending().isEmpty());
            }
            helper.assertTrue(completed, "deferred batch must resume after its exact durable permissions");
            var recovered = (FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId);
            helper.assertTrue(ids.stream().allMatch(id -> recovered.witness().cell(id).pending().isEmpty()
                            && recovered.witness().cell(id).committed().growthStage() == 2)
                            && level.getBlockState(first.above()).getValue(CropBlock.AGE) == 2
                            && level.getBlockState(second.above()).getValue(CropBlock.AGE) == 2,
                    "saved per-cell witnesses recover a split batch without duplicate growth");
            var single = new FrontierCanonicalState<>(accepted.worldId(), new Revision(7), new SimInstant(7),
                    next.advanceGrowth(ids.getFirst()));
            var singleResult = FrontierV3ResourceFieldGrowthProjector.Result.RETRY;
            for (int attempt = 0; attempt < 8 && singleResult == FrontierV3ResourceFieldGrowthProjector.Result.RETRY; attempt++) {
                singleResult = FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, single, ids.getFirst(), true);
                ledger.persist(level); FrontierV3OperationLedger.get(level).persist(level);
            }
            helper.assertTrue(singleResult == FrontierV3ResourceFieldGrowthProjector.Result.CURRENT
                            || singleResult == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED,
                    "single-cell admission must resume through the same durable operation permissions");
            helper.assertTrue(level.getBlockState(first.above()).getValue(CropBlock.AGE) == 3
                            && level.getBlockState(second.above()).getValue(CropBlock.AGE) == 2
                            && ((FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId))
                                    .witness().cell(ids.getFirst()).pending().isEmpty(),
                    "deferred single-cell result is durable and does not rewrite its neighbour");
            var interrupted = new FrontierCanonicalState<>(accepted.worldId(), new Revision(8), new SimInstant(8),
                    single.state().advanceGrowth(ids.getFirst()).advanceGrowth(ids.getLast()));
            var latest = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
            var prepared = latest.witness();
            for (var id : ids) {
                var transition = ResourceFieldCellTransition.between(siteId, 1, layout.revision(), id,
                        prepared.cell(id).committed(), ResourceFieldPhysicalSurface.Condition.of(interrupted.state().cell(id)));
                prepared = prepared.beginCanonicalProjection(interrupted, transition, "batch:unknown:" + id.value(),
                        FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, interrupted.state(), prepared, id, "batch:unknown-before"));
            }
            ledger.replaceFieldClaim(latest, latest.withWitness(prepared)); ledger.persist(level);
            var request = FrontierV3FieldProjectionOperation.request(level, siteId, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, layout.requireCell(ids.getFirst()),
                    prepared.cell(ids.getFirst()).pending().orElseThrow(), () -> { });
            // Inject an unknown live outcome, not a synthetic physical/canonical success.
            var unknown = FrontierV3MinecraftOperation.applyBatch(level, List.of(new FrontierV3MinecraftOperation.Request(
                    request.declaration(), request.participants(), request.before(),
                    FrontierV3NativeEffect.observed(() -> false), request.after()))).getFirst();
            helper.assertTrue(unknown.status() == FrontierV3MinecraftOperation.Status.AMBIGUOUS, "unknown is never retried from a matching preimage");
            var split = FrontierV3ResourceFieldGrowthProjector.projectAcceptedBatch(level, site, interrupted, ids, false);
            helper.assertTrue(split.cells().get(ids.getFirst()) == FrontierV3ResourceFieldGrowthProjector.Result.UNRESOLVED_OPERATION
                    && split.advancedCells() == 1, "batch preserves conflict while its independent neighbour progresses");
            var unresolved = ((FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId)).witness();
            var check = FrontierV3ResourceFieldHandoff.inspectCells(interrupted.state(), unresolved, layout.cells(),
                    id -> FrontierV3ResourceFieldObservation.read(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, layout.requireCell(id), "handoff:unknown-test"),
                    FrontierV3OperationLedger.get(level));
            var handoff = new FrontierV3HotHandoff.Review(8, List.of(check));
            helper.assertTrue(check.status() == FrontierV3HotHandoff.Status.CONFLICT && check.reason().contains(unknown.ticket().toString())
                    && handoff.presentable() && !handoff.ready(), "exact conflict is visible without granting HOT work or hiding the chunk");
            helper.succeed();
            });
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void soundCropWithBlockedWorkerHeadroomHasAnIndependentAccessObservation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        var cell = cell(1, soil);
        level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState()
                .setValue(CropBlock.AGE, 7), 3);
        level.setBlock(soil.above(2), Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            helper.assertTrue(FrontierV3ResourceFieldWorkAccessExecutor.read(level, cell).orElseThrow()
                            .equals(new FrontierV3ResourceFieldWorkAccessExecutor.Reading(false, "minecraft:air")),
                    "an intact crop does not obstruct standing headroom");
            level.setBlock(soil.above(2), Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(FrontierV3ResourceFieldWorkAccessExecutor.read(level, cell).orElseThrow()
                            .equals(new FrontierV3ResourceFieldWorkAccessExecutor.Reading(true, "minecraft:stone"))
                            && level.getBlockState(soil.above()).is(Blocks.WHEAT),
                    "the physical workstation is blocked while the crop remains intact");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void growthAdmissionRejectsForeignDimensionAndUnregisteredRuntime(GameTestHelper helper) {
        var configuration = FrontierWorldRuntimeDefinition.configuration(FrontierV3PhysicalWorld.WORLD_ID, 91L);
        var unregistered = FrontierV3ServerRuntime.failedStart(configuration,
                new FrontierFileStore(java.nio.file.Path.of("build/disposable-unopened-field-runtime-admission"),
                        FrontierWorldRuntimeDefinition.payloadCodecs()),
                10_000, new IllegalStateException("unregistered native admission fixture"));
        helper.runAtTickTime(1, () -> {
            var cellId = new ResourceFieldLayout.CellId(1);
            helper.assertTrue(rejects(() -> FrontierV3ResourceFieldGrowthProjector.projectCurrentOne(
                            helper.getLevel(), unregistered, SITE, cellId)),
                    "an ordinary GameTest level is not the physical Frontier dimension");
            helper.assertTrue(!FrontierV3ServerLifecycle.ownsRuntime(helper.getLevel(), unregistered),
                    "an unregistered runtime cannot borrow this GameTest server's canonical ownership");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void initialFieldWriterPersistsItsBoundedProjectionBeforeActivation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        level.setBlock(soil.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(soil.above(), Blocks.AIR.defaultBlockState(), 3);
        SubjectId siteId = new SubjectId("site:field-durable-writer-test");
        var layout = new ResourceFieldLayout(1, 2, List.of(cell(1, soil)), List.of());
        var site = new ResourceSite(siteId, new SubjectId("settlement:field-durable-writer-test"),
                new SubjectId("structure:field-durable-writer-test"), ResourceSiteKind.WHEAT_FIELD, layout);
        helper.runAtTickTime(1, () -> {
            FrontierV3ResourceFieldInitialWriter.reserve(level, site,
                    new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:field-durable-writer-test"));
            helper.assertTrue(persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldInitialization initial
                            && initial.cursor().nextWrite() == 0 && !initial.cursor().prepared()
                            && level.getBlockState(soil).is(Blocks.DIRT),
                    "reservation is durable before the first physical effect");
            finishInitialProjection(helper, site, () -> {
            helper.assertTrue(persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldInitialization complete
                            && complete.cursor().complete() && level.getBlockState(soil.above()).is(Blocks.WHEAT),
                    "last real crop write has a durable completed cursor");
            var target = ResourceFieldCycle.seeded(siteId, layout, 1);
            var witness = FrontierV3ResourceFieldWitness.claimed(siteId, 1, ResourceFieldPhysicalSurface.fromCycle(target));
            FrontierV3ResourceFieldInitialWriter.activate(level, site, target, witness);
            helper.assertTrue(persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldOwnership,
                    "only a complete physical field becomes a durably owned field");
            var activeLedger = FrontierV3ResourceSiteLedger.get(level);
            helper.assertTrue(FrontierV3ResourceSiteExecutor.blocksNativeCropGrowth(level, activeLedger, site, soil.above()),
                    "the cell-owned field vetoes vanilla crop growth without consulting a legacy stage claim");
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 1), 3);
            helper.assertTrue(FrontierV3ResourceSiteExecutor.restoreNativeGrowthPostcondition(
                            level, activeLedger, site, soil.above())
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 0,
                    "a forced native increment is restored only from its same-event exact cell predecessor");
            helper.assertTrue(FrontierV3ResourceSiteExecutor.blocksNativeCropGrowth(level, activeLedger, site, soil.above()),
                    "a later native attempt takes a new exact pre-event snapshot");
            level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 1), 3);
            helper.assertTrue(!FrontierV3ResourceSiteExecutor.restoreNativeGrowthPostcondition(
                            level, activeLedger, site, soil.above())
                            && level.getBlockState(soil).is(Blocks.DIRT),
                    "a changed supporting soil is not silently repaired by the growth veto");
            level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState(), 3);
            var grown = target.advanceGrowth(cell(1, soil).id());
            var accepted = new FrontierCanonicalState<>(new WorldId("frontier:field-durable-writer-test"),
                    new Revision(5), new SimInstant(5), grown);
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, accepted,
                            cell(1, soil).id()) == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 1
                            && persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldOwnership projected
                            && projected.witness().cell(cell(1, soil).id()).pending().isEmpty()
                            && projected.witness().cell(cell(1, soil).id()).committed().growthStage() == 1,
                    "one preaccepted canonical growth target reaches the real crop and durable cell claim");
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, accepted,
                            cell(1, soil).id()) == FrontierV3ResourceFieldGrowthProjector.Result.CURRENT,
                    "the same canonical growth target cannot be written again");
            var cellId = cell(1, soil).id();
            var secondGrowth = grown.advanceGrowth(cellId);
            var acceptedSecond = new FrontierCanonicalState<>(accepted.worldId(), new Revision(6),
                    new SimInstant(6), secondGrowth);
            var ledger = FrontierV3ResourceSiteLedger.get(level);
            var owner = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
            var secondTransition = ResourceFieldCellTransition.between(siteId, 1, 1, cellId,
                    ResourceFieldPhysicalSurface.Condition.of(grown.cell(cellId)),
                    ResourceFieldPhysicalSurface.Condition.of(secondGrowth.cell(cellId)));
            var beforeSecondGrowth = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, secondGrowth,
                    owner.witness(), cellId, "native:second-growth-before");
            ledger.replaceFieldClaim(owner, owner.withWitness(owner.witness().beginCanonicalProjection(
                    acceptedSecond, secondTransition, "projection:prepared-second", beforeSecondGrowth)));
            ledger.persist(level);
            helper.assertTrue(persistedField(level, siteId) instanceof FrontierV3ResourceSiteLedger.FieldOwnership beforeSecond
                            && beforeSecond.witness().cell(cellId).pending().orElseThrow().completedSteps() == 0
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 1,
                    "restart can find the accepted projection before any block effect");
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedSecond, cellId)
                            == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 2
                            && ((FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId))
                                    .witness().cell(cellId).pending().isEmpty(),
                    "a saved pre-effect projection resumes from its exact physical predecessor");
            var thirdGrowth = secondGrowth.advanceGrowth(cellId);
            var acceptedThird = new FrontierCanonicalState<>(accepted.worldId(), new Revision(7),
                    new SimInstant(7), thirdGrowth);
            owner = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
            var thirdTransition = ResourceFieldCellTransition.between(siteId, 1, 1, cellId,
                    ResourceFieldPhysicalSurface.Condition.of(secondGrowth.cell(cellId)),
                    ResourceFieldPhysicalSurface.Condition.of(thirdGrowth.cell(cellId)));
            var beforeThirdGrowth = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, thirdGrowth,
                    owner.witness(), cellId, "native:third-growth-before");
            ledger.replaceFieldClaim(owner, owner.withWitness(owner.witness().beginCanonicalProjection(
                    acceptedThird, thirdTransition, "projection:already-written-third", beforeThirdGrowth)));
            ledger.persist(level);
            var thirdPending = ((FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId))
                    .witness().cell(cellId).pending().orElseThrow();
            helper.assertTrue(FrontierV3FieldProjectionOperation.apply(level, siteId, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, layout.requireCell(cellId), thirdPending).complete(),
                    "third physical operation retains its native receipt before field acknowledgement");
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedThird, cellId)
                            == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED
                            && ((FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId))
                                    .witness().cell(cellId).pending().isEmpty(),
                    "a crash after the block effect confirms the observed later prefix without replaying work");
            var fifthGrowth = thirdGrowth.advanceGrowth(cellId).advanceGrowth(cellId);
            var acceptedFifth = new FrontierCanonicalState<>(accepted.worldId(), new Revision(9), new SimInstant(9), fifthGrowth);
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 4), 3);
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedFifth, cellId)
                            == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 5
                            && ((FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId))
                                    .witness().cell(cellId).committed().growthStage() == 5
                            && fifthGrowth.harvestedCount() == 0,
                    "external growth inside a lagging accepted biological target is inspected, then projected without yield");
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 6), 3);
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedFifth, cellId)
                            == FrontierV3ResourceFieldGrowthProjector.Result.PHYSICAL_CONFLICT,
                    "growth beyond canonical authority requires a world-change receipt, not projection adoption");
            level.setBlock(soil.above(), Blocks.AIR.defaultBlockState(), 3);
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedThird,
                            cell(1, soil).id()) == FrontierV3ResourceFieldGrowthProjector.Result.PHYSICAL_CONFLICT
                            && level.getBlockState(soil.above()).isAir(),
                    "a missing crop is a local observed loss, not permission to silently regrow it");
            // The live failure: the block and its physical claim agree at age five,
            // while canonical biology has already admitted harvest at age seven.
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 5), 3);
            var mature = fifthGrowth.advanceGrowth(cellId).advanceGrowth(cellId);
            var acceptedMature = new FrontierCanonicalState<>(accepted.worldId(), new Revision(11), new SimInstant(11), mature);
            owner = (FrontierV3ResourceSiteLedger.FieldOwnership) ledger.fieldClaim(siteId);
            var harvest = mature.physicalWorkTransition(cellId).orElseThrow();
            var lagging = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, mature, owner.witness(), cellId,
                    "native:lagging-harvest-predecessor");
            helper.assertTrue(lagging.disposition() == FrontierV3ResourceFieldObservation.Disposition.CURRENT
                            && !lagging.matchesWorkPredecessor(owner.witness(), harvest),
                    "physical CURRENT must not admit harvest before canonical maturity is projected");
            helper.assertTrue(FrontierV3ResourceFieldGrowthProjector.projectAccepted(level, site, acceptedMature, cellId)
                            == FrontierV3ResourceFieldGrowthProjector.Result.ADVANCED,
                    "the field owner projects the accepted maturity before any farmer effect");
            owner = (FrontierV3ResourceSiteLedger.FieldOwnership) persistedField(level, siteId);
            var ready = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, mature, owner.witness(), cellId,
                    "native:projected-harvest-predecessor");
            helper.assertTrue(ready.matchesWorkPredecessor(owner.witness(), harvest)
                            && level.getBlockState(soil.above()).getValue(CropBlock.AGE) == 7
                            && mature.harvestedCount() == 0 && owner.witness().cell(cellId).pending().isEmpty(),
                    "persisted projection admits the exact harvest predecessor without crediting yield");
            helper.succeed();
            });
        });
    }

    private static void finishInitialProjection(GameTestHelper helper, ResourceSite site, Runnable completed) {
        var ledger = FrontierV3ResourceSiteLedger.get(helper.getLevel());
        var owner = (FrontierV3ResourceSiteLedger.FieldInitialization) ledger.fieldClaim(site.id());
        if (owner.cursor().complete()) { completed.run(); return; }
        var result = FrontierV3ResourceFieldInitialWriter.writePreparedBatch(helper.getLevel(), site, writes -> true);
        if (result.status() == FrontierV3ResourceFieldInitialWriter.Status.FOREIGN
                || result.status() == FrontierV3ResourceFieldInitialWriter.Status.AMBIGUOUS)
            helper.fail("initial projection rejected its actual physical predecessor: " + result);
        helper.runAfterDelay(1, () -> finishInitialProjection(helper, site, completed));
    }

    private static FrontierV3ResourceSiteLedger.FieldClaim persistedField(ServerLevel level, SubjectId siteId) {
        return FrontierV3JournaledSavedData.readFile(FrontierV3ResourceSiteLedger.storageFile(level),
                FrontierV3PhysicalWorld.WORLD_ID.value(), level.dimension().location().toString(),
                FrontierV3ResourceSiteLedger::fixture, FrontierV3ResourceSiteLedger::load, level.registryAccess()).fieldClaim(siteId);
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void initialFieldPlanReadsRealNeutralSoilAndIrrigation(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos water = helper.absolutePos(new BlockPos(5, 8, 4));
        BlockPos firstSoil = helper.absolutePos(new BlockPos(4, 8, 4));
        BlockPos secondSoil = helper.absolutePos(new BlockPos(6, 8, 4));
        var layout = new ResourceFieldLayout(1, 3, List.of(cell(1, firstSoil), cell(2, secondSoil)),
                List.of(new BlockPosition(water.getX(), water.getY(), water.getZ())));
        var site = new ResourceSite(SITE, new SubjectId("settlement:field-observation-test"),
                new SubjectId("structure:field-observation-test"), ResourceSiteKind.WHEAT_FIELD, layout);
        for (BlockPos position : List.of(water, firstSoil, secondSoil))
            level.setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(water, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        level.setBlock(firstSoil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(secondSoil, Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(), 3);
        level.setBlock(firstSoil.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(secondSoil.above(), Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            helper.assertTrue(FrontierV3ResourceFieldInitialPlan.writeCount(site) == 5,
                    "one irrigation plus two soil/crop pairs is the complete plan");
            for (int index = 0; index < 5; index++)
                helper.assertTrue(FrontierV3ResourceFieldInitialPlan.observe(level, site, index).disposition()
                                == FrontierV3ResourceFieldInitialPlan.Disposition.BEFORE,
                        "every declared neutral field predecessor must be recognized at step " + index);
            level.setBlock(secondSoil.below(), Blocks.AIR.defaultBlockState(), 3);
            helper.assertTrue(FrontierV3ResourceFieldInitialPlan.observe(level, site, 3).disposition()
                            == FrontierV3ResourceFieldInitialPlan.Disposition.FOREIGN,
                    "a support block without terrain beneath it is not a valid initial field predecessor");
            level.setBlock(secondSoil.below(), Blocks.STONE.defaultBlockState(), 3);
            for (BlockPos soil : List.of(firstSoil, secondSoil)) {
                level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
                level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            }
            var target = ResourceFieldCycle.seeded(SITE, layout, 1);
            var witness = FrontierV3ResourceFieldWitness.claimed(SITE, 1, ResourceFieldPhysicalSurface.fromCycle(target));
            helper.assertTrue(rejectsState(() -> FrontierV3ResourceFieldInitialPlan.requireCompletePhysicalField(
                            level, site, target, witness)),
                    "a completed cursor cannot adopt a field whose declared irrigation is missing");
            level.setBlock(water, Blocks.WATER.defaultBlockState(), 3);
            FrontierV3ResourceFieldInitialPlan.requireCompletePhysicalField(level, site, target, witness);
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void initialFieldCursorRecoversMidWriteWithoutAdoptingForeignBlocks(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos firstSoil = helper.absolutePos(new BlockPos(4, 8, 4));
        BlockPos secondSoil = helper.absolutePos(new BlockPos(6, 8, 4));
        var first = cell(1, firstSoil);
        var second = cell(2, secondSoil);
        var layout = new ResourceFieldLayout(1, 3, List.of(first, second), List.of());
        var site = new ResourceSite(SITE, new SubjectId("settlement:field-observation-test"),
                new SubjectId("structure:field-observation-test"), ResourceSiteKind.WHEAT_FIELD, layout);
        for (BlockPos position : List.of(firstSoil, secondSoil)) {
            level.setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(position, Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(position.above(), Blocks.AIR.defaultBlockState(), 3);
        }
        helper.runAtTickTime(1, () -> {
            var ledger = FrontierV3ResourceSiteLedger.fixture();
            ledger.reserveFieldInitialization(site, new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId(
                    "intent:field-observation-initial"));
            for (int index = 0; index < 2; index++) {
                ledger.prepareFieldInitialization(site, FrontierV3ResourceFieldInitialPlan.observe(level, site, index));
                var observed = FrontierV3ResourceFieldInitialPlan.applyPrepared(level, site, ledger);
                helper.assertTrue(observed.disposition() == FrontierV3ResourceFieldInitialPlan.Disposition.APPLIED,
                        "the real block write must reach its exact declared postcondition");
                ledger.advanceFieldInitialization(site, observed);
            }
            ledger = FrontierV3ResourceSiteLedger.load(ledger.save(new CompoundTag(), null), null);
            var halfway = (FrontierV3ResourceSiteLedger.FieldInitialization) ledger.fieldClaim(SITE);
            helper.assertTrue(halfway.cursor().nextWrite() == 2,
                    "restart must retain the first soil/crop pair rather than replay it");
            var oldReview = FrontierV3ResourceFieldInitialPlan.observe(level, site, 1);
            var retained = ledger;
            helper.assertTrue(rejectsState(() -> retained.advanceFieldInitialization(site, oldReview)),
                    "a prior real block review cannot advance the next write cursor");

            level.setBlock(secondSoil, Blocks.FARMLAND.defaultBlockState(), 3);
            var preexisting = FrontierV3ResourceFieldInitialPlan.observe(level, site, 2);
            helper.assertTrue(preexisting.disposition() == FrontierV3ResourceFieldInitialPlan.Disposition.APPLIED
                            && rejectsState(() -> retained.prepareFieldInitialization(site, preexisting)),
                    "a target-looking block without our durable predecessor permission cannot be adopted");
            level.setBlock(secondSoil, Blocks.DIRT.defaultBlockState(), 3);
            retained.prepareFieldInitialization(site, FrontierV3ResourceFieldInitialPlan.observe(level, site, 2));
            var wrongSite = new ResourceSite(new SubjectId("site:field-observation-other"),
                    site.settlementId(), site.facilityId(), ResourceSiteKind.WHEAT_FIELD, layout);
            helper.assertTrue(rejectsState(() -> FrontierV3ResourceFieldInitialPlan.applyPrepared(level, wrongSite, retained)),
                    "an identical layout cannot borrow another site's write permission");
            level.setBlock(secondSoil, Blocks.FARMLAND.defaultBlockState(), 3);
            var unproven = FrontierV3ResourceFieldInitialPlan.applyPrepared(level, site, retained);
            helper.assertTrue(unproven.disposition() == FrontierV3ResourceFieldInitialPlan.Disposition.APPLIED
                            && !unproven.writtenThisCall()
                            && unproven.reconciledProjection(),
                    "a prepared replay-safe projection may reconcile its exact target without claiming who wrote it");
            var replayedProjection = FrontierV3ResourceSiteLedger.load(retained.save(new CompoundTag(), null), null);
            replayedProjection.advanceFieldInitialization(site, unproven);
            helper.assertTrue(((FrontierV3ResourceSiteLedger.FieldInitialization) replayedProjection.fieldClaim(SITE))
                            .cursor().nextWrite() == 3,
                    "a persisted prepared projection closes the split block-write/result-save window once");
            level.setBlock(secondSoil, Blocks.STONE.defaultBlockState(), 3);
            var blocked = FrontierV3ResourceFieldInitialPlan.observe(level, site, 2);
            helper.assertTrue(blocked.disposition() == FrontierV3ResourceFieldInitialPlan.Disposition.FOREIGN
                            && rejectsState(() -> retained.advanceFieldInitialization(site, blocked))
                            && level.getBlockState(secondSoil).is(Blocks.STONE),
                    "initial projection cannot overwrite or account for a foreign block");
            level.setBlock(secondSoil, Blocks.DIRT.defaultBlockState(), 3);
            for (int index = 2; index < FrontierV3ResourceFieldInitialPlan.writeCount(site); index++) {
                if (index > 2) ledger.prepareFieldInitialization(site, FrontierV3ResourceFieldInitialPlan.observe(level, site, index));
                ledger.advanceFieldInitialization(site, FrontierV3ResourceFieldInitialPlan.applyPrepared(level, site, ledger));
            }
            var target = ResourceFieldCycle.seeded(SITE, layout, 1);
            var witness = FrontierV3ResourceFieldWitness.claimed(SITE, 1, ResourceFieldPhysicalSurface.fromCycle(target));
            level.setBlock(secondSoil.above(), Blocks.AIR.defaultBlockState(), 3);
            var retainedLedger = ledger;
            helper.assertTrue(rejectsState(() -> retainedLedger.activateField(level, site, target, witness))
                            && ledger.fieldClaim(SITE) instanceof FrontierV3ResourceSiteLedger.FieldInitialization,
                    "the completed write cursor cannot activate a field with a missing real crop");
            level.setBlock(secondSoil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            ledger.activateField(level, site, target, witness);
            var recovered = FrontierV3ResourceSiteLedger.load(ledger.save(new CompoundTag(), null), null);
            helper.assertTrue(recovered.fieldClaim(SITE) instanceof FrontierV3ResourceSiteLedger.FieldOwnership owned
                            && owned.witness().matchesCycle(target)
                            && level.getBlockState(firstSoil).is(Blocks.FARMLAND)
                            && level.getBlockState(secondSoil.above()).is(Blocks.WHEAT),
                    "a complete observed cursor becomes one durable cell owner of the actual initial field");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void loadedCellIsTypedWithoutAdoptingForeignBlocksOrLoadingAnotherChunk(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        BlockPos crop = soil.above();
        level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 5), 3);
        helper.runAtTickTime(1, () -> {
            var cell = cell(1, soil);
            var observed = FrontierV3ResourceFieldObservation.read(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cell, "native:loaded-cell");
            helper.assertTrue(observed instanceof FrontierV3ResourceFieldObservation.Owned owned
                            && owned.condition().soil() == ResourceFieldCycle.Soil.FARMLAND
                            && owned.condition().crop() == ResourceFieldCycle.Crop.GROWING
                            && owned.condition().growthStage() == 5,
                    "loaded wheat must retain its exact growth stage without claiming yield");

            level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
            var missing = FrontierV3ResourceFieldObservation.read(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cell, "native:crop-removed");
            helper.assertTrue(missing instanceof FrontierV3ResourceFieldObservation.Owned owned
                            && owned.condition().crop() == ResourceFieldCycle.Crop.ABSENT,
                    "one missing crop is a local owned-state observation, not field destruction");

            level.setBlock(crop, Blocks.STONE.defaultBlockState(), 3);
            var foreign = FrontierV3ResourceFieldObservation.read(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cell, "native:foreign-crop");
            helper.assertTrue(foreign instanceof FrontierV3ResourceFieldObservation.Foreign incident
                            && incident.incident().observedCrop().getString("Name").equals("minecraft:stone")
                            && incident.incident().causationId().equals("native:foreign-crop"),
                    "a foreign block retains its exact NBT identity and cause, never an inferred owned crop");
            helper.assertTrue(level.getBlockState(crop).is(Blocks.STONE), "read-only inspection must not repair the foreign block");

            BlockPos far = soil.offset(512, 0, 512);
            helper.assertFalse(level.hasChunkAt(far), "the off-fixture cell must start unloaded");
            var unloaded = FrontierV3ResourceFieldObservation.read(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cell(2, far), "native:unloaded-cell");
            helper.assertTrue(unloaded == FrontierV3ResourceFieldObservation.Unloaded.INSTANCE
                            && !level.hasChunkAt(far),
                    "unloaded inspection must neither load nor classify the remote cell");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void onlyActualLoadedWorldStepsAdvanceTheDurableCellCursor(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        BlockPos crop = soil.above();
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var cycle = ResourceFieldCycle.seeded(SITE, layout, 1);
        var id = cell.id();
        var dirt = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.DIRT,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var bare = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var planted = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.GROWING, 0);
        level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            var pending = FrontierV3ResourceFieldWitness.claimed(SITE, 1, ResourceFieldPhysicalSurface.restore(
                    layout, Map.of(id, dirt))).begin(ResourceFieldCellTransition.between(SITE, 1, 1, id, dirt, planted),
                    "farmer:native:till-plant");
            helper.assertTrue(rejects(() -> FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD,
                            ResourceFieldCycle.seeded(SITE, layout, 2), pending, id, "native:stale-epoch")),
                    "same loaded blocks in another cycle cannot authorize the old physical witness");
            var before = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cycle, pending, id, "native:before-till");
            helper.assertTrue(before.disposition() == FrontierV3ResourceFieldObservation.Disposition.CURRENT
                            && rejects(() -> pending.confirm(id, before)),
                    "unchanged loaded world cannot advance a durable physical cursor");
            level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
            var observedSoil = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cycle, pending, id, "native:tilled");
            helper.assertTrue(observedSoil.disposition() == FrontierV3ResourceFieldObservation.Disposition.NEXT_STEP_APPLIED,
                    "actual tilling must be identified as the next physical step");
            var one = FrontierV3ResourceFieldWitness.read(pending.confirm(id, observedSoil).write());
            helper.assertTrue(one.cell(id).committed().equals(bare)
                            && one.cell(id).pending().orElseThrow().completedSteps() == 1
                            && rejects(() -> one.confirm(id, observedSoil)),
                    "restart retains the soil-only prefix and rejects the stale review");
            level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            var successorCycle = ResourceFieldCycle.seeded(SITE, layout, 2);
            var oldEpochReview = FrontierV3ResourceFieldObservation.observePendingPredecessor(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD,
                    successorCycle, one, id, "native:predecessor-effect");
            var oldEpochRecovered = FrontierV3ResourceFieldWitness.read(one.confirm(id, oldEpochReview).write());
            helper.assertTrue(oldEpochReview.disposition() == FrontierV3ResourceFieldObservation.Disposition.NEXT_STEP_APPLIED
                            && oldEpochRecovered.cell(id).pending().orElseThrow().completedSteps() == 2
                            && rejects(() -> FrontierV3ResourceFieldObservation.observePendingPredecessor(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD,
                                    successorCycle, FrontierV3ResourceFieldWitness.claimed(SITE, 1,
                                            ResourceFieldPhysicalSurface.restore(layout, Map.of(id, dirt))), id,
                                    "native:no-pending")),
                    "a later COLD epoch may inspect only the real retained predecessor effect, never adopt an unowned cell");
            var observedCrop = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cycle, one, id, "native:planted");
            var complete = FrontierV3ResourceFieldWitness.read(one.confirm(id, observedCrop).write());
            helper.assertTrue(complete.cell(id).committed().equals(planted)
                            && complete.cell(id).pending().orElseThrow().completedSteps() == 2
                            && rejects(() -> complete.begin(ResourceFieldCellTransition.between(SITE, 1, 1, id, dirt, planted),
                                    "farmer:native:replay")),
                    "the second actual block write retains its cause until canonical work is acknowledged");
            var allegedCanonical = new FrontierCanonicalState<>(new WorldId("frontier:field-test"),
                    new Revision(8), new SimInstant(8), cycle);
            var current = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cycle, complete, id, "native:work-not-projection");
            helper.assertTrue(rejects(() -> complete.acknowledgeCanonicalProjection(allegedCanonical, id,
                            "farmer:native:till-plant", current)),
                    "physical-first farmer work cannot be retired by a matching-looking canonical state");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void canonicalFirstGrowthProjectionRetiresOnlyAfterRealBlockAndSameWorld(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var seeded = ResourceFieldCycle.seeded(SITE, layout, 1);
        var target = seeded.advanceGrowth(cell.id());
        var accepted = new FrontierCanonicalState<>(new WorldId("frontier:field-growth-test"),
                new Revision(5), new SimInstant(5), target);
        level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
        helper.runAtTickTime(1, () -> {
            var transition = ResourceFieldCellTransition.between(SITE, 1, 1, cell.id(),
                    ResourceFieldPhysicalSurface.Condition.of(seeded.cell(cell.id())),
                    ResourceFieldPhysicalSurface.Condition.of(target.cell(cell.id())));
            var predecessor = FrontierV3ResourceFieldWitness.claimed(SITE, 1,
                    ResourceFieldPhysicalSurface.fromCycle(seeded));
            var physicalBefore = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, target, predecessor, cell.id(),
                    "native:growth-authorized-before");
            var fabricatedBefore = FrontierV3ResourceFieldObservation.compare(predecessor, layout, cell.id(),
                    physicalBefore.reading());
            helper.assertTrue(rejects(() -> predecessor.beginCanonicalProjection(accepted, transition,
                            "projection:growth-5", fabricatedBefore)),
                    "a caller-supplied lookalike condition is not a real loaded-world predecessor");
            var originalPending = FrontierV3ResourceFieldWitness.read(predecessor.beginCanonicalProjection(accepted, transition,
                    "projection:growth-5", physicalBefore).write());
            var added=cell(2,soil.east(2));var ground=Map.of(added.id(),ResourceFieldCycle.Soil.GRASS);
            var expanded=target.extended(layout.extend(List.of(added),3,ground),ground);
            var successorAccepted=new FrontierCanonicalState<>(accepted.worldId(),new Revision(6),new SimInstant(6),expanded);
            helper.assertTrue(originalPending.extensionReady(expanded),"disjoint new land must not block an already canonical projection");
            var pending=FrontierV3ResourceFieldWitness.read(originalPending.extendDeclaration(expanded).write());
            helper.assertTrue(pending.cell(cell.id()).pending().equals(originalPending.cell(cell.id()).pending())
                    && pending.layoutRevision()==2 && pending.cell(cell.id()).pending().orElseThrow().transition().layoutRevision()==1,
                    "extension retains the exact old cause and cursor; it never relabels a physical attempt");
            var unchanged = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, expanded, pending, cell.id(), "native:growth-before");
            helper.assertTrue(unchanged.disposition() == FrontierV3ResourceFieldObservation.Disposition.CURRENT
                            && rejects(() -> pending.acknowledgeCanonicalProjection(successorAccepted, cell.id(),
                                    "projection:growth-5", unchanged)),
                    "canonical authority alone cannot confirm an unwritten physical growth step");
            level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 1), 3);
            var afterWrite = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, expanded, pending, cell.id(), "native:growth-after");
            var complete = FrontierV3ResourceFieldWitness.read(pending.confirm(cell.id(), afterWrite).write());
            var current = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, expanded, complete, cell.id(), "native:growth-current");
            var foreignWorld = new FrontierCanonicalState<>(new WorldId("frontier:other"),
                    accepted.revision(), accepted.instant(), target);
            helper.assertTrue(rejects(() -> complete.acknowledgeCanonicalProjection(foreignWorld, cell.id(),
                            "projection:growth-5", current))
                            && rejects(() -> complete.acknowledgeCanonicalProjection(successorAccepted, cell.id(),
                                    "projection:other", current)),
                    "a foreign canonical world or cause cannot retire the retained physical projection");
            var acknowledged = FrontierV3ResourceFieldWitness.read(complete.acknowledgeCanonicalProjection(
                    successorAccepted, cell.id(), "projection:growth-5", current).write());
            helper.assertTrue(acknowledged.cell(cell.id()).pending().isEmpty()
                            && acknowledged.cell(cell.id()).committed().equals(transition.after()),
                    "same accepted canonical target and actual loaded block retire only this projection cause");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void restartAfterBothPhysicalWritesCanConfirmTheExactLaterPrefix(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 8, 4));
        BlockPos crop = soil.above();
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var cycle = ResourceFieldCycle.seeded(SITE, layout, 1);
        var dirt = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.DIRT,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var planted = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.GROWING, 0);
        level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            var persistedBeforeEffect = FrontierV3ResourceFieldWitness.read(FrontierV3ResourceFieldWitness.claimed(SITE, 1,
                    ResourceFieldPhysicalSurface.restore(layout, Map.of(cell.id(), dirt)))
                    .begin(ResourceFieldCellTransition.between(SITE, 1, 1, cell.id(), dirt, planted),
                            "farmer:native:crash-after-both-writes").write());
            level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
            level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            var observed = FrontierV3ResourceFieldObservation.observe(level, io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, cycle, persistedBeforeEffect, cell.id(),
                    "native:crash-recovery");
            helper.assertTrue(observed.disposition() == FrontierV3ResourceFieldObservation.Disposition.LATER_STEP_APPLIED
                            && observed.completedSteps() == 2,
                    "the exact naturally loaded terminal block state must identify the later committed prefix");
            var recovered = FrontierV3ResourceFieldWitness.read(persistedBeforeEffect.confirm(cell.id(), observed).write());
            helper.assertTrue(recovered.cell(cell.id()).committed().equals(planted)
                            && recovered.cell(cell.id()).pending().orElseThrow().completedSteps() == 2
                            && rejects(() -> recovered.confirm(cell.id(), observed)),
                    "the crash bridge retains a completed physical cause without replaying the same observation");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void repeatedExternalCellWritesRetainLatestVersionWithoutReplayingEffects(GameTestHelper helper) {
        var level = helper.getLevel();
        var soil = helper.absolutePos(new BlockPos(4, 8, 4));
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var cycle = ResourceFieldCycle.seeded(SITE, layout, 1);
        level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(soil.above(), Blocks.WHEAT.defaultBlockState(), 3);
        var hold = new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldForeignChangeHeld(
                SITE, 1, layout.revision(), cell.id(), cycle.cell(cell.id()), "world:native-chained-support");
        var before = new FrontierV3ResourceFieldForeignChangeWitness(hold,
                ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell.id())), java.util.Optional.empty());
        helper.runAtTickTime(1, () -> {
            level.setBlock(soil, Blocks.AIR.defaultBlockState(), 3);
            var firstBlocks = new FrontierV3ResourceFieldForeignChangeWitness.Blocks(
                    net.minecraft.nbt.NbtUtils.writeBlockState(level.getBlockState(soil)),
                    net.minecraft.nbt.NbtUtils.writeBlockState(level.getBlockState(soil.above())));
            var first = FrontierV3ResourceFieldForeignChangeWitness.read(before.observe(firstBlocks).write());
            level.setBlock(soil, Blocks.STONE.defaultBlockState(), 3);
            var secondBlocks = new FrontierV3ResourceFieldForeignChangeWitness.Blocks(
                    net.minecraft.nbt.NbtUtils.writeBlockState(level.getBlockState(soil)),
                    net.minecraft.nbt.NbtUtils.writeBlockState(level.getBlockState(soil.above())));
            var decision = io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.review(
                    first.observed(), secondBlocks, false,
                    io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Semantics.EXTERNAL_OBSERVATION);
            helper.assertTrue(decision == io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Resolution.SUPERSEDE_CAPTURE,
                    "a later actual support write must supersede an uncommitted capture instead of leaving an eternal hold");
            var recovered = FrontierV3ResourceFieldForeignChangeWitness.read(first.observe(secondBlocks).write());
            helper.assertTrue(recovered.observationVersion() == 2 && recovered.observed().orElseThrow().equals(secondBlocks)
                            && recovered.hold().equals(hold) && level.getBlockState(soil).is(Blocks.STONE),
                    "recovery retains the latest exact blocks, original cause and version without writing a replacement");
            helper.assertTrue(io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.review(
                    first.observed(), secondBlocks, true,
                    io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Semantics.EXTERNAL_OBSERVATION)
                    == io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Resolution.FINISH_THEN_OBSERVE_SUCCESSOR,
                    "accepted history closes before a successor; it cannot be silently replaced");
            helper.assertTrue(io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.review(
                    first.observed(), secondBlocks, true,
                    io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Semantics.NON_REPLAYABLE_EFFECT)
                    == io.farfrontier.palemirror.frontier.v3.model.CellMutationProtocol.Resolution.EFFECT_AMBIGUOUS,
                    "resource/work effects must retain ambiguity, never replay the observation protocol");
            helper.succeed();
        });
    }

    private static boolean rejects(Runnable operation) {
        try { operation.run(); return false; }
        catch (IllegalArgumentException expected) { return true; }
    }

    private static boolean rejectsState(Runnable operation) {
        try { operation.run(); return false; }
        catch (IllegalStateException expected) { return true; }
    }

    private static ResourceFieldLayout.Cell cell(long id, BlockPos soil) {
        var support = SurfaceAnchor.at(soil.getX(), soil.getY(), soil.getZ());
        BlockPosition crop = support.support().offset(0, 1, 0);
        return new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(id), crop, support, support);
    }
}

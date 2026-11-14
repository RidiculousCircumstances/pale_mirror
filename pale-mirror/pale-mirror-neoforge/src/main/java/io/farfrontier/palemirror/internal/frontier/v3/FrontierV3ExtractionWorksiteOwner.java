package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;

/** Finite-source policy behind the common worksite projection SPI. */
final class FrontierV3ExtractionWorksiteOwner implements FrontierV3WorksiteProjectionOwner {
    @Override public InitialPlacement initialPlacement() { return InitialPlacement.KNOWN_HOST; }
    private final ExtractionWorksiteView currentView = new ExtractionWorksiteView();
    @Override public Map<Region, List<WorksiteBlock>> currentRegions(FrontierWorldState state) {
        return currentView.current(state);
    }
    @Override public Optional<WorksiteBlock> point(FrontierWorldState state, BlockPosition position) {
        WorksiteBlock found = null;
        var index = geometry(state);
        for (var owner : index.worksiteOwners(new ExtractionGeometryIndex.Chunk(position.x() >> 4, position.z() >> 4))) {
            var deposit = state.extractionSites().deposits().get(owner);
            var declared = ExtractionWorksiteBlocks.declaredAt(deposit, position);
            if (declared.isEmpty()) continue;
            if (found != null) throw new IllegalStateException("overlapping worksite declarations");
            found = ExtractionWorksiteBlocks.current(deposit, declared.orElseThrow());
        }
        return Optional.ofNullable(found);
    }
    private FrontierBootstrap bootstrap;
    private List<WorksiteBlock> declarations = List.of();
    private ExtractionGeometryIndex geometry;
    private ExtractionGeometryIndex declarationGeometry;
    private Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ExtractionDeposit> geometryDeposits;
    private static final class DeparturePass {
        final ExtractionGeometryIndex geometry;
        final List<ExtractionRegion> obligations;
        final FrontierV3CooperativeStageCursor cursor = new FrontierV3CooperativeStageCursor();
        DeparturePass(ExtractionGeometryIndex geometry, List<ExtractionRegion> obligations) { this.geometry = geometry; this.obligations = obligations; }
    }
    private final Map<ServerLevel, DeparturePass> departurePasses = new WeakHashMap<>();
    private ExtractionGeometryIndex geometry(FrontierWorldState state) {
        var deposits = state.extractionSites().deposits();
        if (geometry != null && geometryDeposits == deposits) return geometry;
        var declared = ExtractionGeometryIndex.declarations(state.extractionSites());
        if (geometry == null || !geometry.matches(declared)) geometry = new ExtractionGeometryIndex(declared);
        geometryDeposits = deposits;
        return geometry;
    }
    private final FrontierV3WorksiteCustodyIndex<ExtractionRegion> custody = new FrontierV3WorksiteCustodyIndex<>();
    private FrontierV3WorksiteCustodyIndex.Selection<ExtractionRegion> custody(FrontierWorldState state) {
        var declared = geometry(state);
        return custody.update(declared, declared::regions, ExtractionRegion::scopeId, state.replicaCustody().custodyByScope());
    }
    @Override public CellMutationKey.OwnerFamily family() { return CellMutationKey.OwnerFamily.EXTRACTIVE_SITE; }

    @Override public List<WorksiteBlock> declarations(FrontierWorldState state) {
        var currentGeometry = geometry(state);
        if (bootstrap != state.bootstrap() || declarationGeometry != currentGeometry) {
            bootstrap = state.bootstrap();
            declarationGeometry = currentGeometry;
            declarations = state.extractionSites().deposits().values().stream().sorted(Comparator.comparing(value -> value.site().id()))
                    .flatMap(deposit -> ExtractionWorksiteBlocks.declared(deposit).stream()).toList();
        }
        return declarations;
    }
    @Override public WorksiteBlock current(FrontierWorldState state, WorksiteBlock declaration) {
        return ExtractionWorksiteBlocks.current(state.extractionSites().deposits().get(declaration.key().owner()), declaration);
    }
    @Override public Optional<WorksiteBlock> initialSource(ServerLevel level, FrontierWorldState state, WorksiteBlock current) {
        var site=state.extractionSites().deposits().get(current.key().owner()).site();
        if(site.origin() instanceof io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin.Surveyed source) {
            var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();
            if(level.getSeed()!=state.bootstrap().seed() || source.producer()!=survey.producer()
                    || !source.worldId().equals(state.bootstrap().worldId()) || !source.terrainSha256().equals(survey.data().sha256()))
                throw new IllegalArgumentException("native worksite source lost its exact generated world");
            return survey.cellAt(current.position()).flatMap(cell->cell.observedState()).flatMap(block->
                    initialGeology(state,current,new BlockExtraction.Block(block.kind(),block.properties())));
        }
        var position = FrontierV3WorksiteProjection.position(current);
        var baseline = io.farfrontier.palemirror.internal.world.GeneratedGeology.loaded(level, position).orElse(null);
        if (baseline == null || !baseline.blocks().containsKey(position)) return Optional.empty();
        FrontierV3GenerationConfiguration.require(state.bootstrap(), baseline.seed(), baseline.configuration());
        return initialGeology(state, current, FrontierV3MinecraftBlockExtraction.describe(baseline.blocks().get(position)));
    }
    @Override public Optional<WorksiteBlock> initialGeology(FrontierWorldState state, WorksiteBlock current,
            BlockExtraction.Block generated) {
        var layout = state.extractionSites().deposits().get(current.key().owner()).site().layout();
        BlockExtraction.Block initial = switch (current.key().role()) {
            case RESOURCE -> layout.require(current.key().cell()).definition().before();
            case NATURAL_TERRAIN -> layout.terrainSupports().get(current.position());
            case INFRASTRUCTURE, CONTAINER_SOCKET -> null;
        };
        return generated.equals(initial) ? Optional.of(new WorksiteBlock(current.key(), current.position(), 1, initial)) : Optional.empty();
    }
    @Override public Optional<WorksiteBlockTransition> reclassification(FrontierWorldState state,
            WorksiteBlock predecessor, WorksiteBlock successor) {
        return ExtractionWorksiteBlocks.reclassification(
                state.extractionSites().deposits().get(successor.key().owner()), predecessor, successor);
    }
    @Override public Optional<FrontierV3WorksiteBlockWitness> committedEffect(FrontierWorldState state, FrontierV3WorksiteBlockWitness witness) {
        if (witness.phase() != FrontierV3WorksiteBlockWitness.Phase.EFFECT_BLOCK_APPLIED
                && witness.phase() != FrontierV3WorksiteBlockWitness.Phase.EFFECT_COMMITTED
                || witness.declaration().key().role() != WorksiteBlock.Role.RESOURCE) return Optional.empty();
        var key = witness.declaration().key(); var cell = state.extractionSites().deposits().get(key.owner()).cells().get(key.cell());
        if (!cell.extractionOperation().equals(witness.effectOperation())) return Optional.empty();
        return Optional.of(new FrontierV3WorksiteBlockWitness(current(state, witness.declaration()), witness.before(),
                FrontierV3WorksiteBlockWitness.Phase.EFFECT_COMMITTED, witness.effectOperation(), witness.externalSuccessor()));
    }
    @Override public boolean effectResumption(FrontierWorldState state, WorksiteBlock cell, FrontierV3WorksiteBlockWitness witness,
            BlockExtraction.Block actual) {
        if (witness.phase() != FrontierV3WorksiteBlockWitness.Phase.EFFECT_BLOCK_APPLIED) return false;
        return state.extractionSites().work().values().stream().flatMap(job -> job.pending().stream())
                .filter(ExtractionPhysicalStep.BlockWork.class::isInstance).map(ExtractionPhysicalStep.BlockWork.class::cast)
                .anyMatch(step -> witness.effectOperation().equals(Optional.of(step.extraction().operationId()))
                        && step.extraction().target().equals(cell.position())
                        && actual.equals(witness.externalSuccessor().orElse(step.extraction().definition().after())));
    }

}

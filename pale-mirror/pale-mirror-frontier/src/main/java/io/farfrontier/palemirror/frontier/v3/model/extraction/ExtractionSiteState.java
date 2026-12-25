package io.farfrontier.palemirror.frontier.v3.model.extraction;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.geology.*;
import java.util.*;

/** Finite deposit owner, distinct from renewable crop biology and the inventory ledger. */
public record ExtractionSiteState(Map<SubjectId, ExtractionDeposit> deposits, Map<SubjectId, ExtractionWork> work, long nextWorkOrdinal,
        io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockExclusions geologicalExclusions,
        MineralGeology geology, GeologicalKnowledge knowledge) {
    private static final io.farfrontier.palemirror.frontier.v3.model.ImmutableInputView<Map<SubjectId, ExtractionDeposit>> DEPOSIT_IMAGE =
            new io.farfrontier.palemirror.frontier.v3.model.ImmutableInputView<>();
    private static final io.farfrontier.palemirror.frontier.v3.model.ImmutableGroupView<SubjectId, ExtractionDeposit, SubjectId> LOCAL_DEPOSITS =
            new io.farfrontier.palemirror.frontier.v3.model.ImmutableGroupView<>();
    /** Read-only local worksite declarations; no planner or worker allocation. */
    public List<ExtractionDeposit> depositsIn(SubjectId home) {
        var image = DEPOSIT_IMAGE.get(List.of(deposits), () -> io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.copyOf(deposits));
        return LOCAL_DEPOSITS.unorderedRows(ExtractionSiteState.class, image, deposit -> Set.of(deposit.site().settlementId()), home);
    }
    public static final int MAX_WORK = io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_EXTRACTION_WORK;
    public ExtractionSiteState(Map<SubjectId, ExtractionDeposit> deposits) { this(deposits, Map.of(), 1); }
    public ExtractionSiteState(Map<SubjectId, ExtractionDeposit> deposits, Map<SubjectId, ExtractionWork> work, long nextWorkOrdinal) {
        this(deposits, work, nextWorkOrdinal, io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockExclusions.empty());
    }
    public ExtractionSiteState(Map<SubjectId, ExtractionDeposit> deposits, Map<SubjectId, ExtractionWork> work, long nextWorkOrdinal,
            io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockExclusions exclusions) {
        this(deposits, work, nextWorkOrdinal, exclusions, MineralGeology.empty(), GeologicalKnowledge.empty());
    }
    public ExtractionSiteState {
        Objects.requireNonNull(geologicalExclusions);
        Objects.requireNonNull(geology); Objects.requireNonNull(knowledge); knowledge.validate(geology);
        deposits = Map.copyOf(deposits); work = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.copyOf(work);
        if (deposits.size() > io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_EXTRACTION_SITES || deposits.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().site().id())))
            throw new IllegalArgumentException("invalid extraction site register");
        if (nextWorkOrdinal < 1 || work.size() > MAX_WORK || work.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().id())))
            throw new IllegalArgumentException("invalid bounded extraction work register");
        for (var deposit : deposits.values()) for (var id : deposit.site().mineralDeposits()) {
            var mineral = geology.deposits().get(id);
            if (mineral == null || !knowledge.knows(deposit.site().settlementId(), mineral))
                throw new IllegalArgumentException("worksite requires explicit current knowledge of its declared deposits");
        }
        ExtractionGeometryIndex.forDeposits(deposits); // Exact immutable declarations own the source-uniqueness proof.
        var actors = new HashSet<SubjectId>(); var tools = new HashSet<SubjectId>();
        var targets = new HashSet<io.farfrontier.palemirror.frontier.v3.model.CellMutationKey>();
        for (var job : work.values()) {
            var deposit = deposits.get(job.siteId());
            if (deposit == null || !job.toolSource().settlementId().equals(deposit.site().settlementId())
                    || !job.storageTarget().settlementId().equals(deposit.site().settlementId()))
                throw new IllegalArgumentException("extraction work lost its declared site/tool-return relationship");
            if (job.terminal()) continue;
            if (!actors.add(job.execution().actorId()) || !tools.add(job.toolId())
                    || job.target().filter(target -> !targets.add(target.key())).isPresent())
                throw new IllegalArgumentException("competing extraction worker, tool or source reservation");
            job.target().ifPresent(target -> {
                var cell = deposit.cells().get(target.key().cell());
                if (cell == null || cell.revision() != target.revision() || cell.disposition() != ExtractionDeposit.Disposition.PRESENT
                        || !deposit.development().openedCells().contains(target.key().cell()))
                    throw new IllegalArgumentException("extraction work has a stale source generation");
                var outputs = deposit.site().layout().require(target.key().cell()).definition().coldOutput();
                if (outputs.size() != 1 || !outputs.getFirst().itemKind().equals(job.outputKind()))
                    throw new IllegalArgumentException("extraction target differs from its current resource part");
                if (job.pending().orElse(null) instanceof ExtractionPhysicalStep.BlockWork step
                        && (!step.extraction().target().equals(deposit.site().layout().require(target.key().cell()).source())
                            || !step.extraction().definition().equals(deposit.site().layout().require(target.key().cell()).definition())))
                    throw new IllegalArgumentException("extraction effect has a foreign block target or rule");
            });
        }
    }
    public static ExtractionSiteState empty() { return new ExtractionSiteState(Map.of()); }
    public void validate(io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap bootstrap) {
        io.farfrontier.palemirror.frontier.v3.model.ExtractionTerrainFacts.validateExclusions(bootstrap, geologicalExclusions,
                position -> deposits.values().stream().map(deposit -> deposit.site().layout()).anyMatch(layout ->
                        layout.cellsByPosition().containsKey(position) || layout.terrainSupports().containsKey(position)));
        var homes = bootstrap.settlements().stream().map(io.farfrontier.palemirror.frontier.v3.model.Settlement::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!homes.containsAll(knowledge.surveys().keySet())) throw new IllegalArgumentException("geological survey has a foreign settlement");
        for (var mineral : geology.deposits().values()) for (var section : mineral.sections())
            if (!bootstrap.bounds().contains(section.volume().min()) || !bootstrap.bounds().contains(section.volume().max()))
                throw new IllegalArgumentException("mineral declaration lies outside world bounds");
        for (var deposit : deposits.values()) {
            var site = deposit.site();
            if (!homes.contains(site.settlementId()))
                throw new IllegalArgumentException("extraction site lost declared land ownership: " + site.id());
            ExtractionLandValidation.require(site.layout(), bootstrap.bounds());
            switch(site.origin()) {
                case ExtractionOrigin.Authored ignored -> {
                    if (bootstrap.ruleset().extraction().nativeSources().isPresent())
                        throw new IllegalArgumentException("native mineral profile cannot admit an authored source");
                }
                case ExtractionOrigin.Surveyed nativeSource -> {
                    var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow();
                    var survey = bootstrap.terrain().surveyedTerrain().orElseThrow();
                    var sampled = nativeSource.sampledBlock().or(() -> survey.cellAt(nativeSource.target().source()).flatMap(cell -> cell.observedState())
                            .map(block -> new BlockExtraction.Block(block.kind(), block.properties())));
                    if (nativeSource.producer() != survey.producer() || !nativeSource.worldId().equals(bootstrap.worldId())
                            || nativeSource.sampledBlock().isEmpty() && !nativeSource.terrainSha256().equals(survey.data().sha256())
                            || !site.mineralDeposits().isEmpty() || site.layout().storageSocket().isPresent()
                            || !site.layout().entrance().equals(nativeSource.target().entrance())
                            || site.layout().cells().stream().noneMatch(cell -> cell.source().equals(nativeSource.target().source())
                                && cell.definition().id().equals(nativeSource.target().materialId()))
                            || sampled.filter(block -> policy.materials().stream().anyMatch(material ->
                                    material.id().equals(nativeSource.target().materialId()) && material.before().equals(block))).isEmpty())
                        throw new IllegalArgumentException("native mine lost its exact source declaration");
                }
            }
        }
        if (!bootstrap.ruleset().extraction().enabled() && !deposits.isEmpty())
            throw new IllegalArgumentException("extraction sites require declared content rules");
    }
    public ExtractionSiteState declare(ExtractionDeposit deposit) {
        if (deposits.containsKey(deposit.site().id()) || !(deposit.site().origin() instanceof ExtractionOrigin.Surveyed))
            throw new IllegalArgumentException("native declaration needs a new exact source identity");
        var next = new LinkedHashMap<>(deposits); next.put(deposit.site().id(),deposit);
        return new ExtractionSiteState(next,work,nextWorkOrdinal,geologicalExclusions,geology,knowledge);
    }
    public ExtractionSiteState replace(ExtractionDeposit deposit) {
        if (!deposits.containsKey(deposit.site().id()) || !deposits.get(deposit.site().id()).site().equals(deposit.site()))
            throw new IllegalArgumentException("depletion update cannot change site declaration");
        var next = new LinkedHashMap<>(deposits); next.put(deposit.site().id(), deposit);
        return new ExtractionSiteState(next, work, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    /** The declaration owner alone admits an append-only plan; depletion replacement cannot do so. */
    public ExtractionSiteState extend(ExtractionDeposit expected, ExtractionDeposit successor) {
        if (!Objects.equals(deposits.get(expected.site().id()), expected)
                || !successor.site().id().equals(expected.site().id())
                || !successor.site().settlementId().equals(expected.site().settlementId())
                || !successor.site().mineralDeposits().equals(expected.site().mineralDeposits())
                || !successor.site().origin().equals(expected.site().origin())
                || !successor.cells().entrySet().containsAll(expected.cells().entrySet())
                || !successor.geometry().equals(expected.geometry()))
            throw new IllegalArgumentException("stale or destructive declaration extension");
        successor.site().layout().requireExtensionOf(expected.site().layout());
        var next = new LinkedHashMap<>(deposits); next.put(successor.site().id(), successor);
        return new ExtractionSiteState(next, work, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    public Set<Long> reservedCells(SubjectId site) {
        return work.values().stream().filter(job -> job.siteId().equals(site) && !job.terminal())
                .flatMap(job -> job.target().stream()).map(target -> target.key().cell()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public ExtractionSiteState admit(ExtractionWork job, long expectedOrdinal) {
        if (nextWorkOrdinal != expectedOrdinal || work.containsKey(job.id()) || job.phase() != ExtractionWork.Phase.TAKE_TOOL
                || job.revision() != 1 || job.pending().isPresent() || job.labour().isPresent())
            throw new IllegalArgumentException("extraction admission is stale or not a fresh declared job");
        var next = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withEntry(work, job.id(), job);
        return new ExtractionSiteState(deposits, next, Math.addExact(nextWorkOrdinal, 1), geologicalExclusions, geology, knowledge);
    }
    public ExtractionSiteState replaceWork(ExtractionWork expected, ExtractionWork next) {
        requireReplacement(expected, next);
        var jobs = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withEntry(work, next.id(), next);
        return new ExtractionSiteState(deposits, jobs, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    /** A named atomic boundary releases the old source claim and acquires the accepted new one. */
    public ExtractionSiteState relocateWork(ExtractionWork expected, ExtractionWork next) {
        if (!Objects.equals(work.get(expected.id()), expected)
                || !expected.relocate(next.target().orElseThrow(), next.outputKind(), next.storageTarget()).equals(next)
                || !deposits.get(expected.siteId()).site().settlementId().equals(deposits.get(next.siteId()).site().settlementId()))
            throw new IllegalArgumentException("mining relocation changed retained authority or settlement");
        var jobs = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withEntry(work, next.id(), next);
        return new ExtractionSiteState(deposits, jobs, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    private void requireReplacement(ExtractionWork expected, ExtractionWork next) {
        if (!Objects.equals(work.get(expected.id()), expected) || !expected.id().equals(next.id())
                || !expected.siteId().equals(next.siteId()) || !expected.toolId().equals(next.toolId())
                || !expected.execution().actorId().equals(next.execution().actorId())
                || !expected.toolReturnSlot().equals(next.toolReturnSlot()) || !expected.toolSource().equals(next.toolSource())
                || !expected.outputKind().equals(next.outputKind()) && !(expected.phase() == ExtractionWork.Phase.SELECT_SOURCE
                    && next.phase() == ExtractionWork.Phase.EXTRACT
                    && expected.selectSource(next.target().orElseThrow(), next.outputKind()).equals(next))
                || !sameResourcePart(expected, next))
            throw new IllegalArgumentException("extraction continuation has a stale or changed retained relationship");
    }
    private static boolean sameResourcePart(ExtractionWork expected, ExtractionWork next) {
        if (expected.phase() == ExtractionWork.Phase.STORE && expected.delivered().equals(next)) return true;
        return expected.batch() == next.batch() && expected.carriedAccountId().equals(next.carriedAccountId())
                && expected.outputLotId().equals(next.outputLotId());
    }
    /** Depletion and the next source declaration settle atomically; no stale intermediate target is published. */
    public ExtractionSiteState settle(ExtractionWork expected, ExtractionWork next, ExtractionDeposit deposit) {
        requireReplacement(expected, next);
        if (!Objects.equals(work.get(expected.id()), expected) || !expected.siteId().equals(deposit.site().id())
                || !deposits.get(deposit.site().id()).site().equals(deposit.site()))
            throw new IllegalArgumentException("extraction settlement lost its current worker/site");
        var sites = new LinkedHashMap<>(deposits); sites.put(deposit.site().id(), deposit);
        var jobs = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withEntry(work, expected.id(), next);
        return new ExtractionSiteState(sites, jobs, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    public ExtractionSiteState retire(SubjectId id, long revision) {
        var job = work.get(id);
        if (job == null || !job.terminal() || job.revision() != revision || job.pending().isPresent())
            throw new IllegalArgumentException("extraction retirement lost its exact terminal obligation");
        var next = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withoutEntry(work, id);
        return new ExtractionSiteState(deposits, next, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    /** Death owner has discharged resources; this does not claim a completed delivery. */
    public ExtractionSiteState releaseDeadWork(ExtractionWork expected) {
        if (!Objects.equals(work.get(expected.id()), expected) || expected.pending().isPresent())
            throw new IllegalArgumentException("dead-work release lost its exact settled predecessor");
        var next = io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withoutEntry(work, expected.id());
        return new ExtractionSiteState(deposits, next, nextWorkOrdinal, geologicalExclusions, geology, knowledge);
    }
    public ExtractionSiteState invalidateGeology(io.farfrontier.palemirror.frontier.v3.model.BlockPosition position) {
        return invalidateGeology(java.util.List.of(position));
    }
    public ExtractionSiteState invalidateGeology(java.util.Collection<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> positions) {
        var next = geologicalExclusions.invalidate(positions);
        return next == geologicalExclusions ? this : new ExtractionSiteState(deposits, work, nextWorkOrdinal, next, geology, knowledge);
    }
}

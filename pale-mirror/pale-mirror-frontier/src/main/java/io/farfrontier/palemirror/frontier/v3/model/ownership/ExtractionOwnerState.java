package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Home-owned finite surveyed cuts. This is the only mining depletion writer;
 * land grants, equipment, bodies and cargo keep their independent owners. */
public record ExtractionOwnerState(CanonicalOwnerId owner, long revision, Map<SubjectId, Source> sources,
        Optional<Pending> pending, long nextReviewTick, long workSequence, Map<SubjectId, MiningJob> jobs) {
    public static final int MAX_SOURCES = 128, MAX_WORKERS = 8;
    public record Source(ExtractionDeposit deposit, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas,
            Set<SiteUseState.Grant> grants, Optional<MiningSurface> surface) {
        public Source {
            Objects.requireNonNull(deposit); Objects.requireNonNull(operation); areas = Map.copyOf(areas); grants = Set.copyOf(grants); Objects.requireNonNull(surface);
            requireLand(deposit.site(), operation, areas);
            var admittedAreas = areas;
            if (!grants.stream().map(SiteUseState.Grant::area).collect(java.util.stream.Collectors.toSet()).equals(areas.keySet())
                    || grants.stream().anyMatch(value -> value.kind() != SiteUseState.Kind.EXTRACTION || !value.holder().equals(deposit.site().settlementId())
                        || !admittedAreas.get(value.area()).knownBy().contains(value.holder()))) throw new IllegalArgumentException("mine lost its admitted land grants");
            surface.ifPresent(value -> value.require(deposit));
        }
        public Source changed(ExtractionDeposit next, MiningSurface image) {
            if (!deposit.site().equals(next.site()) || !deposit.development().equals(next.development())) throw new IllegalArgumentException("mine source declaration was replaced");
            for (var entry : deposit.cells().entrySet()) {
                var before = entry.getValue(); var after = next.cells().get(entry.getKey());
                if (after.revision() < before.revision() || before.disposition() != ExtractionDeposit.Disposition.PRESENT && after.disposition() == ExtractionDeposit.Disposition.PRESENT
                        || !before.extractionOperation().equals(after.extractionOperation()) && before.disposition() != ExtractionDeposit.Disposition.PRESENT)
                    throw new IllegalArgumentException("mine source depletion cannot be reset or converted to output");
            }
            return new Source(next, operation, areas, grants, Optional.of(image));
        }
    }
    public record Pending(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas, Optional<Source> predecessor,
            Optional<String> development) {
        public Pending(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas, Optional<Source> predecessor) {
            this(site, operation, areas, predecessor, Optional.empty());
        }
        public Pending(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas) { this(site, operation, areas, Optional.empty()); }
        public Pending {
            areas = Map.copyOf(areas); requireLand(site, operation, areas); Objects.requireNonNull(predecessor); Objects.requireNonNull(development);
            if (development.filter(id -> id.isBlank() || id.length() > 1024).isPresent()) throw new IllegalArgumentException("invalid selected development identity");
            var retainedAreas = areas;
            predecessor.ifPresent(before -> {
                var prior = before.deposit().site(); site.layout().requireExtensionOf(prior.layout());
                if (!site.id().equals(prior.id()) || !site.settlementId().equals(prior.settlementId()) || !site.origin().equals(prior.origin())
                        || !site.mineralDeposits().equals(prior.mineralDeposits()) || !before.operation().equals(operation)
                        || !retainedAreas.entrySet().containsAll(before.areas().entrySet()) || site.layout().cells().size() <= prior.layout().cells().size())
                    throw new IllegalArgumentException("mining extension replaced an admitted source or operating right");
            });
        }
        public Pending withDevelopment(String selected) { return new Pending(site, operation, areas, predecessor, Optional.of(selected)); }
        public LandUseOwnerState.Admit request() { return new LandUseOwnerState.Admit(site.settlementId(), Map.of(operation, areas.keySet())); }
    }
    private static void requireLand(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas) {
        if (!(site.origin() instanceof ExtractionOrigin.Surveyed) || operation.kind() != SiteUseState.Kind.EXTRACTION || !operation.id().equals(site.id())
                || areas.isEmpty() || areas.size() > SiteUseState.MAX_AREAS
                || areas.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().id()) || entry.getValue().kind() != SiteUseState.Kind.EXTRACTION
                    || !entry.getValue().knownBy().contains(site.settlementId()))) throw new IllegalArgumentException("mine requires an exact surveyed source and land declaration");
        for (var point : MiningSurface.footprint(site.layout())) if (areas.values().stream().noneMatch(area -> area.extent().contains(point)))
            throw new IllegalArgumentException("mine source or standing clearance crosses its admitted territory");
    }
    public ExtractionOwnerState {
        Objects.requireNonNull(owner); sources = ImmutableLookupMap.copyOf(sources); Objects.requireNonNull(pending); jobs = Map.copyOf(jobs);
        if (owner.kind() != CanonicalOwnerId.Kind.EXTRACTION || revision < 0 || nextReviewTick < 0 || workSequence < 0 || sources.size() > MAX_SOURCES || jobs.size() > MAX_WORKERS)
            throw new IllegalArgumentException("invalid independent extraction owner");
        for (var entry : sources.entrySet()) if (!entry.getKey().equals(entry.getValue().deposit().site().id()) || !owner.subject().equals(entry.getValue().deposit().site().settlementId())
                || !owner.world().equals(((ExtractionOrigin.Surveyed) entry.getValue().deposit().site().origin()).worldId()))
            throw new IllegalArgumentException("foreign mine source");
        var occupied = new HashSet<SubjectId>(); var retained = sources;
        for (var entry : jobs.entrySet()) {
            var job = entry.getValue();
            if (!entry.getKey().equals(job.actor()) || !job.admission().operation().producer().equals(owner)) throw new IllegalArgumentException("foreign mining worker");
            job.work().ifPresent(work -> {
                if (!retained.containsKey(work.site()) || !occupied.add(work.site())) throw new IllegalArgumentException("mining worker lost its exclusive source");
            });
        }
        if (pending.filter(value -> value.predecessor().isEmpty() == retained.containsKey(value.site().id())
                || !owner.subject().equals(value.site().settlementId()) || !owner.world().equals(((ExtractionOrigin.Surveyed) value.site().origin()).worldId())
                || value.predecessor().filter(before -> !before.deposit().site().equals(retained.get(value.site().id()).deposit().site())).isPresent()).isPresent())
            throw new IllegalArgumentException("mine offer reuses a source or foreign home");
    }
    public static ExtractionOwnerState fresh(CanonicalOwnerId owner) { return new ExtractionOwnerState(owner, 0, Map.of(), Optional.empty(), 0, 0, Map.of()); }
    /** Source selection depends on admitted layouts, not progress on other cuts. */
    public Map<SubjectId, ExtractionSite> sourceDeclarations() {
        return sources.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().deposit().site()));
    }
    /** Validate the declaration projection without allocating it on each read. */
    public boolean hasDeclarations(Map<SubjectId, ExtractionSite> expected) {
        if (sources.size() != expected.size()) return false;
        for (var source : sources.entrySet())
            if (!source.getValue().deposit().site().equals(expected.get(source.getKey()))) return false;
        return true;
    }
    /** New excavation cannot consume another declared cut or retained access support. */
    public boolean permitsOpening(ExtractionLayout addition) {
        return permitsOpening(addition.cells(), addition.terrainSupports());
    }
    private boolean permitsOpening(List<ExtractionLayout.Cell> additions, Map<BlockPosition, BlockExtraction.Block> terrain) {
        var cuts = additions.stream().map(ExtractionLayout.Cell::source).collect(java.util.stream.Collectors.toSet());
        for (var source : sources.values()) {
            var layout = source.deposit().site().layout();
            if (layout.cells().stream().anyMatch(c -> cuts.contains(c.source()) || terrain.containsKey(c.source()))
                    || layout.terrainSupports().entrySet().stream().anyMatch(e -> cuts.contains(e.getKey())
                        || terrain.containsKey(e.getKey()) && !terrain.get(e.getKey()).equals(e.getValue()))) return false;
        }
        return true;
    }
    private boolean permitsProposal(Pending proposal) {
        var before = proposal.predecessor().map(s -> s.deposit().site().layout());
        long boundary = before.map(l -> l.cells().stream().mapToLong(ExtractionLayout.Cell::id).max().orElse(0)).orElse(0L);
        var cells = proposal.site().layout().cells().stream().filter(c -> c.id() > boundary).toList();
        var terrain = new HashMap<>(proposal.site().layout().terrainSupports());
        before.ifPresent(l -> l.terrainSupports().keySet().forEach(terrain::remove));
        return permitsOpening(cells, terrain);
    }
    public Offered offer(Map<SubjectId, ExtractionSite> expectedDeclarations, Pending proposal, long reviewTick) {
        if (!sourceDeclarations().equals(expectedDeclarations)) throw new IllegalArgumentException("mining source declarations changed during preparation");
        var event = new Offered(revision, proposal, reviewTick);
        event.apply(this); // Exact predecessor, pending offer and owner checks still apply.
        return event;
    }
    private ExtractionOwnerState replace(Source before, Source after) {
        if (!before.equals(sources.get(before.deposit().site().id()))) throw new IllegalArgumentException("mining source changed during preparation");
        return new ExtractionOwnerState(owner, Math.incrementExact(revision), ImmutableLookupMap.withEntry(sources, before.deposit().site().id(), after), pending, nextReviewTick, workSequence, jobs);
    }
    public sealed interface Change permits Offered, LandAnswered, SourceCaptured, SourceLoading, SourcePresented, BlockObserved, SoilReclassified, JobChanged, ChildApplied {
        ExtractionOwnerState apply(ExtractionOwnerState state);
    }
    public record Offered(long expectedRevision, Pending proposal, long nextReviewTick) implements Change {
        public Offered { Objects.requireNonNull(proposal); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            if (state.revision() != expectedRevision || state.pending().isPresent() || !state.permitsProposal(proposal)
                    || proposal.predecessor().filter(before -> !before.equals(state.sources().get(proposal.site().id()))
                        || state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.site().equals(proposal.site().id()))).isPresent()) throw new IllegalArgumentException("stale mining admission proposal");
            return new ExtractionOwnerState(state.owner(), Math.incrementExact(state.revision()), state.sources(), Optional.of(proposal), nextReviewTick, state.workSequence(), state.jobs());
        }
    }
    public record LandAnswered(Pending expected, Set<SiteUseState.Grant> admitted, long nextReviewTick) implements Change {
        public LandAnswered { Objects.requireNonNull(expected); admitted = Set.copyOf(admitted); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            if (!state.pending().equals(Optional.of(expected))) throw new IllegalArgumentException("mining land reply belongs to another proposal");
            var sources = state.sources();
            if (!admitted.isEmpty()) {
                // The finite cut is authorised for development; its dependency graph
                // still forbids mining through uncleared blocks or invented passages.
                var opened = expected.site().layout().cells().stream().map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet());
                ExtractionDeposit deposit; var surface = Optional.<MiningSurface>empty();
                if (expected.predecessor().isEmpty()) deposit = ExtractionDeposit.initial(expected.site(), opened);
                else {
                    var current = Objects.requireNonNull(sources.get(expected.site().id()), "retained mining source");
                    if (!current.deposit().site().equals(expected.predecessor().orElseThrow().deposit().site())) throw new IllegalArgumentException("mining extension lost its retained layout");
                    deposit = current.deposit().extend(current.deposit().development().revision(), expected.site().layout());
                    // Existing COLD cuts still need their exact saved predecessor.
                    // New blocks require a fresh complete capture before COLD work.
                    surface = current.surface().map(prior -> new MiningSurface(prior.site(), Math.incrementExact(prior.generation()), prior.saved(), prior.blocked(), prior.loading(), false));
                }
                sources = ImmutableLookupMap.withEntry(sources, expected.site().id(), new Source(deposit, expected.operation(), expected.areas(), admitted, surface));
            }
            return new ExtractionOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, Optional.empty(), nextReviewTick, state.workSequence(), state.jobs());
        }
    }
    private static boolean busy(ExtractionOwnerState state, SubjectId site) {
        return state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.site().equals(site)
                && (work.execution().isPresent() || work.progress().running()));
    }
    /** Re-admit only an unextracted native dirt/grass variant with the same yield.
     * No source is mined, materialized or made COLD-ready by this transition. */
    public static Optional<SoilReclassified> reclassifySoil(Source source, ExtractionRules rules) {
        for (var cell : source.deposit().site().layout().cells()) {
            var actual = source.deposit().cells().get(cell.id());
            if (actual.disposition() != ExtractionDeposit.Disposition.EXTERNALLY_CHANGED || actual.extractionOperation().isPresent()) continue;
            var definition = rules.definitionFor(actual.knownBlock());
            if (definition.isPresent() && soilVariant(source.deposit(), cell, definition.orElseThrow()))
                return Optional.of(new SoilReclassified(source, cell.id(), definition.orElseThrow()));
        }
        return Optional.empty();
    }
    private static boolean soilVariant(ExtractionDeposit deposit, ExtractionLayout.Cell cell, BlockExtraction.Definition replacement) {
        var prior = deposit.cells().get(cell.id()); var original = cell.definition();
        var kinds = Set.of("minecraft:dirt", "minecraft:grass_block");
        return deposit.site().origin() instanceof ExtractionOrigin.Surveyed
                && prior.disposition() == ExtractionDeposit.Disposition.EXTERNALLY_CHANGED && prior.extractionOperation().isEmpty()
                && kinds.contains(original.before().kind()) && kinds.contains(replacement.before().kind())
                && !original.before().kind().equals(replacement.before().kind()) && replacement.before().equals(prior.knownBlock())
                && original.after().equals(replacement.after()) && original.coldOutput().equals(replacement.coldOutput())
                && original.toolRequirement().equals(replacement.toolRequirement());
    }
    public record SoilReclassified(Source expected, long cell, BlockExtraction.Definition replacement) implements Change {
        public SoilReclassified { Objects.requireNonNull(expected); Objects.requireNonNull(replacement); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            var deposit = expected.deposit(); var original = deposit.site(); var layout = original.layout(); var selected = layout.require(cell);
            if (!soilVariant(deposit, selected, replacement) || expected.surface().filter(value -> !value.loading().isEmpty()).isPresent()
                    || state.pending().flatMap(Pending::predecessor).filter(value -> value.deposit().site().id().equals(original.id())).isPresent()
                    || state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.site().equals(original.id())))
                throw new IllegalArgumentException("soil reclassification lost its undepleted idle source");
            var cells = layout.cells().stream().map(value -> value.id() == cell
                    ? new ExtractionLayout.Cell(value.id(), value.source(), value.workstation(), replacement, value.prerequisites()) : value).toList();
            var nextLayout = new ExtractionLayout(cells, layout.fixedBlocks(), layout.accessSurfaces(), layout.entrance(), layout.storageSocket(),
                    layout.storagePort(), layout.infrastructureIds(), layout.terrainSupports(), layout.terrainIds());
            var site = new ExtractionSite(original.id(), original.settlementId(), nextLayout, original.mineralDeposits(), original.origin());
            var states = new HashMap<>(deposit.cells()); var before = states.get(cell);
            states.put(cell, new ExtractionDeposit.CellState(Math.incrementExact(before.revision()), ExtractionDeposit.Disposition.PRESENT, before.knownBlock(), before.extractionOperation()));
            var next = new ExtractionDeposit(site, states, deposit.geometry(), deposit.development());
            var surface = expected.surface().map(value -> {
                var saved = new HashMap<>(value.saved()); saved.remove(selected.source());
                return new MiningSurface(value.site(), Math.incrementExact(value.generation()), saved, value.blocked(), Set.of(), false);
            });
            return state.replace(expected, new Source(next, expected.operation(), expected.areas(), expected.grants(), surface));
        }
    }
    public record SourceCaptured(Source expected, Map<BlockPosition, BlockExtraction.Block> observed, Set<BlockPosition> foreignFabric) implements Change {
        public SourceCaptured { Objects.requireNonNull(expected); observed = Map.copyOf(observed); foreignFabric = Set.copyOf(foreignFabric); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            if (busy(state, expected.deposit().site().id())) throw new IllegalArgumentException("saved mining capture overtook retained work");
            var captured = MiningSurface.capture(expected.deposit(), expected.surface(), observed, foreignFabric);
            return state.replace(expected, expected.changed(captured.deposit(), captured.surface()));
        }
    }
    public record SourceLoading(Source expected, ExtractionRegion region) implements Change {
        public SourceLoading { Objects.requireNonNull(expected); Objects.requireNonNull(region); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            var surface = expected.surface().orElseGet(() -> new MiningSurface(expected.deposit().site().id(), 1, Map.of(), Set.of(), Set.of(), false));
            return state.replace(expected, expected.changed(expected.deposit(), surface.beginLoad(expected.deposit(), region)));
        }
    }
    public record SourcePresented(Source expected, ExtractionRegion region, Map<BlockPosition, BlockExtraction.Block> presented, Map<BlockPosition, BlockExtraction.Block> conflicts) implements Change {
        public SourcePresented { Objects.requireNonNull(expected); Objects.requireNonNull(region); presented = Map.copyOf(presented); conflicts = Map.copyOf(conflicts); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            var loaded = expected.surface().orElseThrow().loaded(expected.deposit(), region, presented, conflicts);
            return state.replace(expected, expected.changed(loaded.deposit(), loaded.surface()));
        }
    }
    public record BlockObserved(Source expected, BlockPosition position, BlockExtraction.Block actual) implements Change {
        public BlockObserved { Objects.requireNonNull(expected); Objects.requireNonNull(position); Objects.requireNonNull(actual); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            var deposit = expected.deposit(); var surface = expected.surface().orElse(new MiningSurface(deposit.site().id(), 1, Map.of(), Set.of(), Set.of(), false));
            if (!MiningSurface.footprint(deposit).contains(position) || surface.cold() || !surface.loading().isEmpty()
                    || state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.site().equals(expected.deposit().site().id()) && work.execution().isPresent())
                    || surface.desired(deposit, position).equals(Optional.of(actual))) throw new IllegalArgumentException("native mining observation overtook retained work or unchanged source");
            var image = new HashMap<>(surface.saved()); image.remove(position); var blocked = new HashSet<>(surface.blocked());
            var declaration = ExtractionWorksiteBlocks.declaredAt(deposit, position);
            if (declaration.isPresent()) deposit = MiningSurface.external(deposit, declaration.orElseThrow(), actual); else blocked.add(position);
            var changed = state.replace(expected, expected.changed(deposit, new MiningSurface(surface.site(), surface.generation(), image, blocked, Set.of(), false)));
            var jobs = new HashMap<>(changed.jobs());
            for (var job : changed.jobs().values()) if (job.work().filter(work -> work.site().equals(expected.deposit().site().id())).isPresent())
                jobs.put(job.actor(), job.transition(MiningJob.Phase.DRAIN, job.toolRequest(), Optional.empty(), job.stock().flatMap(MiningWorkReview::release), Optional.empty(), Optional.empty(), job.changedAt()));
            return new ExtractionOwnerState(changed.owner(), changed.revision(), changed.sources(), changed.pending(), changed.nextReviewTick(), changed.workSequence(), jobs);
        }
    }
    public SubjectId jobId(long sequence) {
        if (sequence < 1) throw new IllegalArgumentException("mining needs a positive work sequence");
        return new SubjectId("mining-work:" + owner.subject().value().replace(':', '-') + "-" + sequence);
    }
    public record JobChanged(SubjectId actor, Optional<MiningJob> expected, Optional<MiningJob> next) implements Change {
        public JobChanged { Objects.requireNonNull(actor); Objects.requireNonNull(expected); Objects.requireNonNull(next); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            if (!Optional.ofNullable(state.jobs().get(actor)).equals(expected) || expected.equals(next)) throw new IllegalArgumentException("mining job changed during preparation");
            long sequence = state.workSequence();
            if (expected.isEmpty()) {
                sequence = Math.incrementExact(sequence);
                if (!next.orElseThrow().id().equals(state.jobId(sequence)) || next.orElseThrow().phase() != MiningJob.Phase.ADMITTING) throw new IllegalArgumentException("mining admission skipped its owner sequence");
            } else if (next.filter(value -> !value.id().equals(expected.orElseThrow().id())).isPresent()) throw new IllegalArgumentException("mining replaced its current job identity");
            next.flatMap(MiningJob::work).filter(work -> work.execution().flatMap(MiningJob.Execution::cold).isPresent()
                    && expected.flatMap(MiningJob::work).flatMap(MiningJob.Work::execution).isEmpty()).ifPresent(work -> {
                        var source = state.sources().get(work.site()); var execution = work.execution().orElseThrow();
                        if (source == null || source.surface().filter(surface -> surface.generation() == execution.sourceGeneration() && surface.permitsCold(source.deposit())).isEmpty())
                            throw new IllegalArgumentException("COLD mining lost its positive saved source");
                        work.requireCurrent(source);
                    });
            var jobs = new HashMap<>(state.jobs()); if (next.isPresent()) jobs.put(actor, next.orElseThrow()); else jobs.remove(actor);
            return new ExtractionOwnerState(state.owner(), Math.incrementExact(state.revision()), state.sources(), state.pending(), state.nextReviewTick(), sequence, jobs);
        }
    }
    /** Applied only after BOTH independent stock and tool owners adopted the
     * exact retained effect. Native acknowledgement comes after this transition. */
    public record ChildApplied(MiningJob expected, long tick) implements Change {
        public ChildApplied { Objects.requireNonNull(expected); if (tick < 0) throw new IllegalArgumentException("negative mining consequence tick"); }
        public ExtractionOwnerState apply(ExtractionOwnerState state) {
            var work = expected.work().orElseThrow(); var source = state.sources().get(work.site());
            if (!expected.equals(state.jobs().get(expected.actor())) || expected.phase() != MiningJob.Phase.EFFECT || work.completed().isEmpty() || source == null)
                throw new IllegalArgumentException("mining consequence lost its exact retained source");
            work.requireCurrent(source); var child = work.execution().orElseThrow();
            var deposit = source.deposit().extracted(work.cell(), work.sourceRevision(), child.extraction().operationId());
            var surface = source.surface().orElseGet(() -> new MiningSurface(deposit.site().id(), 1, Map.of(), Set.of(), Set.of(), false));
            var sources = ImmutableLookupMap.withEntry(state.sources(), work.site(), source.changed(deposit, surface.extracted(deposit, work.cell(), child.hot().isPresent())));
            var jobs = new HashMap<>(state.jobs()); jobs.put(expected.actor(), expected.phase(MiningJob.Phase.ACKNOWLEDGE, tick));
            return new ExtractionOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, state.pending(), state.nextReviewTick(), state.workSequence(), jobs);
        }
    }
}

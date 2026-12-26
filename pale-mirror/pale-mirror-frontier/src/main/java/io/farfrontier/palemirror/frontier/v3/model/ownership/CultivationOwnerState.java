package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** One home's fields. Shared rights are retained nominal grants, never a cloned land authority. */
public record CultivationOwnerState(CanonicalOwnerId owner, long revision, long landRevision, ResourceSiteState fields,
        Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants, Optional<PendingLand> pending, long nextReviewTick, long workSequence, Map<SubjectId, CultivationJob> jobs, Map<SubjectId, CultivationSurface> surfaces, long plantTick,
        Map<ResourceSiteKind, Long> produced, Map<ResourceSiteKind, Long> harvests) {
    public record PendingLand(ResourceSiteState proposed, LandUseOwnerState.Admit request) {
        public PendingLand { Objects.requireNonNull(proposed); Objects.requireNonNull(request); }
    }
    public CultivationOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(fields); Objects.requireNonNull(pending); jobs = Map.copyOf(jobs); surfaces = Map.copyOf(surfaces);
        produced = produced.entrySet().stream().filter(entry -> entry.getValue() != 0)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        harvests = harvests.entrySet().stream().filter(entry -> entry.getValue() != 0)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        if (produced.values().stream().anyMatch(quantity -> quantity < 0)) throw new IllegalArgumentException("negative confirmed crop output");
        for (var kind : ResourceSiteKind.values()) if (harvests.getOrDefault(kind, 0L) < 0
                || harvests.getOrDefault(kind, 0L) > produced.getOrDefault(kind, 0L)
                || (harvests.getOrDefault(kind, 0L) == 0) != (produced.getOrDefault(kind, 0L) == 0))
            throw new IllegalArgumentException("confirmed crop quantity and harvest count disagree");
        surfaces.forEach((site, surface) -> surface.require(fields.cycle(site)));
        var copied = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>(); grants.forEach((operation, values) -> copied.put(operation, Set.copyOf(values))); grants = Map.copyOf(copied);
        if (owner.kind() != CanonicalOwnerId.Kind.CULTIVATION || revision < 0 || landRevision < 0 || landRevision > revision || nextReviewTick < 0 || workSequence < 0 || plantTick < 0 || jobs.size() > ResourceSiteLifecycle.MAX_HARVEST_WORKERS
                || fields.declarations().values().stream().anyMatch(field -> !field.settlementId().equals(owner.subject()))
                || fields.sites().values().stream().anyMatch(site -> !site.harvestJobs().isEmpty() || site.preparationWork().isPresent() || !site.harvestLineages().isEmpty())
                || !fields.pendingWorldChanges().isEmpty() || !fields.pendingForeignChanges().isEmpty()
                || pending.filter(value -> !value.request().home().equals(owner.subject()) || value.proposed().declarations().values().stream().anyMatch(field -> !field.settlementId().equals(owner.subject()))).isPresent())
            throw new IllegalArgumentException("cultivation owner contains foreign or displaced legacy work");
        var occupied = new HashSet<CellMutationKey>();
        for (var entry : jobs.entrySet()) {
            var job = entry.getValue();
            if (!entry.getKey().equals(job.actor()) || !job.admission().operation().producer().equals(owner) || !fields.declarations().containsKey(job.site()))
                throw new IllegalArgumentException("field owner retained another worker's job");
            if (job.work().isPresent()) {
                var cell = job.work().orElseThrow();
                var source = cell.execution().map(CultivationJob.Execution::source).orElse(null);
                if (source != null && (!source.site().equals(job.site()) || !source.matches(surfaces.get(source.site())))) throw new IllegalArgumentException("retained COLD work lost its saved field generation");
                if (!occupied.add(ResourceSiteState.mutationKey(job.site(), cell.target().cellId()))
                        || !fields.cycle(job.site()).layout().requireCell(cell.target().cellId()).equals(cell.cell()))
                    throw new IllegalArgumentException("field cell has competing workers or changed geometry");
            }
        }
        for (var field : fields.declarations().values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field.id());
            if (!grants.containsKey(operation) || grants.get(operation).isEmpty() || grants.get(operation).stream().anyMatch(grant -> !grant.holder().equals(owner.subject()) || grant.kind() != operation.kind()))
                throw new IllegalArgumentException("cultivation lost its nominal operating right");
        }
    }
    /** Confirmed output, independent of its later delivery, consumption or next plant generation. */
    public long produced(ResourceSiteKind kind) { return produced.getOrDefault(kind, 0L); }
    public long harvests(ResourceSiteKind kind) { return harvests.getOrDefault(kind, 0L); }
    public static CultivationOwnerState fresh(WorldRegistration world, SubjectId home) {
        return new CultivationOwnerState(new CanonicalOwnerId(world.owner().world(), CanonicalOwnerId.Kind.CULTIVATION, home), 0, 0,
                new ResourceSiteState(Map.of(), Map.of(), Map.of()), Map.of(), Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(), Map.of());
    }
    public sealed interface Change permits Changed, JobChanged, CellApplied, CellObserved, SurfaceCaptured, SurfaceLoading, SurfacePresented, CultivationGrowth.Advanced, CultivationGrowth.Presented {
        CultivationOwnerState apply(CultivationOwnerState state);
    }
    public record Changed(long expectedRevision, ResourceSiteState fields,
            Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants, Optional<PendingLand> pending, long nextReviewTick) implements Change {
        public Changed { grants = Map.copyOf(grants); Objects.requireNonNull(fields); Objects.requireNonNull(pending); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            if (state.revision() != expectedRevision) throw new IllegalArgumentException("cultivation lost its local predecessor");
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), Math.incrementExact(state.landRevision()), fields, grants, pending, nextReviewTick,
                    state.workSequence(), state.jobs(), retainSurfaces(state, fields), state.plantTick(), state.produced(), state.harvests());
        }
    }
    public SubjectId jobId(long sequence) {
        if (sequence < 1) throw new IllegalArgumentException("field work requires a positive owner sequence");
        return new SubjectId("field-work:" + owner.subject().value().replace(':', '-') + "-" + sequence);
    }
    /** Sparse job continuation, not a full field snapshot per labour update. */
    public record JobChanged(SubjectId actor, Optional<CultivationJob> expected, Optional<CultivationJob> next) implements Change {
        public JobChanged { Objects.requireNonNull(actor); Objects.requireNonNull(expected); Objects.requireNonNull(next); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            if (!Optional.ofNullable(state.jobs().get(actor)).equals(expected) || expected.equals(next)) throw new IllegalArgumentException("farmer change lost its exact predecessor");
            long sequence = state.workSequence();
            if (expected.isEmpty()) {
                sequence = Math.incrementExact(sequence); var offered = next.orElseThrow();
                if (!offered.id().equals(state.jobId(sequence)) || offered.phase() != CultivationJob.Phase.ADMITTING)
                    throw new IllegalArgumentException("farmer admission skipped its declared owner sequence");
                if (state.pending().filter(value -> !value.proposed().cycle(offered.site()).layout().equals(state.fields().cycle(offered.site()).layout())).isPresent())
                    throw new IllegalArgumentException("farmer cannot enter a field with a pending layout change");
            } else if (next.filter(value -> !value.id().equals(expected.orElseThrow().id())
                    || !value.site().equals(expected.orElseThrow().site()) && !movesOn(state, expected.orElseThrow(), value)
                    || value.equipment().isPresent() != expected.orElseThrow().equipment().isPresent()).isPresent())
                throw new IllegalArgumentException("farmer continuation replaced its retained work identity");
            next.flatMap(CultivationJob::work).filter(work -> work.execution().isPresent()
                    && expected.flatMap(CultivationJob::work).flatMap(CultivationJob.CellWork::execution).isEmpty()).ifPresent(work -> {
                        var source = work.execution().orElseThrow().source(); var surface = state.surfaces().get(source.site());
                        if (!source.available(surface,state.fields().cycle(source.site()),work.target().cellId()))
                            throw new IllegalArgumentException("COLD work lost its captured saved field before admission");
                    });
            var jobs = new HashMap<>(state.jobs()); if (next.isPresent()) jobs.put(actor, next.orElseThrow()); else jobs.remove(actor);
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), state.fields(), state.grants(), state.pending(), state.nextReviewTick(), sequence, jobs, state.surfaces(),
                state.plantTick(), state.produced(), state.harvests());
        }
    }
    private static boolean movesOn(CultivationOwnerState state, CultivationJob before, CultivationJob after) {
        return before.phase() == CultivationJob.Phase.SELECT_CELL && before.work().isEmpty() && before.stock().isEmpty()
                && before.delivery().isEmpty() && before.toolRequest().isEmpty() && before.equipment().isPresent() && state.pending().isEmpty()
                && state.fields().declarations().containsKey(after.site()) && after.equals(before.movedTo(after.site(), after.changedAt()));
    }
    /** Actual native interference retires unprepared work without harvest or
     * wear. A prepared physical effect still excludes this observation. */
    public record CellObserved(ResourceFieldWorkTarget target, ResourceFieldCycle.CellState before, ResourceFieldCycle.CellState after) implements Change {
        public CellObserved { Objects.requireNonNull(target); Objects.requireNonNull(before); Objects.requireNonNull(after); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            var cycle = state.fields().cycle(target.siteId());
            var surface = state.surfaces().get(target.siteId());
            if (surface != null && (surface.permitsCold(cycle,target.cellId()) || surface.loading().contains(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(target.cellId())))))
                throw new IllegalArgumentException("native observation precedes field source exposure");
            if (!target.current(cycle) || !before.equals(cycle.cell(target.cellId())) || before.equals(after)
                    || CultivationGrowth.protectedCell(state, target)
                    || after.accounted() != before.accounted() || after.yielded() != before.yielded() || after.workAccessBlocked() != before.workAccessBlocked())
                throw new IllegalArgumentException("field observation lost its exact unprepared plant predecessor");
            boolean growth = before.crop() == ResourceFieldCycle.Crop.GROWING && after.soil() == ResourceFieldCycle.Soil.FARMLAND
                    && (after.crop() == ResourceFieldCycle.Crop.GROWING || after.crop() == ResourceFieldCycle.Crop.MATURE) && after.growthStage() > before.growthStage();
            var next = growth ? cycle.observedGrowth(target.cellId(), ResourceFieldPhysicalSurface.Condition.of(after)) : cycle.observedInterference(target.cellId(), after);
            var jobs = new HashMap<>(state.jobs());
            state.jobs().forEach((actor, job) -> job.work().filter(work -> work.target().samePlant(target)).ifPresent(work ->
                    jobs.put(actor, job.transition(job.phase() == CultivationJob.Phase.TO_CELL || job.phase() == CultivationJob.Phase.WORK
                                    ? CultivationJob.Phase.SELECT_CELL : job.phase(), job.toolRequest(), Optional.empty(),
                            job.stock(), job.delivery(), job.release(), job.changedAt()))));
            // Any unused stock loan remains a real continuation. The normal
            // SELECT_CELL review releases it before another cell is admitted.
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(),
                    state.fields().replace(state.fields().site(target.siteId()), next), state.grants(), state.pending(), state.nextReviewTick(), state.workSequence(), jobs,
                    changedSurface(state, target.siteId(), next, target.cellId(), true), state.plantTick(), state.produced(), state.harvests());
        }
    }
    /** The owning actor emits this only after the completed tool/stock receipts
     * have been adopted. It keeps the native acknowledgement pending in the job. */
    public record CellApplied(CultivationJob expected, long tick) implements Change {
        public CellApplied {
            Objects.requireNonNull(expected);
            if (tick < 0 || expected.phase() != CultivationJob.Phase.EFFECT || expected.work().flatMap(CultivationJob.CellWork::completed).isEmpty())
                throw new IllegalArgumentException("field consequence lacks its retained completed operation");
        }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            var work = expected.work().orElseThrow(); var cycle = state.fields().cycle(expected.site());
            if (!expected.equals(state.jobs().get(expected.actor())) || expected.phase() != CultivationJob.Phase.EFFECT || work.completed().isEmpty()
                    || !work.target().current(cycle) || !work.before().equals(cycle.cell(work.target().cellId()))
                    || cycle.expectedWorkOutcome(work.target().cellId()) != work.outcome())
                throw new IllegalArgumentException("completed field consequence lost its exact current plant generation");
            var next = cycle.worked(work.target().cellId(), work.outcome());
            var fields = state.fields().replace(state.fields().site(expected.site()), next);
            var produced = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class); produced.putAll(state.produced());
            var harvests = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class); harvests.putAll(state.harvests());
            if (work.outcome() == ResourceFieldCycle.WorkOutcome.HARVESTED) {
                var output = work.completed().orElseThrow().output().orElseThrow().output();
                var kind = fields.declarations().get(expected.site()).kind();
                if (!output.itemKind().equals(kind.resourceKind())) throw new IllegalArgumentException("confirmed crop output changed its resource kind");
                produced.merge(kind, (long) output.quantity(), Math::addExact);
                harvests.merge(kind, 1L, Math::addExact);
            }
            var jobs = new HashMap<>(state.jobs()); jobs.put(expected.actor(), expected.phase(CultivationJob.Phase.ACKNOWLEDGE, tick));
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), fields, state.grants(), state.pending(), state.nextReviewTick(), state.workSequence(), jobs, changedSurface(state,
                    expected.site(), next, work.target().cellId(), work.execution().orElseThrow().source().access()==CultivationJob.Source.Access.NATIVE), state.plantTick(), produced, harvests);
        }
    }
    private static Map<SubjectId, CultivationSurface> retainSurfaces(CultivationOwnerState state, ResourceSiteState fields) {
        var next = new HashMap<SubjectId, CultivationSurface>();
        state.surfaces().forEach((site, surface) -> {
            if (!fields.cycles().containsKey(site)) throw new IllegalArgumentException("field cannot discard its retained physical footprint");
            var cycle = fields.cycle(site);
            if (cycle.layout().revision() == surface.layoutRevision()) next.put(site, surface);
            else {
                // Workers keep their unchanged cells and saved columns. A column being
                // loaded is a physical handoff of one frozen image and must finish first.
                if (!surface.loading().isEmpty()) throw new IllegalArgumentException("field layout changed under a physical continuation");
                for (var cell : state.fields().cycle(site).layout().cells()) if (!cycle.layout().cell(cell.id()).equals(Optional.of(cell))) throw new IllegalArgumentException("field expansion replaced a saved cell");
                next.put(site, surface.relayout(cycle));
            }
        });
        return next;
    }
    private static Map<SubjectId, CultivationSurface> changedSurface(CultivationOwnerState state, SubjectId site, ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell, boolean nativeEffect) {
        var next = new HashMap<>(state.surfaces()); var surface = next.get(site);
        if (surface != null) next.put(site, surface.changed(cycle, cell, nativeEffect));
        else if (!nativeEffect) throw new IllegalArgumentException("COLD field effect has no positive saved source");
        return next;
    }
    /** One still-unloaded column, captured against its own semantic predecessor.
     * Other columns and worker phase changes do not invalidate this observation. */
    public record SurfaceCaptured(SubjectId site, long layoutRevision, ResourceFieldLayout.ChunkColumn column,
            CultivationSurface.Column expected, CultivationSurface.Residence residence, Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> predecessor,
            Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> observed) implements Change {
        public SurfaceCaptured { Objects.requireNonNull(site);Objects.requireNonNull(column);Objects.requireNonNull(expected);
            if(residence!=CultivationSurface.Residence.DETACHED && residence!=CultivationSurface.Residence.NATIVE)throw new IllegalArgumentException("field capture has no custody");
            predecessor=Map.copyOf(predecessor);observed=Map.copyOf(observed); }
        public static SurfaceCaptured from(CultivationOwnerState state, SubjectId site, ResourceFieldLayout.ChunkColumn column,
                Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> observed) {
            var cycle=state.fields().cycle(site);var source=state.surfaces().getOrDefault(site,CultivationSurface.empty(cycle));
            var before=new HashMap<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState>();
            cycle.layout().cellsIn(column).forEach(cell -> before.put(cell.id(),cycle.cell(cell.id())));
            return new SurfaceCaptured(site,cycle.layout().revision(),column,Objects.requireNonNull(source.columns().get(column)),CultivationSurface.Residence.DETACHED,before,observed);
        }
        public SurfaceCaptured nativeObservation() {
            return new SurfaceCaptured(site,layoutRevision,column,expected,CultivationSurface.Residence.NATIVE,predecessor,observed);
        }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            var cycle=state.fields().cycle(site);var prior=state.surfaces().getOrDefault(site,CultivationSurface.empty(cycle));
            var cells=cycle.layout().cellsIn(column);var ids=cells.stream().map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet());
            if(layoutRevision!=cycle.layout().revision() || !expected.equals(prior.columns().get(column))
                    || expected.residence()==CultivationSurface.Residence.LOADING
                    || residence==CultivationSurface.Residence.NATIVE && (expected.residence()==CultivationSurface.Residence.DETACHED || prior.pending().contains(column))
                    || !predecessor.keySet().equals(ids) || !observed.keySet().equals(ids)
                    || predecessor.entrySet().stream().anyMatch(entry -> !entry.getValue().equals(state.fields().cycle(site).cell(entry.getKey())))
                    || state.jobs().values().stream().filter(job -> job.site().equals(site)).flatMap(job -> job.work().stream())
                        .anyMatch(work -> ResourceFieldPhysicalSurface.chunkOf(work.cell()).equals(column) && (work.execution().isPresent() || work.progress().running())))
                throw new IllegalArgumentException("saved field column lost its current predecessor");
            var saved=new HashMap<>(prior.saved());var savedGenerations=new HashMap<>(prior.savedGenerations());
            for (var cell : cycle.layout().cellsIn(column)) {
                saved.remove(cell.id());savedGenerations.remove(cell.id());
                var actual = Objects.requireNonNull(observed.get(cell.id()), "saved field cell"); var before = cycle.cell(cell.id());
                if (actual.accounted() != before.accounted() || actual.yielded() != before.yielded() || actual.workAccessBlocked() != before.workAccessBlocked())
                    throw new IllegalArgumentException("saved field observation changed work accounting");
                boolean owned = actual.soil() != ResourceFieldCycle.Soil.OBSTRUCTED && actual.crop() != ResourceFieldCycle.Crop.OBSTRUCTED;
                var predecessor = prior == null ? null : prior.saved().get(cell.id());
                var acceptedGrowth = owned ? prior.mergeGrowth(cycle,cell.id(),ResourceFieldPhysicalSurface.Condition.of(actual)) : Optional.<ResourceFieldPhysicalSurface.Condition>empty();
                if (acceptedGrowth.isPresent()) {
                    if (!acceptedGrowth.orElseThrow().equals(ResourceFieldPhysicalSurface.Condition.of(before))) cycle=cycle.observedGrowth(cell.id(),acceptedGrowth.orElseThrow());
                    // A capture observes blocks; it does not project the remaining
                    // virtual age. Keep that actual image as the next predecessor.
                    saved.put(cell.id(),ResourceFieldPhysicalSurface.Condition.of(actual));savedGenerations.put(cell.id(),cycle.generation(cell.id()));continue;
                }
                if (predecessor != null && prior.pending().contains(ResourceFieldPhysicalSurface.chunkOf(cell))
                        && (!predecessor.equals(ResourceFieldPhysicalSurface.Condition.of(before)) || !prior.samePlant(cycle,cell.id()))) {
                    if (owned && predecessor.equals(ResourceFieldPhysicalSurface.Condition.of(actual))) {
                        saved.put(cell.id(), predecessor);savedGenerations.put(cell.id(),prior.savedGenerations().get(cell.id()));continue;
                    }
                    // This column still contains the saved preimage, not the virtual
                    // crop. A mismatch is foreign drift, never a replayed harvest.
                    actual = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0, before.accounted(), before.yielded(), before.workAccessBlocked());
                    owned = false;
                }
                if (!actual.equals(before)) {
                    boolean growth = before.crop() == ResourceFieldCycle.Crop.GROWING && actual.soil() == ResourceFieldCycle.Soil.FARMLAND
                            && (actual.crop() == ResourceFieldCycle.Crop.GROWING || actual.crop() == ResourceFieldCycle.Crop.MATURE) && actual.growthStage() > before.growthStage();
                    cycle = growth ? cycle.observedGrowth(cell.id(), ResourceFieldPhysicalSurface.Condition.of(actual)) : cycle.observedInterference(cell.id(), actual);
                }
                if (owned) { saved.put(cell.id(), ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell.id())));savedGenerations.put(cell.id(),cycle.generation(cell.id())); }
            }
            var surfaces=new HashMap<>(state.surfaces());surfaces.put(site,prior.captured(cycle,column,saved,savedGenerations,residence));
            return new CultivationOwnerState(state.owner(),Math.incrementExact(state.revision()),state.landRevision(),state.fields().replace(state.fields().site(site),cycle),
                    state.grants(),state.pending(),state.nextReviewTick(),state.workSequence(),state.jobs(),surfaces,state.plantTick(), state.produced(), state.harvests());
        }
    }
    public record SurfaceLoading(SubjectId site, ResourceFieldLayout.ChunkColumn column) implements Change {
        public SurfaceLoading { Objects.requireNonNull(site); Objects.requireNonNull(column); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            var surfaces = new HashMap<>(state.surfaces()); var surface = surfaces.getOrDefault(site, CultivationSurface.empty(state.fields().cycle(site)));
            if (surface.loading().contains(column)) throw new IllegalArgumentException("field source load already frozen");
            surfaces.put(site, surface.beginLoad(state.fields().cycle(site), column));
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), state.fields(), state.grants(), state.pending(),
                    state.nextReviewTick(), state.workSequence(), state.jobs(), surfaces, state.plantTick(), state.produced(), state.harvests());
        }
    }
    public record SurfacePresented(SubjectId site, CultivationSurface expected, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> presented, Set<ResourceFieldLayout.CellId> conflicts) implements Change {
        public SurfacePresented { Objects.requireNonNull(site); Objects.requireNonNull(expected); Objects.requireNonNull(column); presented = Map.copyOf(presented); conflicts = Set.copyOf(conflicts); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            if (!expected.sameColumn(state.surfaces().get(site), state.fields().cycle(site), column) || state.jobs().values().stream().anyMatch(job -> job.site().equals(site) && job.phase() == CultivationJob.Phase.EFFECT
                    && job.work().filter(work -> (work.execution().flatMap(CultivationJob.Execution::cold).isPresent() || work.completed().isPresent()) && ResourceFieldPhysicalSurface.chunkOf(work.cell()).equals(column)).isPresent()))
                throw new IllegalArgumentException("field presentation overtook its retained COLD work");
            var cycle = state.fields().cycle(site);
            var exposed = state.surfaces().get(site).loaded(cycle, column, presented, conflicts);
            for (var entry : presented.entrySet()) if (!entry.getValue().equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(entry.getKey()))))
                cycle = cycle.observedGrowth(entry.getKey(), entry.getValue());
            for (var cell : conflicts) {
                var before = cycle.cell(cell);
                cycle = cycle.observedInterference(cell, new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0,
                        before.accounted(), before.yielded(), before.workAccessBlocked()));
            }
            var surfaces = new HashMap<>(state.surfaces()); surfaces.put(site, exposed);
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), state.fields().replace(state.fields().site(site), cycle), state.grants(), state.pending(),
                    state.nextReviewTick(), state.workSequence(), state.jobs(), surfaces, state.plantTick(), state.produced(), state.harvests());
        }
    }
    public Changed propose(ResourceSiteState base, ResourceSiteState proposed, LandUseOwnerState.Admit request, long next) {
        if (!sameLand(base, fields)) throw new IllegalArgumentException("land advice lost its layout or sowing predecessor");
        if (pending.isPresent() || !request.home().equals(owner.subject())) throw new IllegalArgumentException("cultivation land admission is already pending or foreign");
        for (var declaration : base.declarations().values()) {
            if (!declaration.equals(proposed.declarations().get(declaration.id()))) throw new IllegalArgumentException("land expansion replaced an existing declaration");
            var before = base.cycle(declaration.id()); var after = proposed.cycle(declaration.id());
            if (!before.layout().equals(after.layout())
                    && Optional.ofNullable(surfaces.get(declaration.id())).filter(surface -> !surface.loading().isEmpty()).isPresent())
                throw new IllegalArgumentException("field expansion overlaps a loading column");
            for (var cell : before.layout().cells()) if (!after.layout().cell(cell.id()).equals(Optional.of(cell))
                    || !before.cell(cell.id()).equals(after.cell(cell.id())) || before.generation(cell.id()) != after.generation(cell.id()))
                throw new IllegalArgumentException("land expansion changed an existing crop generation");
        }
        for (var cycle : proposed.cycles().values()) for (var cell : cycle.layout().cells()) {
            var prior = base.cycles().get(cycle.siteId());
            if (prior != null && prior.layout().cell(cell.id()).isPresent()) continue;
            var condition = cycle.cell(cell.id());
            if (condition.crop() != ResourceFieldCycle.Crop.ABSENT || !condition.soil().cultivable() || condition.accounted() || condition.yielded())
                throw new IllegalArgumentException("land expansion granted unpaid preparation or crops");
        }
        return new Changed(revision, fields, grants, Optional.of(new PendingLand(mergeLand(proposed), request)), next);
    }
    public Changed select(ResourceSiteState base, ResourceSiteState selected, long next) {
        if (pending.isPresent() || !sameLand(base, fields) || !base.declarations().equals(selected.declarations()) || !base.sites().equals(selected.sites())
                || !base.cycles().keySet().equals(selected.cycles().keySet())) throw new IllegalArgumentException("sowing selection changed field membership");
        for (var entry : base.cycles().entrySet()) {
            var proposed = selected.cycle(entry.getKey());
            if (!entry.getValue().withSowing(proposed.sowing()).equals(proposed)) throw new IllegalArgumentException("sowing selection changed actual soil/crop facts");
        }
        return new Changed(revision, mergeLand(selected), grants, Optional.empty(), next);
    }
    /** Biology and worker clocks do not invalidate an add-only land decision.
     * Layout and sowing remain explicit dependencies of that decision. */
    public static boolean sameLand(ResourceSiteState first, ResourceSiteState second) {
        if (!first.declarations().equals(second.declarations()) || !first.cycles().keySet().equals(second.cycles().keySet())) return false;
        return first.cycles().entrySet().stream().allMatch(entry -> {
            var other = second.cycle(entry.getKey());
            return entry.getValue().layout().equals(other.layout()) && entry.getValue().sowing().equals(other.sowing());
        });
    }
    /** Keep current plant generations, observed interference and work; import only admitted geometry/sowing. */
    private ResourceSiteState mergeLand(ResourceSiteState proposed) {
        var merged = fields;
        for (var declaration : proposed.declarations().values()) {
            var next = proposed.cycle(declaration.id()); var current = fields.cycles().get(declaration.id());
            if (current == null) merged = merged.declare(declaration, next);
            else {
                if (!current.layout().equals(next.layout())) {
                    var added = new HashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
                    for (var cell : next.layout().cells()) if (current.layout().cell(cell.id()).isEmpty()) added.put(cell.id(), next.cell(cell.id()).soil());
                    merged = merged.extend(declaration.id(), next.layout(), added);
                }
                var selected = new HashSet<>(next.sowing().cells());
                for (var job : jobs.values()) if (job.site().equals(declaration.id())) job.work()
                        .filter(work -> work.execution().isPresent() && work.outcome() != ResourceFieldCycle.WorkOutcome.HARVESTED)
                        .ifPresent(work -> selected.add(work.target().cellId()));
                var actual = merged.cycle(declaration.id());
                merged = merged.replace(merged.site(declaration.id()), actual.withSowing(actual.sowing().revise(selected)));
            }
        }
        return merged;
    }
    public Changed landAnswered(boolean accepted, LandUseOwnerState land) {
        if (!land.owner().world().equals(owner.world())) throw new IllegalArgumentException("foreign land answer");
        var retained = pending.orElseThrow();
        if (!accepted) return new Changed(revision, fields, grants, Optional.empty(), nextReviewTick);
        var admitted = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>();
        for (var declaration : retained.proposed().declarations().values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, declaration.id());
            for (var cell : retained.proposed().cycle(declaration.id()).layout().cells())
                if (!land.rights().permits(operation, owner.subject(), cell.crop())) throw new IllegalArgumentException("land answer lost an exact operating right");
            admitted.put(operation, land.rights().operations().get(operation));
        }
        return new Changed(revision, mergeLand(retained.proposed()), admitted, Optional.empty(), nextReviewTick);
    }
}

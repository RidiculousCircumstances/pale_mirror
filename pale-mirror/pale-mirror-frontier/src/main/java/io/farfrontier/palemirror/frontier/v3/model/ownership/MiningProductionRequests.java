package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

/** Accepted mineral projects interpreted against their real source/stock owners.
 * No independent job, inventory or completed-work ledger is maintained here. */
public final class MiningProductionRequests {
    private MiningProductionRequests() { }
    public static List<SourceProductionRequest> read(ResourceStockState stock, ExtractionOwnerState owner) {
        return stock.allocations().plan().stream().flatMap(plan -> plan.sourceRequests().stream())
                .filter(request -> request.witness() instanceof MiningProductionWitness && request.witness().producer().equals(owner.owner())).toList();
    }
    public static boolean sameSelection(List<SourceProductionRequest> before, List<SourceProductionRequest> after) {
        return before.size() == after.size() && before.stream().allMatch(old -> after.stream().anyMatch(old::sameWorkAs));
    }
    private static boolean pending(MiningProductionWitness.Key key, ResourceStockState stock, ExtractionOwnerState owner) {
        return owner.jobs().values().stream().filter(job -> job.phase() == MiningJob.Phase.EFFECT)
                .flatMap(job -> job.work().stream()).filter(work -> work.site().equals(key.site()) && work.cell() == key.cell())
                .flatMap(work -> work.completed().stream()).flatMap(value -> value.output().stream())
                .anyMatch(output -> output.equals(stock.extractions().get(output.operation().producer())));
    }
    static boolean produced(MiningProductionWitness.Key key, MiningProductionWitness.Cut quote,
            ExtractionOwnerState owner, ResourceStockState stock) {
        var source = owner.sources().get(key.site()); if (source == null) return false;
        var cell = source.deposit().cells().get(key.cell());
        // A later foreign change cannot undo already accrued output. The
        // source retains extractionOperation even in EXTERNALLY_CHANGED state.
        return cell != null && cell.revision() > quote.sourceRevision() && cell.extractionOperation().isPresent() || pending(key, stock, owner);
    }
    private static boolean available(MiningProductionWitness.Key key, MiningProductionWitness.Cut quote, ExtractionOwnerState owner) {
        var source = owner.sources().get(key.site()); if (source == null) return false;
        var cell = source.deposit().cells().get(key.cell());
        return cell != null && cell.disposition() == ExtractionDeposit.Disposition.PRESENT && cell.revision() == quote.sourceRevision()
                && source.deposit().site().layout().require(key.cell()).definition().equals(quote.material());
    }
    public record Progress(long remainingBatches, long availableBatches, long outputItems, long awaitingAdmission) { }
    /** A retained order can span several sites. Only the still-supported
     * batches justify new places, and existing workers keep their own jobs. */
    public static int staffingTarget(ResourceStockState stock, ExtractionOwnerState mines, int ceiling) {
        int assigned = mines.jobs().size();
        if (assigned >= ceiling) return assigned;
        var places = new HashSet<SubjectId>();
        for (var request : read(stock, mines)) {
            progress(request, stock, mines, places::add);
            if (places.size() >= ceiling) return ceiling;
        }
        return Math.max(assigned, places.size());
    }

    public static Progress progress(SourceProductionRequest request, ResourceStockState stock, ExtractionOwnerState owner) {
        return progress(request, stock, owner, ignored -> { });
    }

    private static Progress progress(SourceProductionRequest request, ResourceStockState stock, ExtractionOwnerState owner,
            java.util.function.Consumer<SubjectId> readySite) {
        var quote = (MiningProductionWitness) request.witness(); long left = 0, ready = 0, output = 0, awaiting = 0;
        for (var target : quote.prefix(request.quantity())) {
            var cut = quote.cuts().get(target.key());
            if (produced(target.key(), cut, owner, stock)) { output = Math.addExact(output, quote.outputPerBatch()); continue; }
            left++;
            var source = owner.sources().get(target.key().site());
            if (quote.development().isPresent() && (source == null || !source.deposit().cells().containsKey(target.key().cell()))) { awaiting++; continue; }
            if (available(target.key(), cut, owner) && target.required().stream().allMatch(key ->
                    produced(key, quote.cuts().get(key), owner, stock) || available(key, quote.cuts().get(key), owner)
                    || clearedPrerequisite(key, owner))) {
                ready++;
                readySite.accept(target.key().site());
            }
        }
        return new Progress(left, ready, output, awaiting);
    }
    static boolean clearedPrerequisite(MiningProductionWitness.Key key, ExtractionOwnerState owner) {
        var source = owner.sources().get(key.site()); if (source == null) return false;
        var cell = source.deposit().cells().get(key.cell());
        return cell != null && cell.knownBlock().equals(source.deposit().site().layout().require(key.cell()).definition().after());
    }
    /** Real stock-confirmed children are removed from future mineral supply
     * before their source-owner ACK; their lot is already in the stock view. */
    public static ExtractionOwnerState forecastSources(ExtractionOwnerState owner, ResourceStockState stock) {
        var sources = new HashMap<>(owner.sources()); boolean changed = false;
        for (var job : owner.jobs().values()) if (job.work().isPresent()) {
            var work = job.work().orElseThrow(); var key = new MiningProductionWitness.Key(work.site(), work.cell());
            if (!pending(key, stock, owner)) continue;
            var source = sources.get(work.site()); if (source == null || !work.matchesCurrent(source)) continue;
            var deposit = source.deposit().extracted(work.cell(), work.sourceRevision(), work.extraction().operationId());
            sources.put(work.site(), new ExtractionOwnerState.Source(deposit, source.operation(), source.areas(), source.grants(), Optional.empty())); changed = true;
        }
        return changed ? new ExtractionOwnerState(owner.owner(), owner.revision(), sources, owner.pending(), owner.nextReviewTick(), owner.workSequence(), owner.jobs()) : owner;
    }
    public static List<ExactItemStack> forecastTools(ExtractionOwnerState owner, List<ExactItemStack> actual) {
        var items = new HashMap<SubjectId, ExactItemStack>(); actual.forEach(item -> items.put(item.id(), item));
        owner.jobs().values().stream().flatMap(job -> job.work().stream()).flatMap(work -> work.completed().stream()).forEach(completion -> {
            var use = completion.tool().use(); if (use.before().equals(items.get(use.before().id()))) items.put(use.before().id(), use.after());
        });
        return List.copyOf(items.values());
    }
    private record Bound(SourceProductionRequest request, MiningProductionWitness.Target target) { }
    /** Existing assigned-action grants bound the traversal by target. No route
     * search or new project ranking is performed when interpreting a plan. */
    public static final class Selection {
        private final ExtractionOwnerState owner;
        private final ResourceStockState stock;
        private final List<Bound> selected;
        private final Set<SubjectId> occupied;
        private final List<OwnedMiningWork.Candidate> candidates = new ArrayList<>();
        private final Set<MiningProductionWitness.Key> seen = new HashSet<>();
        private final Map<SubjectId, Set<Long>> readyBySite = new HashMap<>();
        private int cursor;
        public Selection(ResourceStockState stock, ExtractionOwnerState owner) { this(stock, owner, Optional.empty()); }
        private Selection(ResourceStockState stock, ExtractionOwnerState owner, Optional<SubjectId> continuingActor) {
            this.stock = stock; this.owner = owner;
            selected = read(stock, owner).stream().sorted(Comparator.comparing(SourceProductionRequest::id))
                    .flatMap(request -> ((MiningProductionWitness) request.witness()).prefix(request.quantity()).stream().map(target -> new Bound(request, target))).toList();
            occupied = owner.jobs().values().stream().filter(job -> continuingActor.filter(job.actor()::equals).isEmpty())
                    .flatMap(job -> job.work().stream()).map(MiningJob.Work::site).collect(java.util.stream.Collectors.toSet());
        }
        public Optional<List<OwnedMiningWork.Candidate>> advance() { return advance(PreparationSliceBudget.bounded(Integer.MAX_VALUE)); }
        public Optional<List<OwnedMiningWork.Candidate>> advance(PreparationSliceBudget budget) {
            while (cursor < selected.size() && budget.tryAcquire()) {
                var bound = selected.get(cursor++); var quote = (MiningProductionWitness) bound.request().witness(); var target = bound.target();
                var source = owner.sources().get(target.key().site());
                if (source == null || occupied.contains(target.key().site()) || produced(target.key(), quote.cuts().get(target.key()), owner, stock)
                        || !available(target.key(), quote.cuts().get(target.key()), owner)) continue;
                var ready = readyBySite.computeIfAbsent(target.key().site(), ignored -> source.deposit().available(Set.of()).stream()
                        .map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet()));
                for (var key : target.required()) if (ready.contains(key.cell()) && available(key, quote.cuts().get(key), owner) && seen.add(key)) {
                    long work = target.required().stream().map(quote.cuts()::get).mapToLong(cut -> Math.addExact(cut.workTicks(), cut.travelTicks())).sum();
                    candidates.add(new OwnedMiningWork.Candidate(source, source.deposit().site().layout().require(key.cell()), work, target.key().cell()));
                }
            }
            return cursor == selected.size() ? Optional.of(List.copyOf(candidates)) : Optional.empty();
        }
        /** Only these exact tools can bind this target's selected cut. Worker
         * readiness, tool custody and physical admission must still be checked. */
        public Set<SubjectId> quotedTools(OwnedMiningWork.Candidate candidate) {
            var site = candidate.source().deposit().site().id();
            var key = new MiningProductionWitness.Key(site, candidate.cell().id());
            var targetKey = new MiningProductionWitness.Key(site, candidate.targetCell());
            var tools = new TreeSet<SubjectId>();
            for (var bound : selected) {
                if (!bound.target().key().equals(targetKey) || !bound.target().required().contains(key)) continue;
                var quote = (MiningProductionWitness) bound.request().witness();
                tools.add(quote.cuts().get(key).tool());
            }
            return Collections.unmodifiableSet(tools);
        }
        public Optional<SourceProductionRequest.Use> bind(ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules,
                SubjectId site, long cell, long targetCell) {
            return bind(worker, tool, rules, site, cell, targetCell, cut -> cut.tool().equals(tool.id()));
        }
        private Optional<SourceProductionRequest.Use> bind(ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules,
                SubjectId site, long cell, long targetCell, java.util.function.Predicate<MiningProductionWitness.Cut> toolBinding) {
            var key = new MiningProductionWitness.Key(site, cell);
            for (var bound : selected) if (bound.target().key().equals(new MiningProductionWitness.Key(site, targetCell)) && bound.target().required().contains(key)) {
                var quote = (MiningProductionWitness) bound.request().witness(); var cut = quote.cuts().get(key);
                if (quote.labourCapacity().containsKey(worker.id().value()) && worker.settlementId().equals(owner.owner().subject())
                        && toolBinding.test(cut) && available(key, cut, owner)
                        && !produced(bound.target().key(), quote.cuts().get(bound.target().key()), owner, stock)
                        && rules.tools().serviceable(tool, cut.material().toolRequirement())
                        && worker.capability(rules.workCatalog().require(cut.material().before().kind(), WorkOperation.EXTRACT).capability()) > 0)
                    return Optional.of(bound.request().use());
            }
            return Optional.empty();
        }
    }
    public static Optional<SourceProductionRequest.Use> bind(MiningJob.Work work, ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules,
            ResourceStockState stock, ExtractionOwnerState owner) {
        if (work.sourceUse().isEmpty()) return Optional.empty();
        return new Selection(stock, owner).bind(worker, tool, rules, work.site(), work.cell(), work.targetCell())
                .filter(use -> use.producer().equals(work.sourceUse().orElseThrow().producer()) && use.process().equals(work.sourceUse().orElseThrow().process()));
    }
    public record Following(ExtractionLayout.Cell cell, long target, SourceProductionRequest.Use use) { }
    public static Optional<Following> following(FrontierRuleset rules, ExtractionOwnerState owner, MiningJob job,
            ResourceStockState stock, ResidentProfile worker, ExactItemStack tool, boolean freePocket, List<ExactEquipmentState> equipment) {
        var prior = job.work().orElseThrow(); var carried = prior.execution().orElseThrow().cargo().map(MiningJob.Cargo::part);
        var source = owner.sources().get(prior.site());
        boolean targetComplete = source != null && source.deposit().cells().get(prior.targetCell()).extractionOperation().isPresent();
        var selection = new Selection(stock, owner, Optional.of(job.actor()));
        var support = new MiningToolSupport(owner, stock, rules, equipment);
        for (var candidate : selection.advance(PreparationSliceBudget.inline()).orElseThrow()) {
            var cell = candidate.cell(); var output = cell.definition().coldOutput();
            if (!candidate.source().deposit().site().id().equals(prior.site())) continue;
            boolean sameTarget = candidate.targetCell() == prior.targetCell();
            if (!targetComplete && !sameTarget) continue;
            if (!sameTarget && (carried.isEmpty() || !cell.workstation().equals(prior.station()) || output.size() != 1
                    || !output.getFirst().itemKind().equals(carried.orElseThrow().itemKind())
                    || output.getFirst().quantity() > 64 - carried.orElseThrow().quantity())) continue;
            if (!output.isEmpty() && carried.isEmpty() && !freePocket) continue;
            var key = new MiningProductionWitness.Key(prior.site(), cell.id());
            var use = selection.bind(worker, tool, rules, prior.site(), cell.id(), candidate.targetCell(),
                    cut -> cut.tool().equals(tool.id()) || support.allows(key, cut, tool));
            if (use.isPresent()) return Optional.of(new Following(cell, candidate.targetCell(), use.orElseThrow()));
        }
        return Optional.empty();
    }
    public static Map<String, Long> constrain(List<SourceProductionRequest> requests, ResourceStockState stock, ExtractionOwnerState owner, Map<String, Long> allowances) {
        var result = new HashMap<>(allowances);
        for (var request : requests) if (request.witness() instanceof MiningProductionWitness && request.witness().producer().equals(owner.owner()))
            result.computeIfPresent(request.witness().process(), (ignored, count) -> Math.min(count, progress(request, stock, owner).remainingBatches()));
        return Map.copyOf(result);
    }
    public static boolean needsRenewal(List<SourceProductionRequest> requests, ResourceStockState stock, ExtractionOwnerState owner, Map<String, Long> needed) {
        return requests.stream().filter(request -> request.witness() instanceof MiningProductionWitness && request.witness().producer().equals(owner.owner())
                && needed.getOrDefault(request.witness().item(), 0L) > 0).anyMatch(request -> {
                    var progress = progress(request, stock, owner); return progress.remainingBatches() == 0
                            || progress.availableBatches() + progress.awaitingAdmission() < progress.remainingBatches();
                });
    }
    public static List<SourceWorkPerformance> performance(SourceProductionRequest request, ExtractionOwnerState owner,
            FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var witness = (MiningProductionWitness) request.witness();
        var people = new HashMap<SubjectId, ResidentProfile>(); workers.forEach(person -> people.put(person.id(), person));
        var tools = new HashMap<SubjectId, ExactEquipmentState>(); equipment.forEach(tool -> tools.put(tool.owner().subject(), tool));
        var result = new ArrayList<SourceWorkPerformance>();
        for (var job : owner.jobs().values()) {
            if (job.work().isEmpty() || job.work().orElseThrow().progress().complete() || switch (job.phase()) {
                case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_FACE, WORK -> false;
                default -> true;
            }) continue;
            var work = job.work().orElseThrow();
            if (work.sourceUse().isEmpty()) continue;
            var key = new MiningProductionWitness.Key(work.site(), work.cell());
            var cut = witness.cuts().get(key); var use = work.sourceUse().orElseThrow();
            if (cut == null || witness.prefix(request.quantity()).stream().noneMatch(target -> target.required().contains(key))
                    || !use.equals(request.use()) && cut.continuation().filter(use::equals).isEmpty()) continue;
            var person = people.get(job.actor()); var tool = tools.get(job.toolClaim().target().subject());
            if (cut == null || person == null || tool == null || tool.nativePending() || tool.currentItem().isEmpty()
                    || !rules.tools().serviceable(tool.item(), cut.material().toolRequirement())) continue;
            result.add(new SourceWorkPerformance(person.id(), tool.item().id(), MiningWorkEstimate.rate(rules, person, tool.item(), cut.material()), cut.minimumRate()));
        }
        return List.copyOf(result);
    }
    public enum SupportChange { TOOL_CAPACITY_LOST, DEPLETED, PRODUCTIVE_RATE_CHANGED }
    public static Optional<SupportChange> supportChange(ExtractionOwnerState owner, ResourceStockState stock,
            FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var structural = supportChange(owner, stock, rules, equipment);
        if (structural.isPresent()) return structural;
        return read(stock, owner).stream().filter(request -> progress(request, stock, owner).remainingBatches() > 0)
                .flatMap(request -> performance(request, owner, rules, equipment, workers).stream()).anyMatch(SourceWorkPerformance::slower)
                ? Optional.of(SupportChange.PRODUCTIVE_RATE_CHANGED) : Optional.empty();
    }
    public static Optional<SupportChange> supportChange(ExtractionOwnerState owner, ResourceStockState stock,
            FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        for (var request : read(stock, owner)) {
            var progress = progress(request, stock, owner);
            if (progress.availableBatches() + progress.awaitingAdmission() < progress.remainingBatches()) return Optional.of(SupportChange.DEPLETED);
        }
        return new MiningToolSupport(owner, stock, rules, equipment).impaired() ? Optional.of(SupportChange.TOOL_CAPACITY_LOST) : Optional.empty();
    }
}

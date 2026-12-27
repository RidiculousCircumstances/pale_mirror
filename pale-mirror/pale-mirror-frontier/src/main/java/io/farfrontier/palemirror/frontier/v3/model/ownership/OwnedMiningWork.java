package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.function.ToLongFunction;
import java.util.function.Predicate;
import java.util.*;

/** Mining supplies exact extraction data to the shared item/stock owners.
 * Planning credits nothing; the owning continuation retains actual completion. */
public final class OwnedMiningWork {
    private OwnedMiningWork() { }
    public record Candidate(ExtractionOwnerState.Source source, ExtractionLayout.Cell cell, long projectWorkTicks, long targetCell) { }
    public static boolean eligible(FrontierRuleset rules, ExtractionOwnerState mines, SettlementEconomyState economy,
            SettlementActivityState household, ResidentAuthorityState authority, boolean bodyAvailable, long tick) {
        return bodyAvailable && authority.alive()
                && economy.permissions().permits(ResidentWorkKind.EXTRACTION, authority.owner().subject())
                && authority.current().isEmpty() && authority.pending().isEmpty() && authority.continuations().isEmpty()
                && !mines.jobs().containsKey(authority.owner().subject())
                && OrdinaryWorkReadiness.admission(rules, household, authority.profile().orElseThrow(), tick).permitted();
    }

    /** A route-checked proposal only. Authority and exact custody still decide independently. */
    public static MiningJob proposal(FrontierRuleset rules, ExtractionOwnerState mines, ResidentAuthorityState authority,
            ExactEquipmentState item, Candidate selected, SourceProductionRequest.Use sourceUse, ShipmentEndpoint endpoint,
            ShipmentEndpoint returnEndpoint, InventoryCustody.ContainerSlot returnSlot, SurfaceAnchor departure, long tick) {
        var controller = mines.owner(); var acquire = new ResidentAuthorityChange.Acquire(authority.owner(),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, authority.acceptedSequences().getOrDefault(controller, 0L) + 1),
                authority.generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, mines.jobId(mines.workSequence() + 1),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var claim = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                item.acceptedSequences().getOrDefault(controller, 0L) + 1), item.revision(), item.item(), acquire, endpoint);
        var work = MiningJob.prepare(selected.source(), selected.cell(), selected.targetCell(), acquire.successor(), acquire.successor().activityOwnerId(), rules, tick).source(sourceUse);
        return new MiningJob(acquire, MiningJob.Phase.ADMITTING, claim, returnEndpoint, returnSlot, Optional.empty(), Optional.of(work),
                Optional.empty(), Optional.empty(), departure, Optional.empty(), 1, tick);
    }

    /** The source and capacity image must be from the same generation.
     * A storage claim is still required before the equipment may change hands. */
    public static Optional<ColdEquipmentUse.Prepared> coldTool(MiningJob job, ResidentAuthorityState.Grant grant,
            ExactEquipmentState item, OwnedWorkEffect.ColdResult actor, ResourceStockState stock,
            ColdContainerCapacity capacity, ContainerExactImage exact) {
        boolean taking = job.phase() == MiningJob.Phase.TAKE_TOOL;
        var endpoint = taking ? job.toolClaim().source() : job.toolReturn();
        var source = capacity.source();
        var slots = new ArrayList<Integer>();
        if (taking && item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())) slots.add(slot.slot());
        else if (!taking) {
            var sections = new HashSet<ContainerSectionId>();
            for (int slot = 0; slot < capacity.layout().capacity(); slot++) if (!exact.slots().containsKey(slot)
                    && sections.add(capacity.layout().sectionAt(slot))) slots.add(slot);
        }
        for (var slot : slots) {
            var claim = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                    job.actor(), item.item(), taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, slot, capacity, exact, endpoint);
            var request = new ColdEquipmentUse.Prepared(item.owner(), new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER,
                    item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1), item.revision(), job.toolClaim().operation(), grant, actor.actor(), actor.vacancy(), claim);
            try { request.source().requireCapacity(stock.resources()); return Optional.of(request); } catch (IllegalArgumentException full) { /* Another declared compartment may fit. */ }
        }
        return Optional.empty();
    }

    public static boolean needed(ExtractionDeposit deposit, Map<String, Long> missing) {
        return !neededCuts(deposit, missing).isEmpty();
    }
    static Set<Long> neededCuts(ExtractionDeposit deposit, Map<String, Long> missing) {
        if (missing.isEmpty()) return Set.of();
        var layout = deposit.site().layout(); var required = new HashSet<Long>();
        for (var material : layout.materialCells().entrySet()) {
            if (material.getKey().coldOutput().stream().noneMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0)) continue;
            for (long cell : material.getValue()) required.addAll(deposit.remainingCuts(cell));
        }
        return required;
    }
    /** Synchronous domain entry; native preparation uses the retained cursor. */
    public static List<Candidate> candidates(FrontierRuleset rules, ExtractionOwnerState state,
            Map<String, Long> missing, ToLongFunction<ExtractionLayout.Cell> travel, List<ExactItemStack> tools) {
        return new CandidateSelection(rules, state, missing, travel, tools).advance(PreparationSliceBudget.inline()).orElseThrow();
    }
    /** Rank the complete path to wanted output, then expose its ready cuts.
     * Each target is a checkpoint on the existing owner-preparation CPU grant. */
    public static final class CandidateSelection {
        private record Cut(SubjectId site, long cell) { }
        private final Iterator<ExtractionOwnerState.Source> sources;
        private final Map<String, Long> missing;
        private final ToLongFunction<ExtractionLayout.Cell> labour;
        private final ToolBudget tools;
        private final Map<SubjectId, ExtractionOwnerState.Source> bySite = new HashMap<>();
        private final Map<SubjectId, Set<Long>> ready = new HashMap<>();
        private final List<Prospect> prospects = new ArrayList<>();
        private ExtractionOwnerState.Source current;
        private Iterator<ExtractionLayout.Cell> targets = Collections.emptyIterator();
        private List<Candidate> result;
        public CandidateSelection(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> missing,
                ToLongFunction<ExtractionLayout.Cell> travel, List<ExactItemStack> availableTools) {
            this.missing = Map.copyOf(missing); labour = cutLabour(rules, travel);
            tools = new ToolBudget(rules, state.owner().subject(), availableTools,
                    state.sources().values().stream().map(ExtractionOwnerState.Source::deposit).toList(), List.of(), travel);
            var occupied = state.jobs().values().stream().flatMap(job -> job.work().stream()).map(MiningJob.Work::site).collect(java.util.stream.Collectors.toSet());
            sources = state.sources().values().stream().filter(source -> !occupied.contains(source.deposit().site().id()))
                    .sorted(Comparator.comparing(source -> source.deposit().site().id())).iterator();
        }
        public Optional<List<Candidate>> advance() { return advance(PreparationSliceBudget.bounded(Integer.MAX_VALUE)); }
        public Optional<List<Candidate>> advance(PreparationSliceBudget budget) {
            if (result != null) return Optional.of(result);
            while (budget.tryAcquire()) {
                if (targets.hasNext()) {
                    var target = targets.next(); var deposit = current.deposit();
                    var cuts = deposit.remainingCuts(target.id()).stream().map(deposit.site().layout()::require).toList();
                    if (!cuts.isEmpty() && tools.assign(cuts, tools.usable).isPresent()) prospects.add(new Prospect(new Workfront(deposit.site().id(), target.workstation()), target.id(),
                            cuts, cuts.stream().mapToLong(labour).reduce(0L, Math::addExact)));
                } else if (sources.hasNext()) {
                    current = sources.next(); var deposit = current.deposit(); var layout = deposit.site().layout();
                    bySite.put(deposit.site().id(), current);
                    ready.put(deposit.site().id(), deposit.available(Set.of()).stream().map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet()));
                    targets = layout.materialCells().entrySet().stream()
                            .filter(entry -> entry.getKey().coldOutput().stream().anyMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0))
                            .flatMap(entry -> entry.getValue().stream()).sorted().map(layout::require).iterator();
                } else {
                    var ordered = new LinkedHashMap<Cut, Candidate>();
                    for (var prospect : prospects.stream().sorted(projectOrder(prospects)).toList())
                        for (var cut : prospect.cuts().stream().sorted(Comparator.comparingLong(ExtractionLayout.Cell::id)).toList())
                            if (ready.get(prospect.site()).contains(cut.id())) ordered.putIfAbsent(new Cut(prospect.site(), cut.id()),
                                    new Candidate(bySite.get(prospect.site()), cut, prospect.labour(), prospect.cell()));
                    result = List.copyOf(ordered.values()); return Optional.of(result);
                }
            }
            return Optional.empty();
        }
    }
    /** Shared forecast/admission distance model, over immutable owner facts. */
    public static ToLongFunction<ExtractionLayout.Cell> travelEstimate(FrontierRuleset rules, SubjectId home, BlockPosition origin,
            ResourceStockState stock, List<ContainerRecord> stores) {
        var receivers = new HashMap<String, List<BlockPosition>>();
        return cell -> {
            var face = cell.workstation().support(); long inward = origin.manhattanDistance(face);
            long outward = cell.definition().coldOutput().stream().flatMap(output -> receivers.computeIfAbsent(output.itemKind(), item ->
                    stores.stream().filter(store -> ResourceStorageSelection.permits(store, home, item,
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                        .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id())).filter(ResourceStockSource::available).isPresent())
                        .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList()).stream())
                    .mapToLong(face::manhattanDistance).min().orElse(inward);
            return Math.multiplyExact(Math.addExact(inward, outward), rules.resourceHarvestColdTravelTicksPerEdge());
        };
    }
    private static ToLongFunction<ExtractionLayout.Cell> cutLabour(FrontierRuleset rules, ToLongFunction<ExtractionLayout.Cell> travel) {
        var durations = new HashMap<BlockExtraction.Definition, Long>();
        return cell -> Math.addExact(travel.applyAsLong(cell), durations.computeIfAbsent(cell.definition(), definition ->
                rules.workCatalog().require(definition.before().kind(), WorkOperation.EXTRACT).workUnits()));
    }
    private static Comparator<Prospect> projectOrder(Collection<Prospect> prospects) {
        var first = new HashMap<Workfront, Long>();
        prospects.forEach(prospect -> first.merge(prospect.front(), prospect.labour(), Math::min));
        return Comparator.comparingLong((Prospect prospect) -> first.get(prospect.front())).thenComparingLong(Prospect::labour)
                .thenComparing(Prospect::site).thenComparingInt(p -> p.front().station().x())
                .thenComparingInt(p -> p.front().station().z()).thenComparingInt(p -> p.front().station().y()).thenComparingLong(Prospect::cell);
    }
    /** The walking a forecast charges for each cut. A miner goes out once per tool and cuts block after block until
     * the declared lot is in the pockets. Rules without common work keep a whole walk from home for every block. */
    private static final class Visits {
        private record Stop(SubjectId site, ExtractionLayout.Cell cell, int carried) { }
        private final FrontierRuleset rules;
        private final ToLongFunction<ExtractionLayout.Cell> travel;
        private final Map<String, Stop> byTool = new HashMap<>();
        Visits(FrontierRuleset rules, ToLongFunction<ExtractionLayout.Cell> travel) { this.rules = rules; this.travel = travel; }
        /** A lot of zero does not limit the visit. */
        long journey(SubjectId site, String tool, ExtractionLayout.Cell cell, int items, int lot) {
            long trip = travel.applyAsLong(cell);
            if (rules.labour().commonWork().isEmpty()) return trip;
            var prior = byTool.get(tool);
            long step = prior == null || !Objects.equals(prior.site(), site) || lot > 0 && prior.carried() + items > lot ? trip
                    : Math.min(trip, Math.multiplyExact(prior.cell().workstation().manhattanDistance(cell.workstation()),
                            rules.resourceHarvestColdTravelTicksPerEdge()));
            byTool.put(tool, new Stop(site, cell, step == trip ? items : prior.carried() + items));
            return step;
        }
    }
    /** One indivisible cut uses one exact item. Forecast prefixes and new
     * worker admission share this check; spare wear fragments cannot combine. */
    private static final class ToolBudget {
        final Map<String, Long> usable = new TreeMap<>();
        final Map<ToolRequirement, List<String>> availability = new HashMap<>();
        final Map<String, Long> versatility = new HashMap<>();
        private final Map<String, ExactItemStack> exact = new TreeMap<>();
        private final FrontierRuleset rules;
        private final List<ResidentProfile> workers;
        private final Map<String, Map<BlockExtraction.Definition, Integer>> rates = new HashMap<>();
        private final ToLongFunction<ExtractionLayout.Cell> travel;
        private record Assignment(Map<String, Long> spent, Map<Long, String> cells) { }
        ToolBudget(FrontierRuleset rules, SubjectId home, List<ExactItemStack> tools, List<ExtractionDeposit> deposits,
                List<ResidentProfile> workers, ToLongFunction<ExtractionLayout.Cell> travel) {
            this.rules = rules; this.workers = List.copyOf(workers); this.travel = travel;
            for (var tool : tools) {
                if (!tool.economicOwnerId().equals(home)) continue;
                var definition = rules.tools().definitions().get(tool.itemKind());
                if (definition == null) continue;
                long left = Math.max(0, tool.condition().remaining() - definition.maintenanceReserve());
                if (left == 0) continue;
                if (exact.putIfAbsent(tool.id().value(), tool) != null) throw new IllegalArgumentException("duplicate mining tool");
                usable.put(tool.id().value(), left);
            }
            deposits.stream().flatMap(deposit -> deposit.site().layout().materialCells().keySet().stream())
                    .map(BlockExtraction.Definition::toolRequirement).distinct().forEach(requirement -> availability.put(requirement,
                        exact.entrySet().stream().filter(entry -> rules.tools().serviceable(entry.getValue(), requirement)
                                && usable.get(entry.getKey()) >= requirement.wear()).map(Map.Entry::getKey).toList()));
            availability.values().forEach(pool -> pool.forEach(id -> versatility.merge(id, 1L, Math::addExact)));
        }
        int rate(ExtractionLayout.Cell cell, String tool) {
            return rates.computeIfAbsent(tool, ignored -> new HashMap<>()).computeIfAbsent(cell.definition(),
                    material -> MiningWorkEstimate.minimumRate(rules, workers, exact.get(tool), material));
        }
        long work(ExtractionLayout.Cell cell, String tool, long completed) { return MiningWorkEstimate.duration(rules, cell.definition(), rate(cell, tool), completed); }
        long cost(List<ExtractionLayout.Cell> cuts, Assignment assignment) {
            var visits = new Visits(rules, travel);
            return cuts.stream().mapToLong(cell -> Math.addExact(visits.journey(null, assignment.cells().get(cell.id()), cell, 0, 0),
                    work(cell, assignment.cells().get(cell.id()), 0))).reduce(0, Math::addExact);
        }
        Optional<Assignment> assign(List<ExtractionLayout.Cell> cuts, Map<String, Long> remaining) {
            return assign(cuts, remaining, Map.of());
        }
        /** One tool for the whole path saves the walk home to exchange it. Keep
         * the specialised tools when slower digging would cost more than that. */
        Optional<Assignment> assign(List<ExtractionLayout.Cell> cuts, Map<String, Long> remaining, Map<Long, String> retained) {
            var split = specialised(cuts, remaining, retained);
            if (split.isPresent() && split.orElseThrow().spent().size() < 2) return split;
            var requirements = cuts.stream().map(cut -> cut.definition().toolRequirement()).collect(java.util.stream.Collectors.toSet());
            if (requirements.size() < 2) return split;
            long wear = cuts.stream().mapToLong(cut -> cut.definition().toolRequirement().wear()).sum();
            var single = availability.getOrDefault(requirements.iterator().next(), List.of()).stream()
                    .filter(id -> remaining.get(id) >= wear)
                    .filter(id -> requirements.stream().allMatch(requirement -> availability.getOrDefault(requirement, List.of()).contains(id)))
                    .filter(id -> cuts.stream().allMatch(cut -> !retained.containsKey(cut.id()) || retained.get(cut.id()).equals(id)))
                    .min(Comparator.<String>comparingLong(id -> labour(cuts, cut -> id))
                            .thenComparing(Comparator.<String>comparingLong(remaining::get).reversed()).thenComparing(Comparator.naturalOrder()));
            if (single.isEmpty()) return split;
            var tool = single.orElseThrow();
            if (split.isPresent()) {
                var cells = split.orElseThrow().cells();
                if (labour(cuts, cut -> tool) > Math.addExact(labour(cuts, cut -> cells.get(cut.id())), travel.applyAsLong(cuts.getLast()))) return split;
            }
            return Optional.of(new Assignment(Map.of(tool, wear), cuts.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    ExtractionLayout.Cell::id, cut -> tool))));
        }
        private long labour(List<ExtractionLayout.Cell> cuts, java.util.function.Function<ExtractionLayout.Cell, String> tool) {
            return cuts.stream().mapToLong(cut -> work(cut, tool.apply(cut), 0)).reduce(0, Math::addExact);
        }
        private Optional<Assignment> specialised(List<ExtractionLayout.Cell> cuts, Map<String, Long> remaining, Map<Long, String> retained) {
            var trial = new HashMap<>(remaining); var assigned = new HashMap<String, Long>(); var cells = new HashMap<Long, String>();
            for (var cut : cuts) {
                var requirement = cut.definition().toolRequirement();
                var chosen = availability.getOrDefault(requirement, List.of()).stream().filter(id -> trial.get(id) >= requirement.wear())
                        .filter(id -> !retained.containsKey(cut.id()) || retained.get(cut.id()).equals(id))
                        .min(Comparator.<String>comparingLong(versatility::get)
                                .thenComparing(Comparator.<String>comparingLong(trial::get).reversed()).thenComparing(Comparator.naturalOrder()));
                if (chosen.isEmpty()) return Optional.empty();
                trial.merge(chosen.orElseThrow(), -(long) requirement.wear(), Math::addExact);
                assigned.merge(chosen.orElseThrow(), (long) requirement.wear(), Math::addExact);
                cells.put(cut.id(), chosen.orElseThrow());
            }
            return Optional.of(new Assignment(Map.copyOf(assigned), Map.copyOf(cells)));
        }
    }
    /** Retain the admitted productive target across clearance cuts. Once it
     * completes, batch only ready same-product cuts at the same contact, as
     * forecast by capacity(); do not open another project to keep this tool. */
    public record NextCut(ExtractionLayout.Cell cell, long targetCell) { }
    public static Optional<NextCut> followingCut(FrontierRuleset rules, MiningJob.Work finished,
            ExtractionOwnerState.Source source, ExactItemStack tool, boolean freePocket, Map<String, Long> missing) {
        var deposit = source.deposit(); var layout = deposit.site().layout();
        var target = layout.require(finished.targetCell());
        if (target.definition().coldOutput().stream().noneMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0)) return Optional.empty();
        var carried = finished.execution().orElseThrow().cargo().map(MiningJob.Cargo::part);
        boolean completed = deposit.cells().get(target.id()).disposition() == ExtractionDeposit.Disposition.EXTRACTED;
        var remaining = deposit.remainingCuts(target.id());
        ExtractionLayout.Cell selected = null; long distance = Long.MAX_VALUE;
        for (var cell : deposit.available(Set.of())) {
            if (!rules.tools().serviceable(tool, cell.definition().toolRequirement())) continue;
            var output = cell.definition().coldOutput();
            if (completed) {
                if (carried.isEmpty() || !sameProductAt(cell, new Workfront(finished.site(), finished.station()), carried.orElseThrow().itemKind())
                        || output.getFirst().quantity() > 64 - carried.orElseThrow().quantity()
                        || missing.getOrDefault(output.getFirst().itemKind(), 0L) <= 0) continue;
            } else if (!remaining.contains(cell.id()) || !(output.isEmpty()
                    || (carried.isPresent() || freePocket) && output.size() == 1 && output.getFirst().quantity() <= 64)) continue;
            long next = finished.station().manhattanDistance(cell.workstation());
            if (next < distance || next == distance && (selected == null || cell.id() < selected.id())) {
                selected = cell; distance = next;
            }
        }
        return selected == null ? Optional.empty() : Optional.of(new NextCut(selected, completed ? selected.id() : finished.targetCell()));
    }
    /** The owner retains the next cut while incompatible cargo is unloaded.
     * Cleanup without work, a changed source/tool or revoked work permission is
     * not a promise to continue the selected project. */
    public static boolean canResumeAfterDeposit(FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            SettlementEconomyState economy, ExactEquipmentState tool) {
        var next = job.work().orElse(null);
        return next != null && next.execution().isEmpty() && next.completed().isEmpty() && job.toolRequest().isEmpty()
                && economy.permissions().permits(ResidentWorkKind.EXTRACTION, job.actor())
                && state.sources().containsKey(next.site()) && next.matchesCurrent(state.sources().get(next.site()))
                && tool != null && !tool.retired() && !tool.nativePending()
                && tool.reservation().equals(Optional.of(job.toolClaim())) && tool.item().custody().equals(new InventoryCustody.Actor(job.actor()))
                && rules.tools().serviceable(tool.item(), next.extraction().definition().toolRequirement());
    }
    /** Pure acknowledgement decision shared by the live owner and edge checks. */
    public static MiningJob acknowledged(FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            ExactEquipmentState tool, ResourceStockState stock, Optional<ResidentProfile> worker, List<ExactEquipmentState> equipment, long tick) {
        var prior = job.work().orElseThrow(); var source = state.sources().get(prior.site());
        if (source != null && tool != null && !tool.retired() && !tool.nativePending() && tool.reservation().equals(Optional.of(job.toolClaim()))) {
            var cell = stock == null ? Optional.<MiningProductionRequests.Following>empty() : worker.flatMap(person ->
                    MiningProductionRequests.following(rules, state, job, stock, person, tool.item(), equipment));
            if (cell.isPresent()) {
                var selected = cell.orElseThrow(); var next = selected.cell();
                var work = MiningJob.prepare(source, next, selected.target(), job.admission().successor(), job.id(), rules, tick).source(selected.use());
                var output = next.definition().coldOutput();
                boolean fits = output.isEmpty() || output.size() == 1 && job.cargoAccount(stock.resources(), output.getFirst()).isPresent();
                return job.transition(fits ? MiningJob.Phase.TO_FACE : MiningJob.Phase.DRAIN,
                        Optional.empty(), Optional.of(work), job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), tick);
            }
            var opening = stock == null ? Optional.<ExtractionLayout.Cell>empty() : openingCut(rules, job, source, tool.item(), stock.resources());
            if (opening.isPresent()) {
                var work = MiningJob.prepare(source, opening.orElseThrow(), prior.targetCell(), job.admission().successor(), job.id(), rules, tick);
                return job.transition(MiningJob.Phase.TO_FACE, Optional.empty(),
                        Optional.of(prior.sourceUse().isPresent() ? work.source(prior.sourceUse().orElseThrow()) : work),
                        job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), tick);
            }
            var filling = stock == null ? Optional.<ExtractionLayout.Cell>empty() : fillingCut(rules, job, source, tool.item(), stock.resources());
            if (filling.isPresent()) {
                var cut = filling.orElseThrow();
                var work = MiningJob.prepare(source, cut, cut.id(), job.admission().successor(), job.id(), rules, tick);
                return job.transition(MiningJob.Phase.TO_FACE, Optional.empty(),
                        Optional.of(prior.sourceUse().isPresent() ? work.source(prior.sourceUse().orElseThrow()) : work),
                        job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), tick);
            }
        }
        return job.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.empty(),
                job.stock().flatMap(MiningJob::releaseStock), Optional.empty(), Optional.empty(), tick);
    }
    /** The order changed while the miner was still clearing rock in front of its ore. Under common work the
     * passage already begun is finished to that one ore, or the next visit walks here again for the same rock.
     * Only a worker with empty pockets continues; the ore itself ends this rule. */
    static Optional<ExtractionLayout.Cell> openingCut(FrontierRuleset rules, MiningJob job, ExtractionOwnerState.Source source,
            ExactItemStack tool, FungibleResourceLedger resources) {
        var prior = job.work().orElseThrow();
        if (rules.labour().commonWork().isEmpty() || !prior.extraction().output().isEmpty() || job.loadedCargo(resources).isPresent()) return Optional.empty();
        var ahead = source.deposit().remainingCuts(prior.targetCell());
        return source.deposit().available(Set.of()).stream()
                .filter(cell -> ahead.contains(cell.id()) && rules.tools().serviceable(tool, cell.definition().toolRequirement()))
                .min(Comparator.<ExtractionLayout.Cell>comparingLong(cell -> prior.station().manhattanDistance(cell.workstation()))
                        .thenComparingLong(ExtractionLayout.Cell::id));
    }
    /** The order is met, but the walk home is the same for one block as for a lot of them. A miner who holds
     * less than the declared lot cuts more of the same product in this mine; no other product or mine is opened. */
    static Optional<ExtractionLayout.Cell> fillingCut(FrontierRuleset rules, MiningJob job, ExtractionOwnerState.Source source,
            ExactItemStack tool, FungibleResourceLedger resources) {
        var prior = job.work().orElseThrow();
        if (prior.extraction().output().size() != 1) return Optional.empty();
        var product = prior.extraction().output().getFirst().itemKind();
        var lot = rules.goodsTrade().supplyPlanning().collectionLots().get(product);
        if (lot == null) return Optional.empty();
        int held = job.cargoAccounts().stream().map(resources.accounts()::get).filter(Objects::nonNull)
                .flatMap(account -> account.lotQuantities().entrySet().stream())
                .filter(entry -> resources.lots().get(entry.getKey()).itemKind().equals(product)).mapToInt(Map.Entry::getValue).sum();
        if (held == 0 || held >= lot) return Optional.empty();
        return source.deposit().available(Set.of()).stream()
                .filter(cell -> cell.definition().coldOutput().size() == 1
                        && cell.definition().coldOutput().getFirst().itemKind().equals(product)
                        && rules.tools().serviceable(tool, cell.definition().toolRequirement())
                        && job.cargoAccount(resources, cell.definition().coldOutput().getFirst()).isPresent())
                .min(Comparator.<ExtractionLayout.Cell>comparingLong(cell -> prior.station().manhattanDistance(cell.workstation()))
                        .thenComparingLong(ExtractionLayout.Cell::id));
    }
    private record Workfront(SubjectId site, SurfaceAnchor station) { }
    private record Prospect(Workfront front, long cell, List<ExtractionLayout.Cell> cuts, long labour) {
        SubjectId site() { return front.site(); }
    }
    private static boolean sameProductAt(ExtractionLayout.Cell cut, Workfront front, String item) {
        var output = cut.definition().coldOutput();
        return cut.workstation().equals(front.station()) && output.size() == 1 && output.getFirst().itemKind().equals(item);
    }
    private static void releaseBatch(int first, int completed, long labour,
            Map<String, Long> consumed, List<Map<String, Long>> prefixes,
            List<FiniteProductionCapacity.Limit> limits, List<SupplyPlanner.OutputRelease> releases,
            SettlementDailySchedule calendar, long tick) {
        if (first >= completed) return;
        var wear = Map.copyOf(consumed);
        // Even a request for one unit waits for this whole executable contact
        // visit. Its work and tool wear cannot be spent by another recipe.
        for (int i = first; i < completed; i++) {
            prefixes.set(i, wear); limits.set(i, new FiniteProductionCapacity.Limit(i + 1, labour));
        }
        // Labour and wear remain active-work prefixes. Only availability is
        // projected onto the same WORK/FREE calendar used by execution.
        long after = Math.subtractExact(calendar.workCompletionTick(tick, labour), tick);
        if (!releases.isEmpty() && releases.getLast().afterTicks() == after) releases.removeLast();
        releases.add(new SupplyPlanner.OutputRelease(after, completed));
    }

    public record Capacity(List<SupplyPlanner.Process> processes, Map<String, Long> wearExpenses, Map<String, MiningProductionWitness> witnesses) {
        public Capacity(List<SupplyPlanner.Process> processes, Map<String, Long> wearExpenses) { this(processes, wearExpenses, Map.of()); }
        public Capacity { processes = List.copyOf(processes); wearExpenses = Map.copyOf(wearExpenses); witnesses = Map.copyOf(witnesses); }
    }

    /** Outstanding prerequisite cuts are shared within a known lot at one site.
     * The first receipt still allows for all the work needed to reach its ore. */
    public static Capacity capacity(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, long tick) {
        return capacity(rules, state, labour, travel, wearPrice, tools, List.of(), tick);
    }
    public static Capacity capacity(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, List<ResidentProfile> workers, long tick) {
        return capacity(rules, state, state.sources().values().stream().map(ExtractionOwnerState.Source::deposit).toList(),
                labour, travel, wearPrice, tools, workers, cell -> true, tick, false);
    }
    /** The economic planner can pay for the next deferred visit. Current
     * extraction and source discovery still see the physical prefix only. */
    public static Capacity planningCapacity(FrontierRuleset rules, ExtractionOwnerState state, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, List<ResidentProfile> workers, long tick) {
        return capacity(rules, state, state.sources().values().stream().map(ExtractionOwnerState.Source::deposit).toList(),
                labour, travel, wearPrice, tools, workers, cell -> true, tick, true);
    }
    public static Capacity opportunityCapacity(FrontierRuleset rules, ExtractionOwnerState state, MiningSourceOpportunity opportunity,
            Map<String, Long> labour, ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, long tick) {
        return opportunityCapacity(rules, state, opportunity, labour, travel, wearPrice, tools, List.of(), tick);
    }
    public static Capacity opportunityCapacity(FrontierRuleset rules, ExtractionOwnerState state, MiningSourceOpportunity opportunity,
            Map<String, Long> labour, ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, List<ResidentProfile> workers, long tick) {
        var outputs = opportunity.addedOutputCells();
        var value = capacity(rules, state, List.of(opportunity.projected(state)), labour, travel, wearPrice,
                tools, workers, cell -> outputs.contains(cell.id()), tick, false);
        var processes = value.processes().stream().map(p -> new SupplyPlanner.Process(opportunity.processId(), p.product(),
                p.outputPerBatch(), p.inputs(), p.burnTicksPerBatch(), p.fuels(), p.availableFuelTicks(),
                p.firstOutputDelayTicks(), p.operationTicks(), p.maximumBatches(), p.labourTicksPerOperation(), p.labourCapacity(),
                p.recipesPerOperation(), p.releases(),
                Optional.of(p.finite().orElseThrow().and(new FiniteProductionCapacity(
                        Map.of("mineral-admission:" + state.owner().subject().value(), 1L),
                        List.of(new FiniteProductionCapacity.Limit(p.maximumBatches(), 1))))),
                p.labourLimits(), p.labourScopes())).toList();
        long wear = value.wearExpenses().values().stream().mapToLong(Long::longValue).max().orElse(0);
        var witnesses = new HashMap<String, MiningProductionWitness>();
        for (var process : processes) {
            var quote = value.witnesses().values().stream().filter(w -> w.item().equals(process.product())).findFirst().orElseThrow();
            witnesses.put(process.id(), quote.named(process.id(), process.finite().orElseThrow()));
        }
        return new Capacity(processes, processes.isEmpty() ? Map.of() : Map.of(opportunity.processId(), wear), witnesses);
    }
    private static Capacity capacity(FrontierRuleset rules, ExtractionOwnerState state, List<ExtractionDeposit> deposits, Map<String, Long> labour,
            ToLongFunction<ExtractionLayout.Cell> travel, ToLongFunction<ToolRequirement> wearPrice,
            List<ExactItemStack> tools, List<ResidentProfile> workers, Predicate<ExtractionLayout.Cell> outputAllowed, long tick, boolean quoteRecovery) {
        var home = state.owner().subject();
        if (tick < 0) throw new IllegalArgumentException("negative mining forecast tick");
        var calendar = SettlementDailySchedule.from(rules.residentLife());
        if (labour.isEmpty()) return new Capacity(List.of(), Map.of());
        var staffing = rules.labour().entries().get(ResidentWorkKind.EXTRACTION);
        if (staffing == null || staffing.targetWorkers() == 0) return new Capacity(List.of(), Map.of());
        long crewWork = labour.values().stream().sorted(Comparator.reverseOrder()).limit(staffing.targetWorkers())
                .reduce(0L, Math::addExact);
        var planning = rules.goodsTrade().supplyPlanning();
        var toolBudget = new ToolBudget(rules, home, tools, deposits, workers, travel);
        var usable = toolBudget.usable;
        var work = new HashMap<BlockExtraction.Definition, List<Prospect>>();
        var bySite = new HashMap<SubjectId, ExtractionDeposit>(); deposits.forEach(deposit -> bySite.put(deposit.site().id(), deposit));
        var retained = new HashMap<MiningProductionWitness.Key, MiningJob.Work>();
        state.jobs().values().forEach(job -> job.work().ifPresent(held -> retained.put(new MiningProductionWitness.Key(held.site(), held.cell()), held)));
        var retainedTools = new HashMap<SubjectId, Map<Long, String>>();
        state.jobs().values().forEach(job -> job.work().ifPresent(held -> retainedTools.computeIfAbsent(held.site(), ignored -> new HashMap<>())
                .put(held.cell(), job.toolClaim().target().subject().value())));
        for (var deposit : deposits.stream().sorted(Comparator.comparing(value -> value.site().id())).toList()) {
            var layout = deposit.site().layout();
            for (var material : layout.materialCells().entrySet()) {
                var outputs = material.getKey().coldOutput();
                if (outputs.size() != 1 || !planning.commodities().containsKey(outputs.getFirst().itemKind())) continue;
                for (long cell : material.getValue().stream().sorted().toList()) {
                    if (!outputAllowed.test(layout.require(cell))) continue;
                    var cuts = deposit.remainingWork(cell).stream().map(layout::require).toList();
                    var assigned = toolBudget.assign(cuts, usable, retainedTools.getOrDefault(deposit.site().id(), Map.of()));
                    if (cuts.isEmpty() || assigned.isEmpty()) continue;
                    work.computeIfAbsent(material.getKey(), ignored -> new ArrayList<>()).add(new Prospect(
                            new Workfront(deposit.site().id(), layout.require(cell).workstation()), cell,
                            cuts, toolBudget.cost(cuts, assigned.orElseThrow())));
                }
            }
        }
        var result = new ArrayList<SupplyPlanner.Process>();
        var expenses = new HashMap<String, Long>(); var quotes = new HashMap<String, MiningProductionWitness>();
        for (var entry : work.entrySet().stream().sorted(Comparator
                .comparing((Map.Entry<BlockExtraction.Definition, List<Prospect>> value) -> value.getKey().id())
                // Grass and dirt share one recipe id.
                .thenComparing(value -> value.getKey().toString())).toList()) {
            var material = entry.getKey(); var output = material.coldOutput().getFirst();
            var ordered = new ArrayList<>(entry.getValue().stream().sorted(projectOrder(entry.getValue())).toList());
            var paidCuts = new HashMap<SubjectId, Set<Long>>();
            long labourCost = 0, wear = 0, lastVisit = 1;
            var visits = new Visits(rules, travel);
            int lot = planning.collectionLots().getOrDefault(output.itemKind(), 64);
            Map<String, Long> remaining = new HashMap<>(usable);
            var consumed = new TreeMap<String, Long>();
            var prefixes = new ArrayList<Map<String, Long>>();
            var releases = new ArrayList<SupplyPlanner.OutputRelease>();
            var labourLimits = new ArrayList<FiniteProductionCapacity.Limit>();
            var selectedCuts = new HashMap<MiningProductionWitness.Key, MiningProductionWitness.Cut>();
            var selectedTargets = new ArrayList<MiningProductionWitness.Target>();
            int completed = 0, batchStart = 0, batchItems = 0; Workfront batchFront = null;
            // Preserve all initially feasible visits. Retry one unfunded
            // prospect at a separate contact, with the same grade/rate and
            // original finite wear curve. Only a new service event can pay
            // wear beyond the captured tool budget.
            Prospect deferred = null;
            int initial = ordered.size();
            for (int candidate = 0; candidate < initial || candidate == initial && deferred != null; candidate++) {
                boolean conditional = candidate == initial;
                if (conditional) ordered.add(deferred);
                var front = ordered.get(candidate).front();
                // Ready cuts at this contact precede another opening. This is
                // the same continuation allowed to a worker holding output.
                int selected = candidate;
                for (int next = candidate; next < ordered.size() && ordered.get(next).front().equals(front); next++) {
                    var choice = ordered.get(next); var paid = paidCuts.getOrDefault(choice.site(), Set.of());
                    if (choice.cuts().stream().filter(cut -> !paid.contains(cut.id())).allMatch(cut -> sameProductAt(cut, front, output.itemKind()))) {
                        selected = next; break;
                    }
                }
                Collections.swap(ordered, candidate, selected);
                var prospect = ordered.get(candidate);
                var previousCuts = paidCuts.getOrDefault(prospect.site(), Set.of());
                var newCuts = prospect.cuts().stream().filter(cut -> !previousCuts.contains(cut.id())).toList();
                var funded = toolBudget.assign(newCuts, conditional ? usable : remaining,
                        retainedTools.getOrDefault(prospect.site(), Map.of()));
                // A rejected prospect leaves both its opening and its tools
                // untouched for a later feasible prospect.
                if (funded.isEmpty()) {
                    if (quoteRecovery && deferred == null && newCuts.stream().noneMatch(cut -> retained.containsKey(
                            new MiningProductionWitness.Key(prospect.site(), cut.id())))) deferred = prospect;
                    continue;
                }
                if (conditional && (selectedCuts.size() + newCuts.size() > 4096 || completed >= 4096)) break;
                var assigned = funded.orElseThrow(); var trial = new HashMap<>(conditional ? usable : remaining);
                assigned.spent().forEach((id, units) -> trial.merge(id, -units, Math::addExact));
                boolean joins = !conditional && prospect.front().equals(batchFront) && batchItems + output.quantity() <= 64
                        && newCuts.stream().allMatch(cut -> sameProductAt(cut, prospect.front(), output.itemKind()));
                // The order cap must not invent a partial visit's release.
                // Finish its at-most-64-item cargo, then stop before a new visit.
                if (!joins && completed >= planning.maximumOrderItems()) break;
                if (!joins) {
                    releaseBatch(batchStart, completed, labourCost, consumed, prefixes, labourLimits, releases, calendar, tick);
                    batchStart = completed; batchItems = 0; batchFront = prospect.front();
                }
                remaining = trial;
                assigned.spent().forEach((id, units) -> consumed.merge(id, units, Math::addExact));
                var siteCuts = paidCuts.computeIfAbsent(prospect.site(), ignored -> new HashSet<>());
                for (var cut : newCuts) {
                    siteCuts.add(cut.id());
                    var key = new MiningProductionWitness.Key(prospect.site(), cut.id()); var tool = assigned.cells().get(cut.id());
                    var prior = retained.get(key); long paid = prior == null ? 0 : prior.progress().completedAt(tick);
                    int rate = toolBudget.rate(cut, tool);
                    if (prior != null && prior.progress().running()) rate = Math.min(rate, prior.progress().ratePermille());
                    long duration = MiningWorkEstimate.duration(rules, cut.definition(), rate, paid),
                            journey = visits.journey(prospect.site(), tool, cut, cut.id() == prospect.cell() ? output.quantity() : 0, lot);
                    labourCost = Math.addExact(labourCost, Math.addExact(duration, journey));
                    selectedCuts.put(key, new MiningProductionWitness.Cut(bySite.get(prospect.site()).cells().get(cut.id()).revision(),
                            cut.definition(), new SubjectId(tool), rate, duration, journey,
                            prior == null ? Optional.empty() : prior.sourceUse()));
                    var requirement = cut.definition().toolRequirement();
                    wear = Math.addExact(wear, Math.multiplyExact(wearPrice.applyAsLong(requirement), requirement.wear()));
                }
                selectedTargets.add(new MiningProductionWitness.Target(new MiningProductionWitness.Key(prospect.site(), prospect.cell()),
                        prospect.cuts().stream().map(cut -> new MiningProductionWitness.Key(prospect.site(), cut.id())).toList()));
                lastVisit = prospect.labour();
                prefixes.add(Map.copyOf(consumed));
                // The opening is charged only on its first dependent output.
                // Publish the same cumulative work as dated output and labour
                // requirements, including quantities between release points.
                completed++;
                batchItems += output.quantity();
                labourLimits.add(new FiniteProductionCapacity.Limit(completed, labourCost));
            }
            if (completed == 0) continue;
            releaseBatch(batchStart, completed, labourCost, consumed, prefixes, labourLimits, releases, calendar, tick);
            var requirements = new ArrayList<FiniteProductionCapacity.Requirement>();
            for (var id : consumed.keySet()) {
                var curve = new ArrayList<FiniteProductionCapacity.Limit>();
                for (int i = 0; i < prefixes.size(); i++) curve.add(new FiniteProductionCapacity.Limit(i + 1, prefixes.get(i).getOrDefault(id, 0L)));
                requirements.add(new FiniteProductionCapacity.Requirement(Map.of(id, usable.get(id)), curve));
            }
            // Different materials share the same finite extraction workforce.
            // Individual residents and tools remain separately constrained.
            requirements.add(new FiniteProductionCapacity.Requirement(Map.of("mining-crew-work:" + home.value(), crewWork), labourLimits));
            var finite = new FiniteProductionCapacity(requirements);
            long first = releases.getFirst().afterTicks();
            long labourPerBatch = Math.ceilDiv(labourCost, completed);
            long period = lastVisit;
            String id = "mining-capacity:" + home.value() + "/" + material.id();
            result.add(new SupplyPlanner.Process(id, output.itemKind(), output.quantity(), Map.of(), 0, Map.of(), 0,
                    first, period, completed, labourPerBatch, labour, 1, releases, Optional.of(finite), labourLimits));
            expenses.put(id, Math.ceilDiv(wear, completed));
            quotes.put(id, new MiningProductionWitness(state.owner(), id, output.itemKind(), output.quantity(), tick, labour,
                    selectedCuts, selectedTargets, releases, finite, Optional.empty()));
        }
        return new Capacity(result, expenses, quotes);
    }
    public static Optional<MiningJob.Execution> cold(FrontierRuleset rules, ExtractionOwnerState state, MiningJob job,
            ResidentAuthorityState.Grant grant, ExactEquipmentState tool, ResourceStockState stock, OwnedWorkEffect.ColdResult actor) {
        var work = job.work().orElseThrow(); var source = state.sources().get(work.site());
        if (source == null || source.surface().filter(value -> value.permitsCold(source.deposit())).isEmpty()
                || !actor.actor().body().location().supportingSurface().equals(work.station())
                || !actor.actor().body().owner().subject().equals(job.actor())) return Optional.empty();
        if (!work.matchesCurrent(source)) return Optional.empty();
        var ledger = stock.resources();
        if (!work.extraction().output().isEmpty()) {
            var held = job.cargoAccount(ledger, work.extraction().output().getFirst());
            if (held.isEmpty()) return Optional.empty();
            ledger = ActorCarriedResources.releaseSavedBindings(ledger, held.orElseThrow(), actor.actor(), actor.vacancy());
        }
        var prepared = plan(rules, job, grant, tool, stock, ledger, work.extraction(), Optional.of(actor), Optional.empty(), source.surface().orElseThrow().generation());
        var available = ledger;
        prepared.flatMap(MiningJob.Execution::cargo).ifPresent(value -> available.accrueColdActorExtractionPart(work.extraction().output().getFirst(), value.part(), value.account(), job.actor(), Optional.of(value.slot())));
        return prepared;
    }
    /** Actual HOT loot is supplied by the native batch port. Its pocket/tool
     * preimages are checked by that adapter before and during application. */
    public static Optional<MiningJob.Execution> plan(FrontierRuleset rules, MiningJob job, ResidentAuthorityState.Grant grant,
            ExactEquipmentState tool, ResourceStockState stock, FungibleResourceLedger ledger, BlockExtraction extraction,
            Optional<OwnedWorkEffect.ColdResult> cold, Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId> hot, long sourceGeneration) {
        var work = job.work().orElseThrow(); var access = job.stock().filter(value -> value instanceof ResourceStockChange.Borrow).map(value -> (ResourceStockChange.Borrow) value).orElse(null);
        if (work.execution().isPresent() || !work.progress().complete() || access == null || !stock.accepted(access) || !access.activity().equals(grant)
                || !grant.request().equals(job.admission()) || tool.retired() || tool.nativePending() || !tool.reservation().equals(Optional.of(job.toolClaim()))
                || !tool.item().custody().equals(new InventoryCustody.Actor(job.actor())) || !rules.tools().serviceable(tool.item(), work.extraction().definition().toolRequirement())
                || !extraction.equals(work.extraction()) || extraction.output().size() > 1) return Optional.empty();
        if (extraction.output().isEmpty()) return Optional.of(new MiningJob.Execution(DecisionIdentifiers.next(), grant, hot, cold, sourceGeneration,
                ToolUse.prepare(tool.item(), rules.tools(), extraction.definition().toolRequirement()), access, Optional.empty(), extraction));
        var output = extraction.output().getFirst(); var held = job.cargoAccount(ledger, output); if (held.isEmpty()) return Optional.empty();
        var account = held.orElseThrow(); var cargo = ledger.accounts().get(account); ActorItemSlot.Pocket slot; ResourceLot part;
        if (cargo == null) {
            var free = ActorConsumables.freePocket(ledger, job.actor()); if (free.isEmpty()) return Optional.empty(); slot = free.orElseThrow();
            part = new ResourceLot(new SubjectId("lot:mineral-" + job.id().value().replace(':', '-') + "-" + job.movementRevision()
                    + (account.equals(job.cargoAccounts().getFirst()) ? "" : "-" + (job.cargoAccounts().indexOf(account) + 1))), grant.controller().subject(), output.itemKind(), output.quantity(), "mining", List.of());
        } else {
            if (cargo.lotQuantities().size() != 1 || !cargo.claimQuantities().isEmpty() || !(cargo.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket pocket)) return Optional.empty();
            slot = pocket; var prior = ledger.lots().get(cargo.lotQuantities().keySet().iterator().next());
            if (!prior.itemKind().equals(output.itemKind()) || prior.quantity() + output.quantity() > 64) return Optional.empty();
            part = prior.withQuantity(prior.quantity() + output.quantity());
        }
        return Optional.of(new MiningJob.Execution(DecisionIdentifiers.next(), grant, hot, cold, sourceGeneration, ToolUse.prepare(tool.item(), rules.tools(), work.extraction().definition().toolRequirement()),
                access, Optional.of(new MiningJob.Cargo(part, account, slot)), extraction));
    }
    public static MiningJob.Completion completion(MiningJob job, MiningJob.Execution prepared, ExactEquipmentState tool, ResourceStockState stock,
            Optional<OwnedWorkEffect.NativeResult> nativeResult) {
        var effect = new OwnedWorkEffect(prepared.intent(), prepared.worker(), OwnedWorkEffect.actorWitness(prepared.hot(), prepared.cold()),
                nativeResult.<OwnedWorkEffect.SourceResult>map(value -> value).orElseGet(() -> new OwnedWorkEffect.CanonicalResult(prepared.worker().controller())));
        var used = new ExactEquipmentChange.WorkUsed(tool.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.EQUIPMENT_WORK_USED,
                tool.acceptedSequences().getOrDefault(effect.activity().controller(), 0L) + 1), job.toolClaim().operation(), prepared.tool(), effect);
        var output = prepared.cargo().map(cargo -> {
            var observed = nativeResult.map(result -> new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ActorPocket(job.actor(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(stock.owner().world(), job.actor()), cargo.slot().index()),
                    cargo.part().itemKind(), cargo.part().quantity()));
            return new ResourceExtractionAccrued(stock.owner(), new OwnerOperationId(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED,
                    stock.operationSequences().getOrDefault(new ResourceStockState.Requester(effect.activity().controller(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) + 1), prepared.access(), effect,
                    prepared.extraction().output().getFirst(), cargo.part(), cargo.account(), cargo.slot(), observed, job.work().flatMap(MiningJob.Work::sourceUse));
        });
        if (nativeResult.isEmpty() && (!used.current(tool) || output.filter(value -> !value.current(stock)).isPresent()))
            throw new IllegalArgumentException("COLD mining lost its current resource consequences");
        return new MiningJob.Completion(effect, used, output);
    }
}

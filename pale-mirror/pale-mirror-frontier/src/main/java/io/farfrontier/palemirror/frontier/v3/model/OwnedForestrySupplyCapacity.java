package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ProductionSourceWitness;
import io.farfrontier.palemirror.frontier.v3.model.ownership.TimberProductionWitness;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SourceProductionRequest;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.*;

/** Finite source advice, not work admission or promised inventory. A virtual
 * worker keeps one exact axe; dated output follows its serial visits. */
public final class OwnedForestrySupplyCapacity {
    public record Capacity(List<SupplyPlanner.Process> processes, Map<String, Long> wearExpenses, Map<String, ProductionSourceWitness> witnesses) {
        public Capacity { processes = List.copyOf(processes); wearExpenses = Map.copyOf(wearExpenses); witnesses = Map.copyOf(witnesses); }
    }
    private record Tree(ForestTree tree, TreeHarvestProfile harvest, BlockPosition receiver) { }
    private record Quote(Tree source, long hintWork, boolean inTheWay) { }
    private record Visit(ForestTree tree, int producedBefore, int quantity, long work, long after, Optional<SourceProductionRequest.Use> continuation) { }
    private static final class Worker {
        final ResidentProfile person;
        final ExactItemStack axe;
        final long initialWear;
        final PriorityQueue<Quote> choices;
        final List<Tree> deferred = new ArrayList<>();
        final Map<String, List<Visit>> visits = new TreeMap<>();
        long wear, work, readyAt;
        BlockPosition from;
        Worker(ResidentProfile person, ExactItemStack axe, long wear, BlockPosition origin) {
            this.person = person; this.axe = axe; this.initialWear = this.wear = wear; from = origin;
            choices = new PriorityQueue<>(Comparator.comparing((Quote q) -> !q.inTheWay()).thenComparingDouble(q -> (double) q.hintWork() / q.source().tree().remaining())
                    .thenComparing(q -> q.source().tree().declaration().id().toString()));
        }
    }
    public static Capacity read(FrontierRuleset rules, ForestryOwnerState forest, BlockPosition origin,
            List<ResidentProfile> living, List<ExactItemStack> tools, Map<String, List<BlockPosition>> receivers,
            SupplyPlanningWindow window, long tick, Map<String, Long> wearPrices) {
        return read(rules, forest, origin, living, tools, receivers, window, tick, wearPrices, Map.of());
    }
    public static Capacity read(FrontierRuleset rules, ForestryOwnerState forest, BlockPosition origin,
            List<ResidentProfile> living, List<ExactItemStack> tools, Map<String, List<BlockPosition>> receivers,
            SupplyPlanningWindow window, long tick, Map<String, Long> wearPrices,
            Map<SubjectId, ForestrySupplyContinuation> retained) {
        return capacity(rules, forest, origin, living, tools, receivers, window, tick, wearPrices, retained, false, Set.of(), HusbandryGround.none());
    }
    public static Capacity planningCapacity(FrontierRuleset rules, ForestryOwnerState forest, BlockPosition origin,
            List<ResidentProfile> living, List<ExactItemStack> tools, Map<String, List<BlockPosition>> receivers,
            SupplyPlanningWindow window, long tick, Map<String, Long> wearPrices,
            Map<SubjectId, ForestrySupplyContinuation> retained) {
        return capacity(rules, forest, origin, living, tools, receivers, window, tick, wearPrices, retained, true, Set.of(), HusbandryGround.none());
    }
    public static Capacity planningCapacity(FrontierRuleset rules, ForestryOwnerState forest, BlockPosition origin,
            List<ResidentProfile> living, List<ExactItemStack> tools, Map<String, List<BlockPosition>> receivers,
            SupplyPlanningWindow window, long tick, Map<String, Long> wearPrices,
            Map<SubjectId, ForestrySupplyContinuation> retained, Set<SubjectId> occupiedElsewhere, HusbandryGround ground) {
        return capacity(rules, forest, origin, living, tools, receivers, window, tick, wearPrices, retained, true, occupiedElsewhere, ground);
    }
    private static Capacity capacity(FrontierRuleset rules, ForestryOwnerState forest, BlockPosition origin,
            List<ResidentProfile> living, List<ExactItemStack> tools, Map<String, List<BlockPosition>> receivers,
            SupplyPlanningWindow window, long tick, Map<String, Long> wearPrices,
            Map<SubjectId, ForestrySupplyContinuation> retained, boolean quoteRecovery, Set<SubjectId> occupiedElsewhere, HusbandryGround ground) {
        var people = new ArrayList<>(living.stream().filter(p -> p.capability(HumanCapability.EXTRACTION) > 0)
                .filter(person -> {
                    var job = forest.jobs().get(person.id()); var visit = retained.get(person.id());
                    if (job == null) return true;
                    if (visit == null || visit.carrying() && visit.receiver().isEmpty()) return false;
                    return visit.cut().isPresent() && visit.receiver().isPresent() || visit.carrying()
                            || job.phase() == io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryJob.Phase.DRAIN && job.work().isEmpty();
                })
                .sorted(Comparator.comparing((ResidentProfile p) -> !forest.jobs().containsKey(p.id()))
                        .thenComparing(p -> occupiedElsewhere.contains(p.id())).thenComparing(ResidentProfile::id)).toList());
        var workers = new ArrayList<Worker>();
        for (var axe : tools.stream().filter(item -> rules.tools().serviceable(item, rules.forestry().tool()))
                .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot
                        || item.custody() instanceof InventoryCustody.Actor actor && forest.jobs().containsKey(actor.actorId()))
                .sorted(Comparator.comparing((ExactItemStack item) -> !(item.custody() instanceof InventoryCustody.Actor))
                        .thenComparing(TreeFelling.toolPreference(rules))).toList()) {
            if (people.isEmpty() || workers.size() >= rules.forestry().workersPerSettlement()) break;
            var held = axe.custody() instanceof InventoryCustody.Actor actor
                    ? people.stream().filter(p -> p.id().equals(actor.actorId())).findFirst() : Optional.<ResidentProfile>empty();
            if (axe.custody() instanceof InventoryCustody.Actor && held.isEmpty()) continue;
            var person = held.orElse(people.getFirst()); people.remove(person);
            long wear = axe.condition().remaining() - rules.tools().require(axe.itemKind()).maintenanceReserve();
            var prior = retained.get(person.id());
            var worker = new Worker(person, axe, wear, prior == null ? origin : prior.position());
            worker.readyAt = tick;
            if (prior != null && prior.carrying() && prior.receiver().isPresent()) {
                worker.work = prior.busyWorkTicks();
                worker.readyAt = Math.addExact(tick, prior.afterTicks());
                worker.from = prior.receiver().orElseThrow();
            }
            workers.add(worker);
        }
        if (workers.isEmpty()) return new Capacity(List.of(), Map.of(), Map.of());
        var trees = new ArrayList<Tree>();
        for (var source : forest.sources().values()) {
            var tree = source.tree();
            // Retain the execution selector's currently supported tree envelope.
            if (tree.remaining() == 0 || tree.remaining() > rules.forestry().cargoItems()
                    || source.surface().filter(surface -> !surface.loading().isEmpty()).isPresent()) continue;
            var profile = rules.forestry().harvests().stream().filter(p -> p.species().equals(tree.declaration().species())).findFirst().orElse(null);
            if (profile == null) continue;
            var destinations = receivers.getOrDefault(profile.outputItem(), List.of());
            var receiver = destinations.stream().min(Comparator.comparingLong(p -> tree.declaration().origin().manhattanDistance(p))).orElse(null);
            if (receiver != null) trees.add(new Tree(tree, profile, receiver));
        }
        var used = new HashSet<TreeId>(); var quantities = new HashMap<String, Integer>();
        var calendar = SettlementDailySchedule.from(rules.residentLife());
        long workBudget = window.workTicks(calendar);
        // The admitted visit owns this tree. Its paid batch clock must not be
        // charged again or forecast independently for another virtual worker.
        var assigned = new HashMap<TreeId, SubjectId>();
        forest.jobs().forEach((actor, job) -> job.work().ifPresent(work -> assigned.put(work.felling().tree().id(), actor)));
        var scraps = scraps(rules, trees, origin, workers.stream().mapToLong(worker -> worker.wear).max().orElseThrow());
        for (var worker : workers) {
            var prior = retained.get(worker.person.id());
            if (prior != null && prior.cut().isPresent() && prior.receiver().isPresent()) {
                var cut = prior.cut().orElseThrow();
                var tree = trees.stream().filter(value -> value.tree().declaration().id().equals(cut.tree())).findFirst().orElse(null);
                long wear = Math.multiplyExact((long) cut.quantity(), rules.forestry().tool().wear());
                long labour = calendar.workTicksBetween(tick, cut.afterTicks());
                long additional = Math.max(0, labour - worker.work);
                if (cut.quantity() > 0 && tree != null && wear <= worker.wear && additional <= workBudget - worker.work && cut.afterTicks() <= window.ticks()) {
                    worker.work += additional; worker.wear -= wear;
                    worker.readyAt = Math.addExact(tick, cut.afterTicks()); worker.from = prior.receiver().orElseThrow();
                    worker.visits.computeIfAbsent(tree.harvest().outputItem(), ignored -> new ArrayList<>())
                            .add(new Visit(tree.tree(), tree.tree().extractionOperations().size() + cut.credited(), cut.quantity(), additional, cut.afterTicks(),
                                    Optional.ofNullable(forest.jobs().get(worker.person.id())).flatMap(job -> job.sourceUse())));
                    quantities.merge(tree.harvest().outputItem(), cut.quantity(), Math::addExact);
                    used.add(cut.tree());
                } else continue; // the admitted visit has no usable completion in this window
            }
            for (var tree : trees) if (!assigned.containsKey(tree.tree().declaration().id()) 
                    && (ground.inTheWay(tree.tree().declaration().origin()) || !scraps.contains(tree.tree().declaration().id())))
                worker.choices.add(new Quote(tree, visitWork(rules, worker, tree, worker.from, tick), ground.inTheWay(tree.tree().declaration().origin())));
        }
        var free = new PriorityQueue<Worker>(Comparator.comparingLong((Worker w) -> w.work).thenComparing(w -> w.person.id()));
        free.addAll(workers);
        while (!free.isEmpty()) {
            var worker = free.remove();
            while (!worker.choices.isEmpty()) {
                var source = worker.choices.remove().source(); var tree = source.tree();
                long wear = Math.multiplyExact((long) tree.remaining(), rules.forestry().tool().wear());
                String product = source.harvest().outputItem();
                if (used.contains(tree.declaration().id())
                        || quantities.getOrDefault(product, 0) + tree.remaining() > rules.goodsTrade().supplyPlanning().maximumOrderItems()) continue;
                if (wear > worker.wear) {
                    if (quoteRecovery) worker.deferred.add(source);
                    continue;
                }
                long work = visitWork(rules, worker, source, worker.from, tick);
                if (work > workBudget - worker.work) continue;
                long completed = calendar.workCompletionTick(worker.readyAt, work) - tick;
                if (completed > window.ticks()) continue;
                used.add(tree.declaration().id()); worker.work += work; worker.wear -= wear; worker.from = source.receiver(); worker.readyAt = Math.addExact(tick, completed);
                quantities.merge(product, tree.remaining(), Math::addExact);
                worker.visits.computeIfAbsent(product, ignored -> new ArrayList<>()).add(new Visit(tree, tree.extractionOperations().size(), tree.remaining(), work, completed, Optional.empty()));
                free.add(worker); break;
            }
        }
        // Quote one further complete visit only after every physical itinerary
        // has first choice of trees. Its cumulative wear still exceeds the
        // original budget until the batch scheduler funds another tool.
        for (var worker : workers) for (var source : worker.deferred) {
            var tree = source.tree();
            var product = source.harvest().outputItem();
            if (!worker.visits.containsKey(product) || used.contains(tree.declaration().id())
                    || quantities.getOrDefault(product, 0) + tree.remaining()
                    > rules.goodsTrade().supplyPlanning().maximumOrderItems()) continue;
            long work = visitWork(rules, worker, source, worker.from, tick);
            if (work > workBudget - worker.work) continue;
            long completed = calendar.workCompletionTick(worker.readyAt, work) - tick;
            if (completed > window.ticks()) continue;
            used.add(tree.declaration().id());
            quantities.merge(product, tree.remaining(), Math::addExact);
            worker.visits.computeIfAbsent(product, ignored -> new ArrayList<>()).add(new Visit(tree,
                    tree.extractionOperations().size(), tree.remaining(), work, completed, Optional.empty()));
            break;
        }
        var result = new ArrayList<SupplyPlanner.Process>(); var expenses = new TreeMap<String, Long>();
        var witnesses = new TreeMap<String, ProductionSourceWitness>();
        for (var worker : workers) for (var entry : worker.visits.entrySet()) {
            var output = new ArrayList<SupplyPlanner.OutputRelease>();
            var labour = new ArrayList<FiniteProductionCapacity.Limit>(); var wear = new ArrayList<FiniteProductionCapacity.Limit>();
            int count = 0; long work = 0;
            for (var visit : entry.getValue()) {
                count += visit.quantity(); work += visit.work();
                output.add(new SupplyPlanner.OutputRelease(visit.after(), count));
                labour.add(new FiniteProductionCapacity.Limit(count, work));
                wear.add(new FiniteProductionCapacity.Limit(count, Math.multiplyExact((long) count, rules.forestry().tool().wear())));
            }
            String id = "forestry-capacity:" + forest.owner().subject().value() + "/" + entry.getKey() + "/" + worker.axe.id().value();
            var toolBudget = new FiniteProductionCapacity(Map.of(worker.axe.id().value(), worker.initialWear), wear);
            result.add(new SupplyPlanner.Process(id, entry.getKey(), 1, Map.of(), 0, Map.of(), 0,
                    output.getFirst().afterTicks(), Math.max(1, Math.ceilDiv(work, count)), count, Math.max(1, Math.ceilDiv(work, count)),
                    Map.of(worker.person.id().value(), workBudget), 1, output, Optional.of(toolBudget), labour));
            var profile = rules.forestry().harvests().stream().filter(value -> value.outputItem().equals(entry.getKey())).findFirst().orElseThrow();
            var definition = rules.workCatalog().require(profile.logKind(), WorkOperation.EXTRACT);
            int rate = ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(worker.person, definition, rules.workCatalog()),
                    rules.tools(), worker.axe, rules.forestry().tool());
            witnesses.put(id, new TimberProductionWitness(forest.owner(), id, entry.getKey(), tick, worker.person.id(), worker.axe.id(), profile.logKind(), rate,
                    entry.getValue().stream().map(visit -> new TimberProductionWitness.Visit(visit.tree().reference(),
                            visit.producedBefore(), visit.quantity(), visit.work(), Math.addExact(tick, visit.after()), visit.continuation())).toList()));
            expenses.put(id, Math.multiplyExact(rules.forestry().tool().wear(), wearPrices.getOrDefault(worker.axe.itemKind(), 0L)));
        }
        return new Capacity(result, expenses, witnesses);
    }
    /** A log from a scrap costs this many times the labour of a log from the best tree at hand. */
    private static final int SCRAP_COST = 10;
    /** Trees not worth their own walk while a far better one stands. The plan sees free hours, not that
     * the woodcutter who spends half a day on one log leaves a whole tree standing. Without a better
     * tree that some present axe can fell, every tree remains an offer. */
    private static Set<TreeId> scraps(FrontierRuleset rules, List<Tree> trees, BlockPosition origin, long wear) {
        var costs = new HashMap<TreeId, Double>(); double best = Double.MAX_VALUE;
        for (var source : trees) {
            var tree = source.tree(); var at = tree.declaration().origin();
            long walk = Math.addExact(origin.manhattanDistance(at), at.manhattanDistance(source.receiver()));
            double cost = (double) Math.multiplyExact(walk, rules.resourceHarvestColdTravelTicksPerEdge()) / tree.remaining()
                    + rules.workCatalog().require(source.harvest().logKind(), WorkOperation.EXTRACT).workUnits();
            costs.put(tree.declaration().id(), cost);
            if (Math.multiplyExact((long) tree.remaining(), rules.forestry().tool().wear()) <= wear) best = Math.min(best, cost);
        }
        double limit = best == Double.MAX_VALUE ? best : best * SCRAP_COST;
        return costs.entrySet().stream().filter(entry -> entry.getValue() > limit).map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private static long visitWork(FrontierRuleset rules, Worker worker, Tree tree, BlockPosition from, long tick) {
        var definition = rules.workCatalog().require(tree.harvest().logKind(), WorkOperation.EXTRACT);
        int rate = ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(worker.person, definition, rules.workCatalog()),
                rules.tools(), worker.axe, rules.forestry().tool());
        long cutting = Math.ceilDiv(Math.multiplyExact(Math.addExact(Math.multiplyExact((long) tree.tree().remaining(), definition.workUnits()),
                io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.plantingUnits(rules)), 1000L), rate);
        long walk = Math.addExact(from.manhattanDistance(tree.tree().declaration().origin()), tree.tree().declaration().origin().manhattanDistance(tree.receiver()));
        return Math.max(1, Math.addExact(Math.multiplyExact(walk, rules.resourceHarvestColdTravelTicksPerEdge()), cutting));
    }
    private OwnedForestrySupplyCapacity() { }
}

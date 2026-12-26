package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.*;

/** Timber's interpretation of the common accepted-source contract. Progress is
 * read from canonical source consequences, never another completed-work ledger. */
public final class TimberProductionRequests {
    private TimberProductionRequests() { }
    private record Key(SubjectId tool, TreeReference source) { }
    private record Bound(SourceProductionRequest request, TimberProductionWitness.Visit visit) {
        int remaining(ForestTree tree, int credited) {
            return Math.max(0, visit.quantity() - Math.max(0, tree.extractionOperations().size() + credited - visit.producedBefore()));
        }
    }
    /** One immutable index per preparation, shared by all candidate tests. */
    public static final class Selection {
        private final Map<Key, Bound> sources;
        private final Map<TreeId, Integer> credited;
        private final Set<SubjectId> quotedTools;
        private final Set<TreeReference> quotedTrees;
        private final Set<Key> availableVisits;
        private final Set<String> availableItems;
        private Selection(List<SourceProductionRequest> requests, ResourceStockState stock, ForestryOwnerState forest) {
            this.credited = pendingCredits(stock, forest);
            var index = new HashMap<Key, Bound>();
            for (var request : requests) {
                var witness = (TimberProductionWitness) request.witness();
                for (var visit : witness.prefix(request.quantity())) {
                    var key = new Key(witness.tool(), visit.source());
                    if (index.putIfAbsent(key, new Bound(request, visit)) != null)
                        throw new IllegalArgumentException("source requests overlap one timber visit");
                }
            }
            sources = Map.copyOf(index);
            quotedTools = sources.keySet().stream().map(Key::tool).collect(java.util.stream.Collectors.toUnmodifiableSet());
            quotedTrees = sources.keySet().stream().map(Key::source).collect(java.util.stream.Collectors.toUnmodifiableSet());
            availableVisits = sources.entrySet().stream().filter(entry -> {
                var key = entry.getKey();
                var source = forest.sources().get(key.source().id());
                return source != null && source.tree().reference().equals(key.source()) && source.tree().remaining() > 0
                        && entry.getValue().remaining(source.tree(), credited.getOrDefault(key.source().id(), 0)) > 0;
            }).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
            availableItems = availableVisits.stream().map(key -> sources.get(key).request().witness().item())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
        public Set<String> availableItems() { return availableItems; }
        public boolean available(SubjectId tool, TreeReference tree) { return availableVisits.contains(new Key(tool, tree)); }
        public Set<SubjectId> quotedTools() { return quotedTools; }
        public Set<TreeReference> quotedTrees() { return quotedTrees; }
        private Staffing staffing(ForestryOwnerState forest, FrontierRuleset rules, List<ResidentProfile> people,
                List<ExactEquipmentState> equipment, long tick) {
            var result = new TreeMap<SubjectId, Long>(); var tools = new HashMap<SubjectId, ExactItemStack>(); var active = new HashSet<SubjectId>();
            equipment.forEach(state -> state.currentItem().ifPresent(item -> tools.put(item.id(), item)));
            for (var entry : sources.entrySet()) {
                var key = entry.getKey(); var source = forest.sources().get(key.source().id()); var tool = tools.get(key.tool());
                var witness = (TimberProductionWitness) entry.getValue().request().witness();
                if (source == null || tool == null || !source.tree().reference().equals(key.source())
                        || entry.getValue().remaining(source.tree(), credited.getOrDefault(key.source().id(), 0)) == 0 || source.tree().remaining() == 0) continue;
                active.add(tool.id()); long delay = Math.max(0, entry.getValue().visit().releasedAtTick() - tick);
                for (var person : people) if (canExecute(witness, person, tool, rules))
                    result.merge(person.id(), person.id().equals(witness.worker()) ? delay : Math.incrementExact(delay), Math::min);
            }
            forest.jobs().keySet().forEach(actor -> result.put(actor, 0L));
            return new Staffing(Math.max(active.size(), forest.jobs().size()), result);
        }
        /** The plan decides whether a tree is wanted, not where to stop cutting it. Its quantity
         * follows every small change of stock, while the walk to the tree costs the same for one
         * log as for all of them. Logs past the request are ordinary free stock of the settlement. */
        public int maximumLogs(ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules, ForestTree tree) {
            var bound = sources.get(new Key(tool.id(), tree.reference()));
            return bound == null || !canExecute((TimberProductionWitness) bound.request().witness(), worker, tool, rules)
                    || bound.remaining(tree, credited.getOrDefault(tree.declaration().id(), 0)) == 0 ? 0 : tree.remaining();
        }
        public Optional<SourceProductionRequest> forTree(ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules, ForestTree tree) {
            var bound = sources.get(new Key(tool.id(), tree.reference()));
            return bound == null || maximumLogs(worker, tool, rules, tree) == 0 ? Optional.empty() : Optional.of(bound.request());
        }
    }
    /** The forecast rate is an estimate, not a physical permission. Exact
     * tool/source, skill and authority admission still bound execution. */
    public static boolean canExecute(TimberProductionWitness witness, ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules) {
        if (!witness.tool().equals(tool.id()) || !witness.producer().subject().equals(worker.settlementId())
                || !rules.tools().serviceable(tool, rules.forestry().tool())) return false;
        var definition = rules.workCatalog().require(witness.workKind(), WorkOperation.EXTRACT);
        if (worker.capability(definition.capability()) < 1) return false;
        return true;
    }
    public static List<SourceWorkPerformance> performance(SourceProductionRequest request, ForestryOwnerState forest,
            FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var witness = (TimberProductionWitness) request.witness();
        var people = new HashMap<SubjectId, ResidentProfile>(); workers.forEach(person -> people.put(person.id(), person));
        var tools = new HashMap<SubjectId, ExactEquipmentState>(); equipment.forEach(tool -> tools.put(tool.owner().subject(), tool));
        var result = new ArrayList<SourceWorkPerformance>();
        for (var job : forest.jobs().values()) {
            if (job.sourceUse().isEmpty() || job.work().isEmpty()
                    || job.work().orElseThrow().progress().complete() || switch (job.phase()) {
                        case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_TREE, WORK -> false;
                        default -> true;
                    }) continue;
            var use = job.sourceUse().orElseThrow();
            if (witness.prefix(request.quantity()).stream().noneMatch(visit -> visit.source().equals(job.work().orElseThrow().felling().tree())
                    && (use.equals(request.use()) || visit.continuation().filter(use::equals).isPresent()))) continue;
            var person = people.get(job.actor()); var tool = tools.get(job.toolClaim().target().subject());
            if (person == null || tool == null || tool.nativePending() || tool.currentItem().isEmpty()
                    || !canExecute(witness, person, tool.item(), rules)) continue;
            var definition = rules.workCatalog().require(witness.workKind(), WorkOperation.EXTRACT);
            int rate = ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(person, definition, rules.workCatalog()),
                    rules.tools(), tool.item(), rules.forestry().tool());
            result.add(new SourceWorkPerformance(person.id(), tool.item().id(), rate, witness.workSpeedPermille()));
        }
        return List.copyOf(result);
    }
    public enum SupportChange { PRODUCTIVE_RATE_CHANGED }
    public static Optional<SupportChange> supportChange(ForestryOwnerState forest, ResourceStockState stock,
            FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        return read(stock, forest).stream().filter(request -> progress(request, stock, forest).remaining() > 0)
                .flatMap(request -> performance(request, forest, rules, equipment, workers).stream()).anyMatch(SourceWorkPerformance::slower)
                ? Optional.of(SupportChange.PRODUCTIVE_RATE_CHANGED) : Optional.empty();
    }
    /** Supplement discovery only for selected output whose exact source has
     * been found unavailable by the current execution pass. Quoted output is
     * already absent from raw shortages, and a consumed visit cannot open
     * another search. Discovery still requires a fresh source admission. */
    public static Map<String, Long> discoveryRequirements(ResourceStockState stock, ForestryOwnerState forest, Set<TreeId> unavailable) {
        var raw = stock.allocations().rawRequirements();
        if (unavailable.isEmpty()) return raw;
        var blocked = new HashMap<String, Long>();
        var credits = pendingCredits(stock, forest);
        for (var request : read(stock, forest)) {
            var witness = (TimberProductionWitness) request.witness();
            for (var visit : witness.prefix(request.quantity())) {
                var id = visit.source().id();
                var source = forest.sources().get(id);
                if (!unavailable.contains(id) || source == null || !source.tree().reference().equals(visit.source())) continue;
                if (forest.jobs().values().stream().flatMap(job -> job.work().stream())
                        .anyMatch(work -> work.felling().tree().equals(visit.source()))) continue;
                int remaining = new Bound(request, visit).remaining(source.tree(), credits.getOrDefault(id, 0));
                int deliverable = Math.min(remaining, source.tree().remaining());
                if (deliverable > 0) blocked.merge(witness.item(), (long) deliverable, Math::addExact);
            }
        }
        if (blocked.isEmpty()) return raw;
        var requirements = new HashMap<>(raw);
        blocked.forEach((item, quantity) -> requirements.merge(item, quantity, Math::max));
        return Map.copyOf(requirements);
    }
    public static Selection select(ResourceStockState stock, ForestryOwnerState forest) { return new Selection(read(stock, forest), stock, forest); }
    public static boolean sameSelection(List<SourceProductionRequest> before, List<SourceProductionRequest> after) {
        return before.size() == after.size() && before.stream().allMatch(old -> after.stream().anyMatch(old::sameWorkAs));
    }
    public static List<SourceProductionRequest> read(ResourceStockState stock, ForestryOwnerState forest) {
        return stock.allocations().plan().stream().flatMap(plan -> plan.sourceRequests().stream())
                .filter(request -> request.witness() instanceof TimberProductionWitness
                        && request.witness().producer().equals(forest.owner())).toList();
    }
    public static Optional<SourceProductionRequest> bind(ResourceStockState stock, ForestryOwnerState forest,
            ResidentProfile worker, ExactItemStack tool, FrontierRuleset rules, ForestryJob.Work work) {
        var source = forest.sources().get(work.felling().tree().id());
        if (source == null || !source.tree().reference().equals(work.felling().tree())) return Optional.empty();
        var selected = select(stock, forest);
        return selected.maximumLogs(worker, tool, rules, source.tree()) < (work.felling().clearing() ? 1 : work.felling().batch().effects().size()) ? Optional.empty()
                : selected.forTree(worker, tool, rules, source.tree());
    }
    public static int remaining(SourceProductionRequest request, ForestTree tree) {
        var witness = (TimberProductionWitness) request.witness();
        return witness.prefix(request.quantity()).stream().filter(visit -> visit.source().equals(tree.reference()))
                .mapToInt(visit -> Math.max(0, visit.quantity() - Math.max(0, tree.extractionOperations().size() - visit.producedBefore())))
                .findFirst().orElse(0);
    }
    public record Progress(long remaining, long available) { }
    private static Map<TreeId, Integer> pendingCredits(ResourceStockState stock, ForestryOwnerState forest) {
        var result = new HashMap<TreeId, Integer>();
        forest.jobs().values().forEach(job -> job.work().ifPresent(work -> {
            int credited = ForestrySupplyContinuation.credited(stock, job);
            if (credited > 0) result.put(work.felling().tree().id(), credited);
        }));
        return result;
    }
    public static Progress progress(SourceProductionRequest request, ResourceStockState stock, ForestryOwnerState forest) {
        var witness = (TimberProductionWitness) request.witness(); var credited = pendingCredits(stock, forest);
        long remaining = 0, available = 0;
        for (var visit : witness.prefix(request.quantity())) {
            var source = forest.sources().get(visit.source().id());
            if (source == null || !source.tree().reference().equals(visit.source())) { remaining += visit.quantity(); continue; }
            var tree = source.tree(); int pending = credited.getOrDefault(visit.source().id(), 0);
            int outstanding = Math.max(0, visit.quantity() - Math.max(0, tree.extractionOperations().size() + pending - visit.producedBefore()));
            remaining += outstanding; available += Math.min(outstanding, Math.max(0, tree.remaining() - pending));
        }
        return new Progress(remaining, available);
    }
    public static Map<String, Long> constrain(List<SourceProductionRequest> requests, ResourceStockState stock,
            ForestryOwnerState forest, Map<String, Long> allowances) {
        var result = new HashMap<>(allowances);
        for (var request : requests) if (request.witness() instanceof TimberProductionWitness && request.witness().producer().equals(forest.owner()))
            result.computeIfPresent(request.witness().process(), (ignored, count) -> Math.min(count, progress(request, stock, forest).available()));
        return Map.copyOf(result);
    }
    public static boolean needsRenewal(List<SourceProductionRequest> requests, ResourceStockState stock, ForestryOwnerState forest,
            Map<String, Long> needed) {
        return requests.stream().filter(request -> request.witness() instanceof TimberProductionWitness
                        && request.witness().producer().equals(forest.owner()) && needed.getOrDefault(request.witness().item(), 0L) > 0)
                .anyMatch(request -> { var progress = progress(request, stock, forest); return progress.available() == 0 || progress.available() < progress.remaining()
                        || forest.jobs().values().stream().anyMatch(job -> job.sourceUse().map(use -> use.id().equals(request.id())).orElse(false)
                                && !job.actor().equals(((TimberProductionWitness) request.witness()).worker())); });
    }
    public record Staffing(int positions, Map<SubjectId, Long> timeToOutput) {
        public Staffing { timeToOutput = Map.copyOf(timeToOutput); }
    }
    public static Staffing staffing(ResourceStockState stock, ForestryOwnerState forest, FrontierRuleset rules,
            List<ResidentProfile> people, List<ExactEquipmentState> equipment, long tick) {
        return select(stock, forest).staffing(forest, rules, people, equipment, tick);
    }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Composition of independent household, station, cultivation and staffing adapters. Only bounded ready work is visited. */
final class FrontierV3ResidentEconomy {
    private static final com.google.gson.Gson DIAGNOSTIC_JSON = new com.google.gson.Gson();
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private int cursor;
    private final FrontierV3ReadySignalQueue<SubjectId> continuations = new FrontierV3ReadySignalQueue<>(System::nanoTime);
    private final FrontierV3LocalReady<SubjectId, SubjectId> residentReady = new FrontierV3LocalReady<>();
    private final FrontierV3LocalReady<CanonicalOwnerId, SubjectId> ordinaryReady = new FrontierV3LocalReady<>();
    private final FrontierV3LocalReady<CanonicalOwnerId, SubjectId> completionReady = new FrontierV3LocalReady<>();
    private final boolean profileReadiness;
    private final FrontierV3PerformanceMetrics metrics;
    private final FrontierV3ReadyPressureDiagnostic continuationPressure = new FrontierV3ReadyPressureDiagnostic();
    private final Map<SubjectId, AuditProgress> auditProgress = new HashMap<>();
    private final Map<CanonicalOwnerId, Long> routedOrdinaryDeadlines = new HashMap<>();
    private final Map<SubjectId, DeadlineService> ordinaryDeadlineService = new HashMap<>();
    private static final class DeadlineService {
        long visits, lateVisits, totalLagTicks, maximumLagTicks;
        void visit(long tick, long deadline) {
            long lag = Math.max(0L, tick - deadline);
            visits++; if (lag > 0) lateVisits++;
            totalLagTicks += lag; maximumLagTicks = Math.max(maximumLagTicks, lag);
        }
        Map<String, Long> diagnostic() {
            return Map.of("reviewVisits", visits, "lateReviewVisits", lateVisits, "totalLagTicks", totalLagTicks, "maximumLagTicks", maximumLagTicks);
        }
    }

    private static final class AuditProgress {
        private int expected, visited;
        private long completeRounds, lastCompleteTick = -1, lastServiceTick = -1;
        void visit(long tick) {
            lastServiceTick = tick;
            if (++visited == expected) { visited = 0; completeRounds++; lastCompleteTick = tick; }
        }
    }
    private final Map<SubjectId, Home> residentHomes = new HashMap<>();
    private boolean continuationTurn;
    private boolean demandOwnersRecovered;
    @FunctionalInterface private interface ReadyStep { void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget); }
    record Binding(CanonicalOwnerId owner, Set<ProductionRecipe.Id> plannedRecipes) {
        Binding { plannedRecipes = Set.copyOf(plannedRecipes); }
    }
    private record RegisteredStep(Binding binding, SubjectId home, ReadyStep step) {
        RegisteredStep { Objects.requireNonNull(home); }
    }
    private final List<Binding> bindingsView;
    List<Binding> bindings() { return bindingsView; }
    private final List<RegisteredStep> steps;
    private final Map<CanonicalOwnerId, RegisteredStep> stepsByOwner;
    private final Map<CanonicalOwnerId, java.util.function.Consumer<ServerLevel>> completionSteps;
    private final Map<CanonicalOwnerId, ReadyStep> currentSteps;
    private final FrontierV3ReadyResults<CanonicalOwnerId> readyResults;
    private boolean ownerContinuationTurn;
    private final FrontierV3DueQueue<CanonicalOwnerId> ownerDeadlines = new FrontierV3DueQueue<>(Comparator
            .comparing((CanonicalOwnerId owner) -> owner.world().value()).thenComparing(owner -> owner.kind().name()).thenComparing(CanonicalOwnerId::subject));
    private final FrontierV3DueQueue<CanonicalOwnerId> currentDeadlines = new FrontierV3DueQueue<>(Comparator
            .comparing((CanonicalOwnerId owner) -> owner.world().value()).thenComparing(owner -> owner.kind().name()).thenComparing(CanonicalOwnerId::subject));
    private final FrontierV3OwnedProductionStations stations;
    private final FrontierV3OwnedCultivation cultivation;
    private final FrontierV3OwnedClinical clinical;
    private final FrontierV3OwnedResidentBehaviour behaviours;
    private final FrontierV3OwnedLogistics logistics;
    private final FrontierV3OwnedTrade trade;
    private final FrontierV3OwnedTransport transport;
    FrontierV3OwnedFieldSources fieldSources() { return cultivation.sources(); }
    void releaseNativeSources(ServerLevel level) {
        cultivation.releaseNativeSources(level);logistics.releaseNativeSources(level);homes.forEach(home -> { home.resources.releaseNativeSources(level); home.productionReturns.releaseNativeSources(level); });
    }
    private final FrontierV3ResidentStaffing staffing;
    private final FrontierV3OwnedProductionAllocation allocations;
    private final FrontierV3OwnedMining mining;
    FrontierV3OwnedMiningSources miningSources() { return mining.sources(); }
    private final FrontierV3OwnedForestry forestry;
    FrontierV3OwnedForestrySources forestrySources() { return forestry.sources(); }
    FrontierV3ResidentEconomy(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready,
            java.util.function.Function<ProducedEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> manufacture, FrontierV3PerformanceMetrics metrics) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        this.metrics = Objects.requireNonNull(metrics);
        profileReadiness = metrics.economicProfiling();

        staffing = new FrontierV3ResidentStaffing(bootstrap, bindings, residents, system, ready);
        stations = new FrontierV3OwnedProductionStations(bootstrap, bindings, residents, system, ready, manufacture, ownerDeadlines, metrics);
        trade = new FrontierV3OwnedTrade(bootstrap, bindings, residents, actors, system, ready, metrics);
        allocations = new FrontierV3OwnedProductionAllocation(bootstrap, bindings, residents, system, ready, trade::market, trade::preparationCapacityChanged, trade::exportCapacityChanged, metrics, ownerDeadlines::schedule);
        transport = new FrontierV3OwnedTransport(bootstrap, bindings, actors, system, ready);
        logistics = new FrontierV3OwnedLogistics(bootstrap, bindings, residents, system, ready);
        behaviours = new FrontierV3OwnedResidentBehaviour(bootstrap, bindings, residents, system, ready);
        clinical = new FrontierV3OwnedClinical(bootstrap, bindings, residents, system, ready);
        cultivation = new FrontierV3OwnedCultivation(bootstrap, bindings, residents, system, ready, ownerDeadlines::schedule, currentDeadlines::schedule);
        homes = bindings.activities().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
        homes.forEach(home -> residents.values().stream().filter(person -> person.declaration().settlementId().equals(home.home.owner.subject()))
                .forEach(person -> {
                    if (residentHomes.putIfAbsent(person.declaration().id(), home) != null)
                        throw new IllegalArgumentException("duplicate area of a resident continuation: " + person.declaration().id());
                }));
        if (!residentHomes.keySet().equals(residents.keySet())) throw new IllegalArgumentException("resident continuation has no registered settlement");
        mining = new FrontierV3OwnedMining(bootstrap, bindings, residents, system, ready);
        forestry = new FrontierV3OwnedForestry(bootstrap, bindings, residents, system, ready);
        var registered = new LinkedHashMap<CanonicalOwnerId, RegisteredStep>();
        var personalOwners = bindings.behaviours().keySet().stream().sorted().toList();
        for (int i = 0; i < personalOwners.size(); i++) { int index = i; register(registered, bindings.behaviours().get(personalOwners.get(i)).owner, personalOwners.get(i),
                (level, environment, budget) -> behaviours.advance(level, environment, index)); }
        homes.forEach(home -> register(registered, home.home.owner, home.home.owner.subject(), home::advance, bootstrap.ruleset().production().recipes().stream().map(ProductionRecipe::id).collect(java.util.stream.Collectors.toSet())));
        var stationOwners = bindings.stations().keySet().stream().sorted().toList();
        for (int i = 0; i < stationOwners.size(); i++) { int index = i; var station = bindings.stations().get(stationOwners.get(i));
            register(registered, station.owner, station.stock.owner.subject(), (level, environment, budget) -> stations.advance(level, environment, index)); }
        var fieldOwners = bindings.cultivations().keySet().stream().sorted().toList();
        for (int i = 0; i < fieldOwners.size(); i++) { int index = i; register(registered, bindings.cultivations().get(fieldOwners.get(i)).owner, fieldOwners.get(i), (level, environment, budget) -> cultivation.advance(level, environment, index, budget)); }
        var forestOwners = bindings.forestries().keySet().stream().sorted().toList();
        for (int i = 0; i < forestOwners.size(); i++) { int index = i; register(registered, bindings.forestries().get(forestOwners.get(i)).owner, forestOwners.get(i), (level, environment, budget) -> forestry.advance(level, environment, index)); }
        var clinicalOwners = bindings.clinicals().keySet().stream().sorted().toList();
        for (int i = 0; i < clinicalOwners.size(); i++) { int index = i; register(registered, bindings.clinicals().get(clinicalOwners.get(i)).owner, clinicalOwners.get(i), (level, environment, budget) -> clinical.advance(level, environment, index)); }
        var courierOwners = bindings.logistics().keySet().stream().sorted().toList();
        for (int i = 0; i < courierOwners.size(); i++) { int index = i; register(registered, bindings.logistics().get(courierOwners.get(i)).owner, courierOwners.get(i), (level, environment, budget) -> logistics.advance(level, environment, index)); }
        var tradeOwners = bindings.trades().keySet().stream().sorted().toList();
        for (int i = 0; i < tradeOwners.size(); i++) { int index = i; register(registered, bindings.trades().get(tradeOwners.get(i)).owner, tradeOwners.get(i), (level, environment, budget) -> trade.advance(level, environment, index)); }
        var transportOwners = bindings.transports().keySet().stream().sorted().toList();
        for (int i = 0; i < transportOwners.size(); i++) { int index = i; register(registered, bindings.transports().get(transportOwners.get(i)).owner, transportOwners.get(i),
                (level, environment, budget) -> transport.advance(level, environment, index, budget)); }
        var miningOwners = bindings.extractions().keySet().stream().sorted().toList();
        for (int i = 0; i < miningOwners.size(); i++) { int index = i; register(registered, bindings.extractions().get(miningOwners.get(i)).owner, miningOwners.get(i), (level, environment, budget) -> mining.advance(level, environment, index)); }
        for (int i = 0; i < bootstrap.settlements().size(); i++) {
            int index = i;
            var home = bootstrap.settlements().get(i).id();
            register(registered, bindings.economies().get(home).owner, home, (level, environment, budget) -> {
                try (var ignored = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.ALLOCATION, home)) {
                    allocations.advance(level, environment, index);
                }
                try (var ignored = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.STAFFING, home)) {
                    staffing.advance(level, environment, index);
                }
            });
        }
        // Stock admission is a neutral publication boundary. Resume the
        // waiting transport organizer on the main thread, not from its actor
        // and not through the production domain's allocation adapter.
        var deliveredConsumptions = new HashMap<SubjectId, List<ResourceConsumptionCommitment>>();
        for (var stock : bindings.resources().values()) register(registered, stock.owner, stock.owner.subject(), (level, environment, budget) -> {
            stock.state().ifPresent(state -> {
                var image = state.allocations().plan().map(SettlementProductionPlan::consumptions).orElseGet(List::of);
                if (!image.equals(deliveredConsumptions.put(state.owner().subject(), image)))
                    trade.preparationCapacityChanged(state.owner().subject());
            });
        });
        steps = List.copyOf(registered.values());
        stepsByOwner = Map.copyOf(registered);
        var completed = new HashMap<CanonicalOwnerId, java.util.function.Consumer<ServerLevel>>();
        var current = new HashMap<CanonicalOwnerId, ReadyStep>();
        for (int i = 0; i < fieldOwners.size(); i++) {
            int index = i; completed.put(bindings.cultivations().get(fieldOwners.get(i)).owner, level -> cultivation.adoptCompleted(level, index));
            current.put(bindings.cultivations().get(fieldOwners.get(i)).owner, (level, environment, budget) -> cultivation.resumeCurrent(level, environment, index, budget));
        }
        homes.forEach(home -> {
            completed.put(home.home.owner, home::adoptCompleted);
            current.put(home.home.owner, home::resumeCurrent);
        });
        for (int i = 0; i < stationOwners.size(); i++) {
            int index = i; completed.put(bindings.stations().get(stationOwners.get(i)).owner, level -> stations.adoptCompleted(level, index));
            current.put(bindings.stations().get(stationOwners.get(i)).owner, (level, environment, budget) -> stations.resumeCurrent(level, index));
        }
        for (int i = 0; i < courierOwners.size(); i++) {
            int index = i;
            var owner = bindings.logistics().get(courierOwners.get(i)).owner;
            completed.put(owner, level -> logistics.adoptCompleted(level, index));
            current.put(owner, (level, environment, budget) -> logistics.resumeCurrent(level, environment, index, budget));
        }
        for (int i = 0; i < forestOwners.size(); i++) {
            int index = i;
            completed.put(bindings.forestries().get(forestOwners.get(i)).owner, level -> forestry.adoptCompleted(level, index));
            current.put(bindings.forestries().get(forestOwners.get(i)).owner, (level, environment, budget) -> forestry.resumeCurrent(level, environment, index, budget));
        }
        for (int i = 0; i < miningOwners.size(); i++) {
            int index = i;
            current.put(bindings.extractions().get(miningOwners.get(i)).owner, (level, environment, budget) -> mining.resumeCurrent(level, environment, index, budget));
        }
        for (int i = 0; i < bootstrap.settlements().size(); i++) {
            var owner = bindings.economies().get(bootstrap.settlements().get(i).id()).owner;
            // Reconciliation can rebuild the accepted economic portfolio. Its
            // ready answer wakes the ordinary economic adapter; that work must
            // not consume the short admitted-activity continuation allowance.
            completed.put(owner, level -> bindings.economyReady(owner));
        }
        completionSteps = Map.copyOf(completed);
        currentSteps = Map.copyOf(current);
        var registeredHomes = new HashMap<CanonicalOwnerId, SubjectId>();
        var declaredHomes = Set.copyOf(bindings.activities().keySet());
        for (var entry : registered.entrySet()) {
            var area = entry.getValue().home();
            if (!entry.getKey().world().equals(bootstrap.worldId()) || !declaredHomes.contains(area))
                throw new IllegalArgumentException("economic adapter has no declared settlement: " + entry.getKey());
            registeredHomes.put(entry.getKey(), area);
            if (profileReadiness) auditProgress.computeIfAbsent(area, ignored -> new AuditProgress()).expected++;
        }
        if (!registeredHomes.keySet().containsAll(completed.keySet()) || !registeredHomes.keySet().containsAll(current.keySet()))
            throw new IllegalArgumentException("economic continuation has no registered area");
        if (profileReadiness) bindings.registerEconomicDiagnosticHomes(registeredHomes);
        readyResults = new FrontierV3ReadyResults<>(completionSteps.keySet(), currentSteps.keySet(),
                profileReadiness ? bindings::diagnosticHome : null);
        bindings.registerCurrentActivityAdapters(currentSteps.keySet());
        bindings.registerEconomicAdapters(stepsByOwner.keySet());
        bindingsView = registered.values().stream().map(RegisteredStep::binding).toList();
    }
    private static void register(Map<CanonicalOwnerId, RegisteredStep> registered, CanonicalOwnerId owner, SubjectId home, ReadyStep step) {
        register(registered, owner, home, step, Set.of());
    }
    private static void register(Map<CanonicalOwnerId, RegisteredStep> registered, CanonicalOwnerId owner, SubjectId home, ReadyStep step, Set<ProductionRecipe.Id> plannedRecipes) {
        if (registered.putIfAbsent(owner, new RegisteredStep(new Binding(owner, plannedRecipes), home, step)) != null) throw new IllegalArgumentException("duplicate resident economy owner adapter");
    }
    private boolean currentReviewsFirst;
    int pendingCurrentActivities() { return readyResults.pending(); }
    void resumeReadyResults(ServerLevel level, FrontierV3ResidentEnvironment environment, long allowanceNanos,
            java.util.function.LongSupplier spentNanos) {
        try (var service = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.READY)) {
            long remaining = allowanceNanos - spentNanos.getAsLong();
            if (remaining > 0) {
                var budget = new FrontierV3PhysicalTransitionBudget(Math.min(remaining, Math.max(1L, allowanceNanos / 2)), System::nanoTime);
                readyResults.adopt(bindings.economicCompletionCount(), this::pollCompletion, owner -> {
                    try (var ignored = FrontierV3DelayTrace.ownerService("adoption", owner, level.getGameTime())) {
                        var step = completionSteps.get(owner);
                        if (step != null) {
                            try (var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.ADOPTION, stepsByOwner.get(owner).home())) {
                                step.accept(level);
                            }
                        }
                    }
                }, budget);
            }
            // Admission and service share the host's existing reserved allowance.
            // Retaining a current key is insufficient if it then waits for the
            // ordinary physical round to reach the economic suffix again.
            resumeReadyActivities(level, environment, FrontierV3PhysicalTransitionBudget.shared(allowanceNanos, spentNanos));

        }
    }
    private void resumeReadyActivities(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
        readyResults.resume((owner, shared) -> {
            try (var ignored = FrontierV3DelayTrace.ownerService("current", owner, level.getGameTime())) {
                try (var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.CURRENT, stepsByOwner.get(owner).home())) {
                    currentSteps.get(owner).advance(level, environment, shared);
                }
            }
        }, budget);
    }
    /** Admitted work and station clocks get their own visit in the host's
     * existing rotating pass, charged to the same remaining per-tick budget. */
    void resumeActivities(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
        try (var service = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.CLOCK)) {
            boolean reviewsFirst = currentReviewsFirst; currentReviewsFirst = !currentReviewsFirst;
            while (currentDeadlines.ready(level.getGameTime()) && budget.tryStart()) {
                var owner = currentDeadlines.poll(level.getGameTime()).orElseThrow();
                if (!readyResults.requestCurrent(owner)) bindings.economicCompletionReady(owner);
            }
            if (reviewsFirst) stations.resumeCurrentReviews(level, budget);
            resumeReadyActivities(level, environment, budget);
            if (!reviewsFirst) stations.resumeCurrentReviews(level, budget);

        }
    }
    void resumeUrgent(ServerLevel level, FrontierV3ResidentEnvironment environment) { behaviours.resumeUrgent(level, environment); }
    void tick(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) { advance(level, environment, true, budget); }
    void resumeReady(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
        if (continuations.pending() == 0 && bindings.economyReadyCount() == 0 && !ownerDeadlines.ready(level.getGameTime())) return;
        advance(level, environment, false, budget);
        // Level readiness remains in these queues. Once this tick's allowance
        // is spent, the native tick callback supplies the next opportunity;
        // immediately enqueueing ourselves cannot create another CPU budget.
        if (budget.tryStart() && (continuations.pending() > 0 || bindings.economyReadyCount() > 0 || ownerDeadlines.ready(level.getGameTime()))) ready.run();
    }
    private void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, boolean audit, FrontierV3PhysicalTransitionBudget budget) {
        try (var service = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.ORDINARY)) {
            if (!demandOwnersRecovered) {
                if (bindings.finance().state().isEmpty() || bindings.trades().values().stream().anyMatch(value -> value.state().isEmpty())
                        || bindings.transports().values().stream().anyMatch(value -> value.state().isEmpty())
                        || bindings.clinicals().values().stream().anyMatch(value -> value.state().isEmpty())
                        || bindings.logistics().values().stream().anyMatch(value -> value.state().isEmpty())
                        || bindings.economies().values().stream().anyMatch(value -> value.state().isEmpty())
                        || bindings.homes().values().stream().anyMatch(value -> value.view().isEmpty())) return;
                demandOwnersRecovered = true;
            }
            if (steps.isEmpty()) return;
            int count = audit ? steps.size() : 0;
            // Future readiness is derived from current owner clocks. Completion callbacks
            // may arrive before a deadline; the short ready pass must also service game time.
            while (ownerDeadlines.ready(level.getGameTime()) && budget.tryStart()) {
                var deadline = ownerDeadlines.pollDeadline(level.getGameTime()).orElseThrow();
                if (profileReadiness) routedOrdinaryDeadlines.merge(deadline.key(), deadline.tick(), Math::min);
                bindings.economyReady(deadline.key());
            }
            int visited = 0, readyCount = continuations.pending(), ownerCount = bindings.economyReadyCount();
            while ((visited < count || readyCount > 0 || ownerCount > 0) && budget.tryStart()) {
                // Alternate addressed continuations and the ordinary owner audit.
                // Completion floods cannot starve discovery, nor can idle owners hide readiness.
                if ((readyCount > 0 || ownerCount > 0) && (continuationTurn || visited >= count)) {
                    if (ownerCount > 0 && (ownerContinuationTurn || readyCount == 0)) {
                        ownerCount--; var signal = ordinaryReady.pollFirst(bindings::routeEconomyReady, this::homeForOwner);
                        var owner = signal == null ? null : bindings.beginEconomyReady(signal);
                        if (owner != null) {
                            var step = stepsByOwner.get(owner);
                            if (step == null) throw new IllegalStateException("economic readiness names an unregistered owner: " + owner);
                            ordinaryDeadlineStarted(owner, level.getGameTime());
                            try (var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.ORDINARY, step.home())) {
                                step.step().advance(level, environment, budget);
                            }
                        }
                        ownerContinuationTurn = false; continuationTurn = false; continue;
                    }
                    ownerContinuationTurn = true;
                    readyCount--; var signal = residentReady.pollFirst(continuations::route, this::homeForResident);
                    if (signal != null) {
                        var actor = continuations.begin(signal);
                        var home = residentHomes.get(actor);
                        if (home == null) throw new IllegalStateException("household continuation has no registered owner");
                        if (profileReadiness) continuationPressure.taken(home.home.owner.subject().value(), signal.enqueuedNanos(), System.nanoTime());
                        try (var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.RESIDENT, home.home.owner.subject())) {
                            home.advanceReady(level, environment, actor);
                        }
                    }
                    continuationTurn = false;
                } else {
                    cursor = Math.floorMod(cursor, count);
                    int index = cursor++;
                    var step = steps.get(index);
                    ordinaryDeadlineStarted(step.binding().owner(), level.getGameTime());
                    try (var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.AUDIT, step.home())) {
                        step.step().advance(level, environment, budget);
                    }
                    if (profileReadiness) {
                        var progress = auditProgress.get(step.home());
                        if (progress != null) progress.visit(level.getGameTime());
                    }
                    visited++; continuationTurn = true;
                }
            }

        }
    }
    private void ordinaryDeadlineStarted(CanonicalOwnerId owner, long tick) {
        if (!profileReadiness) return;
        var deadline = routedOrdinaryDeadlines.remove(owner);
        if (deadline != null) ordinaryDeadlineService.computeIfAbsent(homeForOwner(owner), ignored -> new DeadlineService()).visit(tick, deadline);
    }

    private SubjectId homeForOwner(CanonicalOwnerId owner) {
        var registered = stepsByOwner.get(owner);
        if (registered == null) throw new IllegalStateException("economic signal has no registered area: " + owner);
        return registered.home();
    }

    private SubjectId homeForCompletion(CanonicalOwnerId owner) {
        if (!completionSteps.containsKey(owner) && !currentSteps.containsKey(owner))
            throw new IllegalStateException("completion signal has no registered adopter: " + owner);
        return homeForOwner(owner);
    }

    private SubjectId homeForResident(SubjectId resident) {
        var home = residentHomes.get(resident);
        if (home == null) throw new IllegalStateException("household continuation has no registered area: " + resident);
        return home.home.owner.subject();
    }

    private CanonicalOwnerId pollCompletion() {
        var signal = completionReady.pollFirst(bindings::routeEconomicCompletion, this::homeForCompletion);
        return signal == null ? null : bindings.beginEconomicCompletion(signal);
    }

    private void wake(SubjectId actor) {
        continuations.offer(actor);
        ready.run();
    }
    Map<String, Object> readinessDiagnostic(long tick) {
        if (!profileReadiness) return Map.of("perHomeReadinessEnabled", false);
        var audits = new TreeMap<String, Object>();
        auditProgress.forEach((home, progress) -> audits.put(home.value(), Map.of(
                "registeredSteps", progress.expected, "visitedInRound", progress.visited,
                "completeRounds", progress.completeRounds, "lastCompleteTick", progress.lastCompleteTick,
                "lastServiceTick", progress.lastServiceTick)));
        var continuing = continuationPressure.snapshot(continuations.outstanding(), signal -> {
            var home = residentHomes.get(signal.key());
            return home == null ? "unattributed" : home.home.owner.subject().value();
        }, signal -> signal.key().value(), FrontierV3ReadySignalQueue.Signal::enqueuedNanos, System.nanoTime());
        var serviced = new TreeMap<String,Object>();
        ordinaryDeadlineService.forEach((home, totals) -> serviced.put(home.value(), totals.diagnostic()));
        return Map.of("perHomeReadinessEnabled", true, "currentByHome", readyResults.diagnostic(),
                "residentContinuationsByHome", continuing, "auditByHome", audits,
                "ordinaryDeadlinesByHome", expiredDeadlines(ownerDeadlines, tick),
                "currentDeadlinesByHome", expiredDeadlines(currentDeadlines, tick),
                "routedOrdinaryDeadlinesByHome", routedDeadlines(tick), "ordinaryDeadlineServiceByHome", serviced);
    }
    private Map<String, Object> routedDeadlines(long tick) {
        var grouped = new TreeMap<String, List<FrontierV3DueQueue.ReadyDeadline<CanonicalOwnerId>>>();
        routedOrdinaryDeadlines.forEach((owner, deadline) -> grouped.computeIfAbsent(homeForOwner(owner).value(), ignored -> new ArrayList<>())
                .add(new FrontierV3DueQueue.ReadyDeadline<>(owner, deadline)));
        var result = new TreeMap<String, Object>();
        grouped.forEach((home, entries) -> {
            var earliest = entries.stream().min(Comparator.comparingLong(FrontierV3DueQueue.ReadyDeadline::tick)).orElseThrow();
            result.put(home, Map.of("depth", entries.size(), "oldestDeadlineTick", earliest.tick(), "oldestLagTicks", Math.max(0L, tick-earliest.tick()),
                    "oldestReadyKey", earliest.key().kind().name() + "/" + earliest.key().subject().value()));
        });
        return result;
    }

    private Map<String, Object> expiredDeadlines(FrontierV3DueQueue<CanonicalOwnerId> deadlines, long tick) {
        var grouped = new TreeMap<String, List<FrontierV3DueQueue.ReadyDeadline<CanonicalOwnerId>>>();
        for (var entry : deadlines.expired(tick))
            grouped.computeIfAbsent(bindings.diagnosticHome(entry.key()), ignored -> new ArrayList<>()).add(entry);
        var facts = new TreeMap<String, Object>();
        grouped.forEach((home, entries) -> facts.put(home, Map.of("depth", entries.size(),
                "oldestDeadlineTick", entries.getFirst().tick(), "oldestLagTicks", tick - entries.getFirst().tick(),
                "oldestReadyKey", entries.getFirst().key().kind().name() + "/" + entries.getFirst().key().subject().value())));
        return facts;
    }
    String diagnostic(SubjectId actor) {
        var resident = residents.get(actor); if (resident == null) return "";
        var home = homes.stream().filter(value -> value.home.owner.subject().equals(resident.declaration().settlementId())).findFirst().orElse(null);
        if (home == null) return "";
        var due = home.due.deadline(actor); var navigation = home.navigation.get(actor); var producer = home.producers.get(actor);
        var economy = bindings.economies().get(resident.declaration().settlementId()).state().orElse(null);
        String workKinds = economy == null ? "null" : economy.permissions().priorities().entrySet().stream()
                .filter(entry -> entry.getValue().containsKey(actor)).map(entry -> "\"" + entry.getKey().name() + "\"").sorted()
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        return ",\"economicWorkKinds\":" + workKinds + ",\"householdReviewTick\":" + home.reviewedAt.getOrDefault(actor, -1L) + ",\"householdReviewPending\":" + home.reviews.containsKey(actor)
                + ",\"householdNextReview\":" + due.orElse(-1) + ",\"bodyStockIdle\":" + FrontierV3OwnedBodyStock.idle(bindings, actor)
                + ",\"householdColdRequest\":" + home.coldPins.containsKey(actor)
                + ",\"movementRefusal\":" + DIAGNOSTIC_JSON.toJson(resident.routeRefusalDiagnostic())
                + ",\"productionPermitted\":" + (economy != null && economy.permissions().permits(ResidentWorkKind.PRODUCTION, actor))
                + ",\"miningPermitted\":" + (economy != null && economy.permissions().permits(ResidentWorkKind.EXTRACTION, actor))
                + (producer == null ? "" : producer.diagnostic())
                + (navigation == null ? "" : navigation.diagnostic())
                + Optional.ofNullable(home.plans.get(actor)).map(FrontierV3OwnedMealPlanning::diagnostic).orElse("") + fieldDiagnostic(resident.declaration().settlementId(), actor)
                + forestDiagnostic(resident.declaration().settlementId(), actor) + miningDiagnostic(resident.declaration().settlementId(), actor) + behaviours.diagnostic(actor);
    }
    private String miningDiagnostic(SubjectId home, SubjectId actor) {
        var mine = bindings.extractions().get(home); if (mine == null || mine.state().isEmpty()) return "";
        var state = mine.state().orElseThrow(); var job = state.jobs().get(actor);
        return ",\"miningRevision\":" + state.revision() + ",\"miningSources\":" + state.sources().size() + ",\"miningJobs\":" + state.jobs().size()
                + ",\"miningRemainingBlocks\":" + state.sources().values().stream().mapToLong(source -> source.deposit().cells().values().stream()
                    .filter(cell -> cell.disposition() == io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionDeposit.Disposition.PRESENT).count()).sum()
                + ",\"miningLandPending\":" + state.pending().isPresent() + ",\"minerColdBodyPinned\":" + mine.coldBusy(actor)
                + ",\"minerPhase\":\"" + (job == null ? "NONE" : job.phase()) + "\""
                + ",\"minerTarget\":" + (job == null ? "null" : job.goal().map(target -> FrontierV3ServerDiagnostic.position(target.support().offset(0, 1, 0))).orElse("null"));
    }
    private String forestDiagnostic(SubjectId home, SubjectId actor) {
        var forest = bindings.forestries().get(home); if (forest == null || forest.state().isEmpty()) return "";
        var state = forest.state().orElseThrow(); var job = state.jobs().get(actor);
        return ",\"forestRevision\":" + state.revision() + ",\"forestSources\":" + state.sources().size() + ",\"forestJobs\":" + state.jobs().size()
                + ",\"forestRemainingLogs\":" + state.sources().values().stream().mapToInt(value -> value.tree().remaining()).sum()
                + ",\"forestColdSources\":" + state.sources().values().stream().filter(value -> value.surface().filter(ForestrySurface::cold).isPresent()).count()
                + ",\"forestLandPending\":" + state.pending().isPresent() + ",\"foresterColdBodyPinned\":" + forest.coldBusy(actor)
                + ",\"foresterPhase\":\"" + (job == null ? "NONE" : job.phase()) + "\""
                + ",\"foresterTarget\":" + (job == null ? "null" : job.goal().map(target -> FrontierV3ServerDiagnostic.position(target.support().offset(0, 1, 0))).orElse("null"))
                + ",\"foresterWorkComplete\":" + (job != null && job.work().filter(work -> work.progress().complete()).isPresent())
                + ",\"foresterStockPending\":" + (job != null && job.stock().isPresent()) + ",\"foresterToolPending\":" + (job != null && job.toolRequest().isPresent());
    }
    private String fieldDiagnostic(SubjectId home, SubjectId actor) {
        var fields = bindings.cultivations().get(home); if (fields == null || fields.state().isEmpty()) return "";
        var state = fields.state().orElseThrow(); var job = state.jobs().get(actor);
        var cells = state.fields().cycles().values().stream().flatMap(cycle -> cycle.layout().cells().stream().map(cell -> cycle.cell(cell.id()))).toList();
        var first = state.fields().cycles().entrySet().stream().sorted(Map.Entry.comparingByKey()).flatMap(entry -> entry.getValue().layout().cells().stream()).findFirst();
        var firstSource = state.fields().cycles().keySet().stream().sorted().findFirst().map(state.surfaces()::get);
        return ",\"fieldPlantTick\":" + state.plantTick() + ",\"fieldCount\":" + state.fields().declarations().size() + ",\"fieldCells\":" + cells.size() + ",\"fieldJobs\":" + state.jobs().size()
                + ",\"fieldLandPlanning\":" + DIAGNOSTIC_JSON.toJson(cultivation.observations(home))
                + ",\"fieldColdSources\":" + state.surfaces().values().stream().filter(CultivationSurface::cold).count()
                + ",\"fieldSavedCells\":" + state.surfaces().values().stream().mapToInt(surface -> surface.saved().size()).sum()
                + ",\"fieldPendingColumns\":" + state.surfaces().values().stream().mapToInt(surface -> surface.pending().size()).sum()
                + ",\"fieldLoadingColumns\":" + state.surfaces().values().stream().mapToInt(surface -> surface.loading().size()).sum()
                + ",\"fieldFirstSourceCold\":" + firstSource.filter(CultivationSurface::cold).isPresent()
                + ",\"farmerColdBodyPinned\":" + fields.coldBusy(actor)
                + ",\"fieldGrowing\":" + cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.GROWING).count()
                + ",\"fieldMature\":" + cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.MATURE).count()
                + ",\"fieldBare\":" + cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.ABSENT).count()
                + ",\"fieldBlocked\":" + cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.OBSTRUCTED || cell.workAccessBlocked()).count()
                + ",\"firstFieldCrop\":" + first.map(cell -> FrontierV3ServerDiagnostic.position(cell.crop())).orElse("null")
                + ",\"farmerPhase\":\"" + (job == null ? "NONE" : job.phase()) + "\""
                + ",\"farmerTarget\":" + (job == null ? "null" : job.goal().map(target -> FrontierV3ServerDiagnostic.position(target.support().offset(0, 1, 0))).orElse("null"))
                + ",\"farmerCellOutcome\":\"" + (job == null ? "NONE" : job.work().map(work -> work.outcome().name()).orElse("NONE")) + "\""
                + ",\"farmerWorkComplete\":" + (job != null && job.work().filter(work -> work.progress().complete()).isPresent())
                + ",\"farmerStockPending\":" + (job != null && job.stock().isPresent())
                + ",\"farmerToolPending\":" + (job != null && job.toolRequest().isPresent());
    }
    private Optional<ActorActuationFacts> facts(SubjectId actor) {
        var resident = residents.get(actor); if (resident == null || resident.failed()) return Optional.empty();
        var authority = resident.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
        var body = resident.bodyView().map(value -> value.state().body()).orElse(null);
        if (authority == null || body == null) return Optional.empty();
        return Optional.of(ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority));
    }
    private Optional<ActorActuationId> actuation(ServerLevel level, ActorActuationFacts facts) {
        var binding = facts.body().orElse(null); var execution = facts.execution().orElse(null);
        if (binding == null || execution == null || binding.phase() != FencedRecoveryPhase.RUNNING || !facts.executionAdmitted()) return Optional.empty();
        var captured = new ActorActuationId(new ActorBodyId(facts.actorId(), binding.authorityEpoch()), execution);
        var entity = level.getEntity(ActorBodyId.entityId(facts.world(), facts.actorId()));
        return entity instanceof Villager resident && FrontierV3ActorActuation.current(facts, captured, resident) ? Optional.of(captured) : Optional.empty();
    }
    private final class Home {
        final FrontierV3SecurityOwners.ActivityHandle home;
        final FrontierV3SecurityOwners.ResourceHandle stock;
        final FrontierV3OwnedResourceExecutor resources;
        final FrontierV3OwnedCargo productionReturns;
        final FrontierV3DueQueue<SubjectId> due = new FrontierV3DueQueue<>(Comparator.naturalOrder());
        final FrontierV3DueQueue<SubjectId> mealDeadlines = new FrontierV3DueQueue<>(Comparator.naturalOrder());
        volatile io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope continuationTraceScope;
        final FrontierV3ActivityContinuations mealArrivals;
        final FrontierV3ActivityContinuations mealSteering;
        SettlementActivityState mealClockState;
        ResourceStockChange reviewedStock;
        SubjectId timedMealReview;
        final java.util.concurrent.atomic.AtomicBoolean stockExecutionReady = new java.util.concurrent.atomic.AtomicBoolean();
        final Map<SubjectId, FrontierV3OwnedMealPlanning> plans = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Set<SubjectId> revisitAfterReview = java.util.concurrent.ConcurrentHashMap.newKeySet();
        FrontierV3OwnedResourceExecutor.Step stockStep;
        ServerLevel nativeLevel;
        SettlementActivityState previous;
        SettlementEconomyState previousEconomy;
        final List<FrontierV3SecurityOwners.StationHandle> machines;
        final FrontierV3OwnedEquipmentTransactions equipmentTransactions;
        final Map<SubjectId,FrontierV3OwnedProductionPlanning> producers = new HashMap<>();
        final Map<SubjectId, FrontierV3FollowingApproach> productionRecovery = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentReceiving> productionEquipmentReturns = new HashMap<>();
        final Map<FrontierV3RejectedApproach.Contact, FrontierV3RejectedApproach> productionRefusals = new HashMap<>();
        final Map<SubjectId, Long> reviewedAt = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange> coldPins = new HashMap<>();
        final Map<SubjectId, ResourceStockSourceTransfer> sourcePins = new HashMap<>();
        final Map<SubjectId, CompletableFuture<PersistentSettlementActivity.Receipt>> reviews = new LinkedHashMap<>();
        final Map<SubjectId, ResidentSeatProgress> seatReviews = new HashMap<>();
        final Map<SubjectId, FrontierV3SeatAttempt> seatAttempts = new HashMap<>();
        final Set<io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace> restingPlaces;
        /** Since when a person has had nothing to do. */
        final Map<SubjectId, Long> vacantSince = new HashMap<>();
        final Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace> ownBeds;
        CompletableFuture<Optional<List<MaterialSourceSelection.Slice>>> transfer;
        ResourceStockChange.Borrow transferAccess;
        Home(FrontierV3SecurityOwners.ActivityHandle home) {
            this.home = home; stock = Objects.requireNonNull(bindings.resources().get(home.owner.subject()));
            productionReturns = new FrontierV3OwnedCargo(home.owner,
                    () -> home.state().map(state -> state.people().entrySet().stream()
                            .filter(entry -> entry.getValue().production().filter(job -> job.stage() == SettlementActivityState.Stage.ACTIVE && job.materialReturn().isPresent()).isPresent())
                            .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet())).orElse(Set.of()),
                    stock, bindings, residents, ready, execution -> wake(execution.actorId()));
            mealArrivals = FrontierV3ActivityContinuations.traced(home.owner, "meal-arrival", () -> continuationTraceScope);
            mealSteering = FrontierV3ActivityContinuations.traced(home.owner, "meal-steering", () -> continuationTraceScope);
            home.workerPreparations = () -> producers.values().stream().flatMap(value -> value.observation().stream()).toList();
            residents.values().stream().filter(person -> person.declaration().settlementId().equals(home.owner.subject())).forEach(person -> {
                var actor = person.declaration().id();
                Runnable changed = () -> {
                    stations.publicationChanged(person.bodyId()); stations.publicationChanged(person.authorityId());
                    wake(actor);
                    meal(actor).filter(value -> mealContactReady(value, person))
                            .ifPresent(value -> signalMealArrival(value.activity().executionId()));
                };
                person.onBodyChange(home.owner, changed);
                person.onAuthorityChange(home.owner, changed);
            });
            equipmentTransactions = new FrontierV3OwnedEquipmentTransactions(bindings, system, ready, FrontierV3ResidentEconomy.this::facts);
            var places = bootstrap.ruleset().residentLife().rest().isEmpty() ? List.<io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace>of()
                    : io.farfrontier.palemirror.frontier.v3.model.seating.BedPlaces.of(bootstrap, home.owner.subject());
            restingPlaces = LeisurePlaces.resting(bootstrap, home.owner.subject()); ownBeds = io.farfrontier.palemirror.frontier.v3.model.seating.BedPlaces.assigned(places,
                    residents.values().stream().filter(person -> person.declaration().settlementId().equals(home.owner.subject())).map(person -> person.declaration().id()).toList());
            machines = bindings.stations().values().stream().filter(value -> value.stock.owner.equals(stock.owner)).toList();
            machines.forEach(machine -> machine.onLifecycleChange(home.owner, () -> {
                // Only immutable published state is read off-thread. The existing
                // actor continuation owns the main-thread/in-flight-review relay.
                home.state().ifPresent(state -> state.people().forEach((actor, person) -> person.production()
                        .filter(job -> job.station().id().equals(machine.owner.subject())).ifPresent(job -> wake(actor))));
            }));
            resources = new FrontierV3OwnedResourceExecutor(stock.owner, home.owner, stock.actor, system, new FrontierV3OwnedResourceExecutor.Source() {
                public Optional<FrontierV3OwnedResourceExecutor.Access> current() {
                    return stock.read().map(read -> {
                        var pending = read.state().pending().get(home.owner);
                        var nativeAccess = Optional.<FrontierV3OwnedResourceExecutor.NativeAccess>empty();
                        if (pending != null && pending.request() instanceof ResourceStockChange.Transfer request && request.order() instanceof ActorContainerItemOrder order) {
                            var source = stock.sources.get(order.containerEndpoint().containerId());
                            if (source != null) nativeAccess = facts(order.actorId()).map(actor -> new FrontierV3OwnedResourceExecutor.NativeAccess(actor, source,
                                    transferAdmitted(order.actorId(), request)));
                        }
                        return new FrontierV3OwnedResourceExecutor.Access(read, nativeAccess);
                    });
                }
                public boolean stillAdmitted(ResourceStockChange.Prepared request) {
                    if(request instanceof ResourceStockSourceTransfer transfer)return sourceTransferAdmitted(transfer);
                    var hot=request.hotActuation().orElse(null);if(hot==null)return false;
                    var actor = hot.body().actorId(); var person = residents.get(actor);
                    var authority = person.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
                    var body = person.bodyView().map(value -> value.state().body()).orElse(null);
                    if (authority == null || body == null) return true; // missing publication is not an absence proof
                    if (!authority.permitsActuation(hot.execution())) return false;
                    var binding = body.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
                    if (binding == null || binding.authorityEpoch() != hot.body().physicalEpoch() || binding.phase() != FencedRecoveryPhase.RUNNING) return false;
                    var activity = meal(actor).filter(value -> value.activity().executionId().equals(hot.execution())).orElse(null);
                    var production = production(actor).filter(value -> value.admission().successor().equals(hot.execution())).orElse(null);
                    var entity = nativeLevel == null ? null : nativeLevel.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                    if (entity instanceof Villager resident && (activity != null && !FrontierV3MealContact.arrived(nativeLevel, resident, activity)
                            || production != null && !FrontierV3SemanticMovement.arrived(nativeLevel, resident, production.target()))) return false;
                    if (request instanceof ResourceStockChange.Transfer transfer && transfer.order() instanceof ActorContainerItemOrder order) {
                        var source = stock.sources.get(order.containerEndpoint().containerId()); if (source == null) return false;
                        var at = source.surface().position(); var position = new net.minecraft.core.BlockPos(at.x(), at.y(), at.z());
                        if (nativeLevel != null && FrontierV3LoadedWorld.ready(nativeLevel, position)
                                && FrontierV3FixedContainerProviders.inspect(nativeLevel, position, source.container()).isEmpty()) return false;
                    }
                    return true;
                }
                public Optional<ResourceStockGenesis.Source> fixedSource(SubjectId container) {return Optional.ofNullable(stock.sources.get(container));}
                public boolean sourceTransferCurrent(ServerLevel level,ResourceStockSourceTransfer request) {
                    return sourceTransferAdmitted(request) && sourceActorCurrent(level, request.access(), request.actor());
                }
                public boolean sourceActorCurrent(ServerLevel level, ResourceStockChange.Borrow access, ResourceStockColdChange.Actor actor) {
                    var person = residents.get(actor.id());
                    return person != null && person.bodyView().map(value -> value.state()).equals(Optional.of(actor.state()))
                            && person.authorityView().map(value -> value.state().current()).equals(Optional.of(Optional.of(access.activity())))
                            && FrontierV3BodyVacancy.read(level, actor.state()).equals(Optional.of(actor.vacancy()));
                }
                public boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual) {
                    return bindings.equipment().values().stream().anyMatch(value -> value.state().filter(state -> !state.retired()
                            && state.item().custody().equals(slot) && FrontierV3ExactItemPresentation.exactMatch(actual, state.item())).isPresent());
                }
                public Optional<ActorActuationFacts> consumption(ResourceStockChange.Consume request) { return facts(request.actuation().body().actorId()); }
                public boolean consumptionAdmitted(ResourceStockChange.Consume request, Villager resident) {
                    return meal(request.actuation().body().actorId()).filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE
                            && value.activity().executionId().equals(request.actuation().execution()) && value.activity().phase() == ResidentMeal.Phase.CONSUME
                            && resident.level().getGameTime() - value.phaseAt() >= bootstrap.ruleset().residentLife().routines().eatingTicks()
                            && FrontierV3MealContact.arrived((ServerLevel) resident.level(), resident, value)).isPresent();
                }
            }, this::wakeStock, Duration.ofSeconds(3));
        }
        Optional<SettlementActivityState.Meal> meal(SubjectId actor) { return home.state().flatMap(state -> Optional.ofNullable(state.people().get(actor))).flatMap(SettlementActivityState.Person::meal); }
        Optional<HouseholdProductionJob> production(SubjectId actor) { return home.state().flatMap(state -> Optional.ofNullable(state.people().get(actor))).flatMap(SettlementActivityState.Person::production); }
        boolean transferAdmitted(SubjectId actor, ResourceStockChange.Transfer request) {
            return meal(actor).filter(value -> value.activity().executionId().equals(request.actuation().execution()) && value.activity().phase() == ResidentMeal.Phase.TAKE).isPresent()
                    || production(actor).filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE && value.admission().successor().equals(request.actuation().execution())
                        && (value.phase() == HouseholdProductionJob.Phase.TAKE || value.phase() == HouseholdProductionJob.Phase.PLACE) && value.interaction().equals(request.order())).isPresent();
        }
        boolean sourceTransferAdmitted(ResourceStockSourceTransfer request) {
            return home.state().flatMap(SettlementActivityState::stock).filter(use -> use.request().equals(request)).isPresent()
                    && meal(request.actorId()).filter(value -> value.stage()==SettlementActivityState.Stage.ACTIVE
                        && value.activity().executionId().equals(request.access().activity().execution()) && value.activity().phase()==ResidentMeal.Phase.TAKE
                        && value.supply().equals(request.order())).isPresent();
        }
        private void wakeStock() {
            stockExecutionReady.set(true);
            bindings.economicCompletionReady(home.owner);
            ready.run();
        }
        private void signalMealArrival(ActorExecutionId execution) {
            if (mealArrivals.requestService(execution)) {
                bindings.economicCompletionReady(home.owner);
                ready.run();
            }
        }
        private void wakeNavigation(SubjectId actor) {
            var active = meal(actor).filter(Home::mealMoving).orElse(null);
            if (active == null) {
                wake(actor);
                return;
            }
            if (mealSteering.signal(active.activity().executionId())) {
                bindings.economicCompletionReady(home.owner);
                ready.run();
            }
        }
        private static boolean mealMoving(SettlementActivityState.Meal meal) {
            if (meal.stage() != SettlementActivityState.Stage.ACTIVE) return false;
            return switch (meal.activity().phase()) {
                case MOVE, CLEAR_ACCESS, MOVE_TO_DINING -> true;
                default -> false;
            };
        }
        private static boolean mealContactReady(SettlementActivityState.Meal meal, FrontierV3ResidentOwners.ResidentHandle resident) {
            return resident.bodyView().filter(body -> mealContactReady(meal, body.state(),
                    resident.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null))).isPresent();
        }
        private static boolean mealContactReady(SettlementActivityState.Meal meal, ActorBodyOwnerState body, ResidentAuthorityState authority) {
            if (body.travel().isPresent()) return false;
            if (meal.stage() == SettlementActivityState.Stage.ADMITTING)
                return authority != null && authority.permitsActuation(meal.admission().successor());
            if (meal.stage() != SettlementActivityState.Stage.ACTIVE) return false;
            var at = body.body().location().supportingSurface();
            return switch (meal.activity().phase()) {
                case MOVE, MOVE_TO_DINING -> meal.station().equals(at);
                case CLEAR_ACCESS -> meal.station().equals(at) || meal.supply().station().equals(at)
                        || body.lastAccepted().map(ActorBodyOwnerEvent::change).filter(ActorBodyOwnerEvent.TravelCheckpointed.class::isInstance).isPresent();
                default -> false;
            };
        }
        private OptionalLong admittedMealDeadline(SettlementActivityState.Meal meal) {
            if (meal.stage() == SettlementActivityState.Stage.CLEARING || meal.stage() == SettlementActivityState.Stage.RELEASING)
                return OptionalLong.of(meal.phaseAt());
            if (meal.stage() != SettlementActivityState.Stage.ACTIVE) return OptionalLong.empty();
            return switch (meal.activity().phase()) {
                case TAKE -> OptionalLong.of(meal.phaseAt());
                case CONSUME -> OptionalLong.of(Math.addExact(meal.phaseAt(), bootstrap.ruleset().residentLife().routines().eatingTicks()));
                default -> OptionalLong.empty();
            };
        }
        private void observeMealDeadlines(SettlementActivityState state, long tick) {
            if (state == mealClockState) return;
            var before = mealClockState;
            mealClockState = state;
            boolean tracing = FrontierV3DelayTrace.mealsEnabled();
            state.people().forEach((actor, person) -> {
                var meal = person.meal();
                var old = before == null ? null : before.people().get(actor);
                boolean changed = old == null || !old.meal().equals(meal);
                if (tracing && meal.isPresent()) {
                    var use = state.stock().filter(value -> value.resident().equals(actor));
                    if (changed || !before.stock().filter(value -> value.resident().equals(actor)).equals(use))
                        FrontierV3DelayTrace.mealProgress(tick, actor, meal.orElseThrow(),
                                use.map(value -> value.request().getClass().getSimpleName()).orElse(""), person.mealsConsumed());
                }
                if (!changed) return;
                meal.ifPresent(value -> {
                    var resident = residents.get(actor);
                    if (mealContactReady(value, resident))
                        signalMealArrival(value.activity().executionId());
                    if (mealMoving(value) && resident.actuationFacts().flatMap(ActorActuationFacts::body)
                            .filter(body -> body.phase() == FencedRecoveryPhase.RUNNING).isPresent()) wakeNavigation(actor);
                });
                mealDeadlines.cancel(actor);
                meal.ifPresent(value -> admittedMealDeadline(value).ifPresent(at -> mealDeadlines.schedule(actor, at)));
            });
        }
        private void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            var state = home.state().orElse(null);
            var resourcesAtReview = stock.state().orElse(null);
            if (state == null || resourcesAtReview == null || home.failed() || stock.failed()) return;
            long tick = level.getGameTime();
            observeMealDeadlines(state, tick);
            var use = state.stock().orElse(null);
            if (use != null && resumeMealStock(level, environment, budget, state, resourcesAtReview, use)) return;
            if (use == null) reviewedStock = null;
            var awaiting = reviews.get(timedMealReview);
            if (awaiting != null && !awaiting.isDone()) return;
            if (resumeMealArrival(level, environment, budget, state.stock())) return;
            if (use != null || !mealDeadlines.ready(tick)) {
                if (use == null) mealDeadlines.firstDeadline().ifPresent(at -> currentDeadlines.schedule(home.owner, at));
                resumeMealSteering(level, environment, budget);
                return;
            }
            if (!budget.tryStart()) { bindings.economicCompletionReady(home.owner); return; }
            var actor = mealDeadlines.poll(tick, candidate -> !reviews.containsKey(candidate), candidate -> {
                var pending = reviews.get(candidate);
                return pending == null || pending.isDone();
            }).orElse(null);
            if (actor == null) {
                resumeMealSteering(level, environment, budget);
                return;
            }
            timedMealReview = actor;
            advanceReady(level, environment, actor, true);
            if (mealDeadlines.ready(tick)) {
                if (!reviews.containsKey(actor)) bindings.economicCompletionReady(home.owner);
            } else mealDeadlines.firstDeadline().ifPresent(at -> currentDeadlines.schedule(home.owner, at));
            if (mealSteering.hasReady()) bindings.economicCompletionReady(home.owner);
        }
        private void resumeMealSteering(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            var candidates = mealSteering.eligible(actor -> meal(actor).filter(Home::mealMoving)
                    .map(value -> value.activity().executionId()).orElse(null), Optional.empty());
            if (candidates.isEmpty()) return;
            if (budget.tryStart()) mealSteering.next(candidates).ifPresent(execution -> {
                var actor = execution.actorId();
                var resident = residents.get(actor);
                if (resident.actuationFacts().filter(facts -> facts.execution().filter(execution::equals).isPresent())
                        .flatMap(ActorActuationFacts::body).filter(body -> body.phase() == FencedRecoveryPhase.RUNNING).isPresent())
                    navigation(resident).advance(level, environment);
            });
            if (mealSteering.hasReady()) bindings.economicCompletionReady(home.owner);
        }
        private boolean resumeMealStock(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget,
                SettlementActivityState state, ResourceStockState resourcesAtReview, SettlementActivityState.StockUse use) {
            if (home.state().orElse(null) != state) { bindings.economicCompletionReady(home.owner); return true; }
            var request = use.request();
            if (request instanceof ResourceStockChange.Prepared prepared
                    && Optional.ofNullable(resourcesAtReview.pending().get(home.owner)).filter(pending -> pending.request().equals(prepared)).isPresent()) {
                if (!budget.tryStart()) { bindings.economicCompletionReady(home.owner); return true; }
                nativeLevel = level; continuationTraceScope = FrontierV3ActivityTrace.scope(level, home.owner.subject());
                resources.advance(level);
                return false;
            }
            if (!resourcesAtReview.accepted(request) || request.equals(reviewedStock) && !stockExecutionReady.get()) return false;
            var pending = reviews.get(use.resident());
            if (pending != null && !pending.isDone()) return false;
            if (!budget.tryStart()) { bindings.economicCompletionReady(home.owner); return true; }
            stockExecutionReady.set(false);
            reviewedStock = request;
            advanceReady(level, environment, use.resident(), true);
            return true;
        }
        private boolean resumeMealArrival(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget,
                Optional<SettlementActivityState.StockUse> stockUse) {
            // Keep the wake queued until this resident's previous stock operation closes.
            var releasing = stockUse.map(SettlementActivityState.StockUse::resident).orElse(null);
            var eligible = mealArrivals.eligible(actor -> meal(actor)
                    .filter(value -> mealContactReady(value, residents.get(actor)))
                    .map(value -> value.activity().executionId()).orElse(null), Optional.empty()).stream()
                    .filter(execution -> !execution.actorId().equals(releasing))
                    .filter(execution -> {
                        var pending = reviews.get(execution.actorId());
                        return pending == null || pending.isDone();
                    }).toList();
            if (eligible.isEmpty()) return false;
            if (!budget.tryStart()) { bindings.economicCompletionReady(home.owner); return true; }
            var execution = mealArrivals.next(eligible);
            if (execution.isEmpty()) { bindings.economicCompletionReady(home.owner); return true; }
            var actor = execution.orElseThrow().actorId();
            timedMealReview = actor;
            advanceReady(level, environment, actor, true, execution);
            if (!reviews.containsKey(actor) && (mealArrivals.hasReady() || mealSteering.hasReady() || mealDeadlines.ready(level.getGameTime())))
                bindings.economicCompletionReady(home.owner);
            return true;
        }
        /** Adopt one answered resident review; the ordinary lane owns its next decision. */
        void adoptCompleted(ServerLevel level) {
            for (var entry : reviews.entrySet()) if (entry.getValue().isDone()) {
                var actor = entry.getKey(); var future = entry.getValue();
                publishReview(actor, future, level.getGameTime()); reviews.remove(actor);
                if (reviews.values().stream().anyMatch(CompletableFuture::isDone)) bindings.economicCompletionReady(home.owner);
                return;
            }
        }
        /** One already-admitted ready transition; never an unbounded household rescan. */
        void advanceReady(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor) {
            advanceReady(level, environment, actor, false);
        }
        private void advanceReady(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, boolean admittedOnly) {
            advanceReady(level, environment, actor, admittedOnly, Optional.empty());
        }
        private void advanceReady(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, boolean admittedOnly,
                Optional<ActorExecutionId> arrivalExecution) {
            nativeLevel = level; continuationTraceScope = FrontierV3ActivityTrace.scope(level, home.owner.subject());
            if (home.failed() || stock.failed()) throw new IllegalStateException("household participant stopped");
            if (home.state().isEmpty() || stock.read().isEmpty()) return;
            var pending = reviews.get(actor);
            if (pending != null) {
                if (!pending.isDone()) {
                    revisitAfterReview.add(actor);
                    if (pending.isDone()) wake(actor); // Completion may race the addressed input change.
                    return;
                }
                revisitAfterReview.remove(actor);
                publishReview(actor, pending, level.getGameTime()); reviews.remove(actor);
            }
            var use = home.state().orElseThrow().stock();
            if (arrivalExecution.isPresent()) {
                if (meal(actor).filter(value -> arrivalExecution.orElseThrow().equals(value.activity().executionId()))
                        .filter(value -> mealContactReady(value, residents.get(actor))).isEmpty()) return;
            } else if (admittedOnly && use.filter(value -> value.resident().equals(actor)).isEmpty()
                    && meal(actor).filter(value -> admittedMealDeadline(value).orElse(Long.MAX_VALUE) <= level.getGameTime()).isEmpty()) return;
            if (use.filter(value -> value.resident().equals(actor)).isPresent()) resources.advance(level);
            due.schedule(actor, level.getGameTime());
            var selected = due.poll(level.getGameTime(), actor::equals).orElseThrow();
            if (!selected.equals(actor)) throw new IllegalStateException("addressed household wake lost its resident");
            review(level, environment, actor, arrivalExecution.isPresent());
        }
        private void publishReview(SubjectId actor, CompletableFuture<PersistentSettlementActivity.Receipt> future, long tick) {
            var seatReview = seatReviews.remove(actor);
            try {
                var receipt = future.join();
                if (seatReview != null && residents.get(actor).authorityView().filter(value -> value.state().alive()).isPresent())
                    FrontierV3SeatAttempt.accepted(seatReview.expected(), seatReview.next(), receipt.accepted(),
                            Optional.ofNullable(receipt.state().people().get(actor)).flatMap(Home::seat))
                            .ifPresent(attempt -> seatAttempts.putIfAbsent(actor, attempt));
                home.published(new PersistentSettlementActivity.Projection(receipt.state().revision(), receipt.state()));
                if (!receipt.accepted()) {
                    receipt.state().stock().filter(use -> use.resident().equals(actor) && use.request().equals(reviewedStock))
                            .ifPresent(use -> reviewedStock = null);
                }
                var pin = coldPins.get(actor);
                var nativePin=sourcePins.get(actor);
                if(nativePin!=null && receipt.state().stock().filter(value -> value.request().equals(nativePin)).isEmpty()) {
                    stock.completeSourceTransfer(nativePin);sourcePins.remove(actor);
                }
                if (pin != null && receipt.state().stock().filter(value -> value.request().equals(pin)).isEmpty()) {
                    stock.completeCold(pin); coldPins.remove(actor);
                }
            } catch (java.util.concurrent.CompletionException unavailable) {
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_HOUSEHOLD_REVIEW_RETRY actor={} cause={}", actor, unavailable.getCause().toString());
            }
            schedule(actor, tick + 1);
        }
        private void awaitReview(SubjectId actor, SettlementActivityState basis, CompletableFuture<PersistentSettlementActivity.Receipt> future) {
            reviews.put(actor, future);
            future.whenComplete((receipt, failure) -> {
                bindings.economicCompletionReady(home.owner);
                // An unchanged review waits for changed inputs or its ordinary audit;
                // do not turn acknowledgements into a20Hz empty-review/write loop.
                if (revisitAfterReview.remove(actor) || failure != null || !Objects.equals(basis.people().get(actor), receipt.state().people().get(actor))
                        || !basis.stock().equals(receipt.state().stock())) wake(actor);
                else ready.run();
            });
        }
        void schedule(SubjectId actor, long tick) { due.schedule(actor, tick); }
        void sync(long tick) {
            var state = home.state().orElse(null); if (state == null || state == previous) return;
            var economy = bindings.economies().get(home.owner.subject()).state().orElse(null);
            var scope = FrontierV3ActivityTrace.scope(nativeLevel, home.owner.subject());
            state.people().forEach((actor, person) -> {
                if (previous != null && person.equals(previous.people().get(actor))) return;
                var priorMeal = previous == null ? Optional.<SettlementActivityState.Meal>empty() : previous.people().get(actor).meal();
                if (scope != null && !priorMeal.equals(person.meal())) person.meal().ifPresent(meal ->
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, meal.activity().executionId(),
                                "meal-journey", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.STATE,
                                meal.activity().phase().name(), meal.stage().name(), meal.activity().claimId().value(), tick, state.revision(), "",
                                Map.of("diningChosen", meal.chosenDining().isPresent(), "carried", meal.activity().carriesFood(),
                                        "mealsConsumed", person.mealsConsumed())));
                if (person.meal().filter(meal -> meal.stage() == SettlementActivityState.Stage.ACTIVE
                        && meal.activity().destination() instanceof MealDestination.Pending).isEmpty()) {
                    var planner = plans.get(actor);
                    if (planner != null) planner.clearDining();
                }
                if (person.meal().isPresent() || person.production().isPresent() || person.rest().isPresent()) clearProductionPreparation(actor);
                var authority = residents.get(actor).authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
                if (authority == null) { schedule(actor, tick); return; }
                int metabolism = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
                SettlementRestReview.nextReview(actor, person, shift(actor), bootstrap.ruleset().residentLife(), tick).ifPresent(at -> schedule(actor, at));
                schedule(actor, person.meal().isPresent() || person.production().isPresent() || person.rest().isPresent()
                        || economy != null && economy.permissions().permits(ResidentWorkKind.PRODUCTION, actor) || person.nutrition().accrueThrough(tick, bootstrap.ruleset().residentLife(), metabolism).wantsFood(bootstrap.ruleset().residentLife())
                        ? tick : person.nutrition().nextThresholdTick(bootstrap.ruleset().residentLife(), metabolism));
            }); previous = state;
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            nativeLevel = level; continuationTraceScope = FrontierV3ActivityTrace.scope(level, home.owner.subject());
            if (home.failed() || stock.failed()) throw new IllegalStateException("household participant stopped");
            if (home.state().isEmpty() || stock.read().isEmpty()) return;
            for(var iterator=sourcePins.entrySet().iterator();iterator.hasNext();) {
                var pin=iterator.next().getValue();if(stock.state().orElseThrow().accepted(pin)){stock.completeSourceTransfer(pin);iterator.remove();}
            }
            for (var iterator = coldPins.entrySet().iterator(); iterator.hasNext();) {
                var pin = iterator.next().getValue();
                if (stock.state().orElseThrow().accepted(pin)) { stock.completeCold(pin); iterator.remove(); }
            }
            productionReturns.advance(level);
            var execution = resources.advance(level);
            if (execution == FrontierV3OwnedResourceExecutor.Step.CONFLICT && stockStep != execution)
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_HOUSEHOLD_STOCK_CONFLICT home={} obligation={}", home.owner.subject(), home.state().orElseThrow().stock());
            stockStep = execution;
            for (var iterator = reviews.entrySet().iterator(); iterator.hasNext();) {
                var entry = iterator.next(); if (!entry.getValue().isDone()) continue;
                publishReview(entry.getKey(), entry.getValue(), level.getGameTime()); iterator.remove();
            }
            sync(level.getGameTime());
            var economy = bindings.economies().get(home.owner.subject()).state().orElse(null);
            if (economy != null && economy != previousEconomy) {
                for (var actor : List.copyOf(producers.keySet()))
                    if (!economy.permissions().permits(ResidentWorkKind.PRODUCTION, actor)) clearProductionPreparation(actor);
                if (previousEconomy == null || !economy.permissions().workers(ResidentWorkKind.PRODUCTION).equals(previousEconomy.permissions().workers(ResidentWorkKind.PRODUCTION)))
                    economy.permissions().workers(ResidentWorkKind.PRODUCTION).forEach(actor -> schedule(actor, level.getGameTime()));
                previousEconomy = economy;
            }
            // The outer owner admission already paid for one bounded transition.
            // Prelude work must not consume that admission before the first resident.
            boolean reviewed = false;
            while (due.ready(level.getGameTime()) && (!reviewed || budget.tryStart())) {
                reviewed = true;
                var next = due.poll(level.getGameTime()).orElseThrow();
                if (!reviews.containsKey(next)) review(level, environment, next);
            }
        }
        private FrontierV3OwnedActivityNavigation navigation(FrontierV3ResidentOwners.ResidentHandle person) {
            var actor = person.declaration().id();
            return navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, home.owner,
                    new FrontierV3ResidentBodyActivities(() -> bindings), () -> wakeNavigation(actor)));
        }
        private void review(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor) {
            review(level, environment, actor, false);
        }
        private void review(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, boolean arrivalOnly) {
            reviewedAt.put(actor, level.getGameTime());
            var person = residents.get(actor);
            var state = home.state().orElseThrow(); var activity = state.people().get(actor); var facts = facts(actor).orElse(null);
            var authority = person.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
            var body = person.bodyView().map(PersistentBodyOwner.Projection::state).orElse(null);
            if (facts == null || authority == null || body == null) { schedule(actor, level.getGameTime() + 1); return; }
            if (!authority.alive() || seat(activity).isEmpty()) seatAttempts.remove(actor);
            if (arrivalOnly && activity.meal().filter(value -> mealContactReady(value, body, authority)).isEmpty()) return;
            if (activity.meal().isPresent() || activity.production().isPresent() || !authority.alive()
                    || authority.current().isPresent() || authority.pending().isPresent() || !authority.continuations().isEmpty())
                clearProductionPreparation(actor);
            if (!arrivalOnly && (activity.meal().isPresent() || activity.production().isPresent() || activity.rest().isPresent()))
                navigation(person).advance(level, environment);
            var hot = actuation(level, facts);
            var arrival = Optional.<ActorStationArrival>empty();
            if (hot.isPresent() && activity.meal().isPresent() && level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)) instanceof Villager resident) {
                var station = activity.meal().orElseThrow().station();
                if (FrontierV3MealContact.arrived(level, resident, activity.meal().orElseThrow()))
                    arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), station));
            }
            var coldActor = Optional.<ResourceStockColdChange.Actor>empty();
            if (activity.meal().isPresent() && hot.isEmpty() && body.travel().isEmpty())
                coldActor = FrontierV3BodyVacancy.read(level, body).map(vacancy -> new ResourceStockColdChange.Actor(body, vacancy));
            if (activity.rest().isPresent()) { reviewRest(level, environment, actor, state, activity, authority, body, hot, false); return; }
            if (activity.production().isPresent()) { reviewProduction(level, environment, actor, activity, authority, body, facts, hot); return; }
            // The activity family owns permission to leave its mission for a
            // home-store meal. A missing publication does not release its grant.
            boolean homeFood = authority.current().map(grant -> grant.controller().kind() != CanonicalOwnerId.Kind.TRANSPORT
                    || FrontierV3TransportBody.permitsHomeFood(bindings, grant)).orElse(true);
            if (!homeFood && activity.meal().isEmpty()) {
                var planner = plans.get(actor);
                if (planner != null) planner.suspendHomeSupply();
            }
            var offer = Optional.<SettlementMealReview.Offer>empty();
            if (activity.meal().isEmpty() && authority.alive() && authority.pending().isEmpty() && authority.continuations().isEmpty()) {
                var policy = authority.current().map(value -> value.request().activity().interruption());
                var security = bindings.homes().get(home.owner.subject());
                boolean responding = authority.current().filter(value -> value.execution().activityKind() == ActorActivityKind.GUARD)
                        .filter(value -> security.view().filter(view -> view.state().security().response(value.execution().activityOwnerId()).isPresent()).isPresent()).isPresent();
                int metabolism = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(level.getGameTime());
                var nutrition = activity.nutrition().accrueThrough(level.getGameTime(), bootstrap.ruleset().residentLife(), metabolism);
                if (!responding && policy.filter(value -> value == ActorActivityCapability.Interruption.TERMINAL_ONLY).isEmpty() && nutrition.wantsFood(bootstrap.ruleset().residentLife())) {
                    offer = SettlementMealReview.personal(home.owner, authority, stock.state().orElseThrow(), body.body().location().supportingSurface(), nutrition, bootstrap.ruleset().residentLife(), level.getGameTime());
                    // Eligible retained work can be suspended for a storage meal,
                    // just as for carried food. The planner carries the exact predecessor.
                    if (offer.isEmpty() && homeFood) {
                        var foodStock = stock.read().orElseThrow();
                        offer = plans.computeIfAbsent(actor, ignored -> new FrontierV3OwnedMealPlanning(() -> wake(actor))).advance(environment,
                            new FrontierV3OwnedMealPlanning.Input(environment.geometry(), home.owner, authority, facts, foodStock, stock.sources, nutrition, Set.of(),
                                    SettlementMealReview.pendingStoragePortions(state, foodStock.state().resources())), level.getGameTime());
                    }
                    if (offer.isPresent() && offer.orElseThrow().meal().source() instanceof ResidentFoodSource.Storage && level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)) instanceof Villager resident) {
                        var selected = offer.orElseThrow(); var planner = plans.get(actor);
                        if (loadedContact(level, selected.supply().station())
                                && !FrontierV3SemanticMovement.targetGeometryIsNavigable(level, resident, selected.supply().station())) {
                            planner.rejectSource(selected.supply().station(), environment.geometry(), facts, level.getGameTime());
                            offer = Optional.empty();
                        }
                    }
                }
            }
            var step = Optional.<ActorItemTransferStep>empty(); boolean unavailable = false;
            if (offer.isEmpty() && activity.meal().isEmpty() && activity.fatigue().isPresent()) {
                boolean foodFirst = OrdinaryWorkReadiness.mealBeforeRest(bootstrap.ruleset(), state, authority.profile().orElseThrow(), stock.state().orElseThrow().resources(),
                        stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), level.getGameTime());
                if (reviewRest(level, environment, actor, state, activity, authority, body, hot, foodFirst)) return;
            }
            // Only an executable/admitted meal outranks ordinary work. A stock
            // count or an unfinished food search is not an eating activity.
            if (offer.isEmpty() && activity.meal().isEmpty()) {
                var economy = bindings.economies().get(home.owner.subject()).state().orElse(null);
                if (economy != null && economy.permissions().permits(ResidentWorkKind.PRODUCTION, actor) && authority.alive() && authority.current().isEmpty()
                        && authority.pending().isEmpty() && authority.continuations().isEmpty()) {
                    reviewProduction(level, environment, actor, activity, authority, body, facts, hot); return;
                }
            }
            var use = state.stock().filter(value -> value.resident().equals(actor)).orElse(null);
            if (use != null && use.request() instanceof ResourceStockChange.Borrow access && activity.meal().filter(value -> value.activity().phase() == ResidentMeal.Phase.TAKE).isPresent()
                    && stock.state().orElseThrow().accepted(access) && hot.isPresent()) {
                if (!access.equals(transferAccess)) { transferAccess = access; transfer = null; }
                if (transfer == null) {
                    var ledger = stock.state().orElseThrow().resources(); var order = activity.meal().orElseThrow().supply();
                    environment.<Optional<List<MaterialSourceSelection.Slice>>>prepareAssignedSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner.subject()),
                        FrontierV3ResidentEnvironment.actionCommand("stock-portions", access.activity().execution()), ScheduledExecutionUrgency.ORDINARY,
                            () -> { try { return Optional.of(Optional.of(MaterialSourceSelection.select(ledger, order))); } catch (IllegalArgumentException missing) { return Optional.of(Optional.empty()); } })
                            .ifPresent(value -> { transfer = value; value.whenComplete((ignored, error) -> wakeStock()); });
                } else if (transfer.isDone()) {
                    var selected = transfer.join(); unavailable = selected.isEmpty();
                    if (selected.isPresent()) step = Optional.of(new ActorItemTransferStep(new ActorHotObservation(hot.orElseThrow(), person.bodyView().orElseThrow().sequence()), selected.orElseThrow(), hot.orElseThrow().body().physicalEpoch()));
                }
            }
            if (activity.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE && value.activity().phase() == ResidentMeal.Phase.CONSUME).isPresent() && hot.isPresent()) {
                var meal = activity.meal().orElseThrow().activity(); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                if (entity instanceof Villager resident) FrontierV3MealPresentation.eating(resident, hot.orElseThrow(), FrontierV3ActorResourceSlots.get(resident, meal.inventorySlot()), 0);
            }
            var coldAction = Optional.<ResourceStockColdChange>empty();
            var sourceAction=Optional.<ResourceStockSourceTransfer>empty();
            if (use != null && use.request() instanceof ResourceStockChange.Borrow access && stock.state().orElseThrow().accepted(access)
                    && coldActor.isPresent() && activity.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE
                        && value.station().equals(body.body().location().supportingSurface())).isPresent()) {
                var pin = coldPins.get(actor);
                if (pin != null && pin.actor().equals(coldActor.orElseThrow())) coldAction = Optional.of(pin);
                else if (pin == null) {
                    var meal = activity.meal().orElseThrow(); var resources = stock.state().orElseThrow();
                    if (meal.activity().phase() == ResidentMeal.Phase.TAKE) {
                        var source = resources.sources().containers().get(meal.activity().depotId());
                        if (source != null && !source.permitsCold()) {
                            var preparation=this.resources.prepareSourceTransfer(level,bindings,stock,access,meal.supply(),coldActor.orElseThrow(),
                                    () -> meal(actor).filter(current -> current.stage() == SettlementActivityState.Stage.ACTIVE
                                        && current.activity().executionId().equals(access.activity().execution()) && current.activity().phase() == ResidentMeal.Phase.TAKE
                                        && current.supply().equals(meal.supply())).isPresent(), () -> wake(actor));
                            sourceAction=preparation.request(); unavailable=preparation.unavailable();
                            sourceAction.ifPresent(request -> {stock.prepareSourceTransfer(request);sourcePins.put(actor,request);});
                        }
                        if (source != null && source.permitsCold()) coldAction = Optional.of(new ResourceStockColdChange.Transfer(resources.owner(),
                                new OwnerOperationId(home.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                    resources.operationSequences().getOrDefault(new ResourceStockState.Requester(home.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                                access, coldActor.orElseThrow(), meal.supply(), source));
                    } else if (meal.activity().phase() == ResidentMeal.Phase.CONSUME && level.getGameTime() - meal.phaseAt() >= bootstrap.ruleset().residentLife().routines().eatingTicks()) {
                        var account = resources.resources().accounts().get(meal.activity().actorAccountId());
                        if (account != null) coldAction = Optional.of(new ResourceStockColdChange.Consume(resources.owner(),
                                new OwnerOperationId(home.owner, OwnerOperationId.Kind.RESOURCE_CONSUME,
                                    resources.operationSequences().getOrDefault(new ResourceStockState.Requester(home.owner, OwnerOperationId.Kind.RESOURCE_CONSUME), 0L) + 1),
                                access, coldActor.orElseThrow(), account, meal.activity().portion().lotQuantities()));
                    }
                    if (coldAction.isPresent()) { var request = coldAction.orElseThrow(); stock.prepareCold(request); coldPins.put(actor, request); }
                }
            }
            var currentMeal = activity.meal().orElse(null);
            boolean pendingDining = currentMeal != null && currentMeal.activity().destination() instanceof MealDestination.Pending;
            var at = body.body().location().supportingSurface();
            var pickup = currentMeal != null && currentMeal.storageSupply().isPresent()
                    ? stock.sources.get(currentMeal.activity().depotId()) : null;
            var dining = Optional.<SettlementMealReview.DiningUpdate>empty();
            var pickupRecovery = Optional.<SettlementMealReview.PickupRecovery>empty();
            if (currentMeal != null && currentMeal.stage() == SettlementActivityState.Stage.CLEARING
                    && authority.permitsActuation(currentMeal.activity().executionId()) && body.travel().isEmpty()
                    && !at.equals(currentMeal.returnTo())
                    && !FrontierV3MealContact.safeParking(environment.geometry(), body.body().location().navigationProfile(), pickup, at)) {
                var planner = plans.computeIfAbsent(actor, ignored -> new FrontierV3OwnedMealPlanning(() -> wake(actor)));
                if (!planner.parkingSelected(currentMeal, environment.geometry(), body.body().location().navigationProfile(), pickup))
                    dining = planner.parking(environment, environment.geometry(), authority, facts, currentMeal, pickup, () -> wake(actor));
            }
            if (currentMeal != null && currentMeal.stage() == SettlementActivityState.Stage.ACTIVE && authority.permitsActuation(currentMeal.activity().executionId())) {
                var planner = plans.computeIfAbsent(actor, ignored -> new FrontierV3OwnedMealPlanning(() -> wake(actor)));
                var resident = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                var movement = navigation.get(actor);
                boolean rejected = movement != null && movement.goalRejected();
                var failure = movement == null ? Optional.<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status>empty()
                        : movement.movementFailure(environment.geometry());
                if (currentMeal.activity().phase() == ResidentMeal.Phase.MOVE && failure.isPresent() && body.travel().isEmpty()
                        && !at.equals(currentMeal.supply().station())) {
                    var foodStock = stock.read().orElseThrow();
                    pickupRecovery = planner.recoverPickup(environment, new FrontierV3OwnedMealPlanning.Input(environment.geometry(), home.owner,
                            authority, facts, foodStock, stock.sources, activity.nutrition(), Set.of(),
                            SettlementMealReview.pendingStoragePortions(state, foodStock.state().resources())), currentMeal, failure.orElseThrow(), level.getGameTime());
                } else if (pendingDining && currentMeal.activity().phase() == ResidentMeal.Phase.CLEAR_ACCESS && body.travel().isEmpty()
                        && (at.equals(currentMeal.supply().station()) || at.equals(currentMeal.activity().clearingSurface()) || rejected)
                        && !FrontierV3MealContact.safeParking(environment.geometry(), body.body().location().navigationProfile(), pickup, at)
                        && (rejected || !planner.parkingSelected(currentMeal, environment.geometry(), body.body().location().navigationProfile(), pickup))) {
                    dining = planner.parking(environment, environment.geometry(), authority, facts, currentMeal, pickup,
                            () -> {
                                wake(actor);
                                signalMealArrival(currentMeal.activity().executionId());
                            });
                } else if (pendingDining) {
                    var occupied = state.people().entrySet().stream().filter(entry -> !entry.getKey().equals(actor))
                            .flatMap(entry -> entry.getValue().meal().stream().filter(meal -> meal.seat().isEmpty()).flatMap(meal -> meal.chosenDining().stream()
                                    .filter(point -> meal.stage() != SettlementActivityState.Stage.CLEARING && meal.stage() != SettlementActivityState.Stage.RELEASING
                                            || residents.get(entry.getKey()).bodyView().filter(view -> view.state().body().location().supportingSurface().equals(point)).isPresent())))
                            .collect(java.util.stream.Collectors.toSet());
                    var reservedSeats = state.people().entrySet().stream().filter(entry -> !entry.getKey().equals(actor))
                            .flatMap(entry -> entry.getValue().meal().stream()).flatMap(meal -> meal.seat().stream()).map(seatUse -> seatUse.place().id())
                            .collect(java.util.stream.Collectors.toSet());
                    for (var place : io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.authored(bootstrap, home.owner.subject(),
                            io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse.DINING))
                        if (FrontierV3SeatProvider.find(place.kind()).flatMap(provider -> provider.available(level, place,
                                resident instanceof net.minecraft.world.entity.Mob mob ? mob : null)).filter(Boolean.FALSE::equals).isPresent()) reservedSeats.add(place.id());
                    dining = planner.dining(environment, new FrontierV3OwnedMealPlanning.DiningInput(environment.geometry(), home.owner, facts,
                            stock.sources, occupied, reservedSeats), currentMeal);
                    if (dining.orElse(null) instanceof SettlementMealReview.DiningUpdate.Choice choice && choice.seat().isPresent()
                            && FrontierV3SeatProvider.find(choice.seat().orElseThrow().kind()).flatMap(provider -> provider.available(level, choice.seat().orElseThrow(),
                                resident instanceof net.minecraft.world.entity.Mob mob ? mob : null)).filter(Boolean.TRUE::equals).isEmpty()) dining = Optional.empty();
                    if (dining.orElse(null) instanceof SettlementMealReview.DiningUpdate.Choice choice && resident instanceof Villager villager
                            && loadedContact(level, choice.station()) && !FrontierV3SemanticMovement.targetGeometryIsNavigable(level, villager, choice.station())) {
                        planner.rejectDining(choice.station());
                        dining = Optional.empty();
                    }
                } else {
                    planner.clearDining();
                    var phase = currentMeal.activity().phase();
                    if (currentMeal.storageSupply().isPresent() && currentMeal.activity().carriesWhileMoving()
                            && (rejected || resident instanceof Villager villager
                                && loadedContact(level, currentMeal.dining()) && !FrontierV3SemanticMovement.targetGeometryIsNavigable(level, villager, currentMeal.dining()))) {
                        planner.rejectDining(currentMeal.dining());
                        dining = Optional.of(new SettlementMealReview.DiningUpdate.Rejected(currentMeal.dining()));
                    }
                }
            }
            var publicClearance = Optional.<SurfaceAnchor>empty();
            if (currentMeal != null && (currentMeal.stage() == SettlementActivityState.Stage.CLEARING
                    || currentMeal.activity().phase() == ResidentMeal.Phase.CLEAR_ACCESS
                    || dining.orElse(null) instanceof SettlementMealReview.DiningUpdate.Rejected)) {
                if (FrontierV3MealContact.safeParking(environment.geometry(), body.body().location().navigationProfile(), pickup, at)) {
                    publicClearance = Optional.of(at);
                    if (hot.isPresent() && level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)) instanceof Villager resident
                            && FrontierV3SemanticMovement.arrived(level, resident, at))
                        arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), at));
                }
            }
            if (currentMeal != null && currentMeal.activity().phase() == ResidentMeal.Phase.CLEAR_ACCESS) {
                var trace = FrontierV3ActivityTrace.scope(level, home.owner.subject());
                if (trace != null) {
                    var planner = plans.get(actor);
                    var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(trace, currentMeal.activity().executionId(),
                            "meal-clearance", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                            "CLEAR_ACCESS", "CONTACT_FACTS", currentMeal.activity().claimId().value(), level.getGameTime(), state.revision(), "",
                            Map.of("at", at, "target", currentMeal.activity().clearingSurface(),
                                    "pickup", currentMeal.supply().station(), "clearOfPickup", FrontierV3MealContact.clearOfPickup(pickup, at),
                                    "publicParking", ServiceClearanceRoutes.publicParkingPosition(environment.geometry(), body.body().location().navigationProfile(), at),
                                    "nativeAtContact", entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, at),
                                    "arrival", arrival.isPresent(), "publicClearance", publicClearance.isPresent(),
                                    "parking", planner == null ? "ABSENT" : planner.parkingDiagnostic()));
                }
            }
            var seatProgress = Optional.<ResidentSeatProgress>empty();
            if (currentMeal != null && currentMeal.seat().isPresent()) {
                var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                var vacant = coldActor.map(ResourceStockColdChange.Actor::vacancy);
                var requested = state.stock().filter(loan -> loan.resident().equals(actor)).isPresent() ? Optional.<io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Action>empty()
                        : SettlementMealReview.seatAction(currentMeal, authority, vacant.isPresent());
                seatProgress = FrontierV3SeatAttempt.progress(level, bootstrap.worldId(), entity instanceof net.minecraft.world.entity.Mob mob ? mob : null,
                        person::actuationFacts, authority, body, vacant, currentMeal.seat().orElseThrow(), requested, seatAttempts);
                if (seatProgress.filter(progress -> progress.pose() == ResidentSeatProgress.Pose.SEATED).isPresent()) {
                    var progress = seatProgress.orElseThrow();
                    arrival = progress.hot().map(proof -> new ActorStationArrival(proof, progress.expected().place().contact()));
                }
            }
            var input = new SettlementMealReview.Input(state.revision(), activity, authority, body, stock.state().orElseThrow(), hot, arrival, coldActor, coldAction, sourceAction,
                    offer, step, unavailable, level.getGameTime(), publicClearance, dining, seatProgress, pickupRecovery);
            seatProgress.ifPresent(progress -> seatReviews.put(actor, progress));
            var traceScope = FrontierV3ActivityTrace.scope(level, home.owner.subject());
            if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(traceScope)) {
                var planner = plans.get(actor);
                if (planner != null) {
                    offer.filter(value -> value.storageSupply().isPresent()).ifPresent(value -> {
                        var data = new HashMap<>(planner.sourceEvidence());
                        data.put("source", value.supply().containerEndpoint().containerId().value());
                        data.put("station", value.supply().station().toString());
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(traceScope, value.meal().executionId(),
                                "meal-pickup-selection", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                                "OFFERED", "CONTACT_SET", value.meal().claimId().value(), level.getGameTime(), state.revision(), "", data);
                    });
                    pickupRecovery.ifPresent(value -> {
                        var data = new HashMap<>(planner.sourceEvidence());
                        data.put("rejectedGoal", value.order().legalStations().toString()); data.put("goalRevision", value.order().goalRevision());
                        data.put("origin", value.origin().toString()); data.put("failure", value.failure().name());
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(traceScope, value.grant().execution(),
                                "meal-pickup-recovery", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                                value.alternative().isPresent() ? "ALTERNATIVE" : "EXHAUSTED", value.failure().name(), value.order().ownerId().value(),
                                level.getGameTime(), state.revision(), "", data);
                    });
                }
            }
            if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(traceScope)
                    && state.stock().filter(value -> value.resident().equals(actor)).isEmpty()) activity.meal().ifPresent(meal -> {
                var resources = input.resources().resources();
                SettlementMealReview.supplyFailure(state, meal, resources).ifPresent(cause -> {
                    var portion = (ActorContainerItemOrder.Portion.Fungible) meal.supply().portion();
                    var source = resources.accounts().get(portion.sourceAccountId()); var destination = resources.accounts().get(portion.destinationAccountId());
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(traceScope,
                            meal.activity().executionId(), "meal-supply-refusal", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                            meal.activity().phase().name(), cause, portion.sourceAccountId().value(), level.getGameTime(), state.revision(), "",
                            Map.of("requestedLots", portion.lotQuantities(), "sourceLots", source == null ? Map.of() : source.lotQuantities(),
                                    "sourceClaims", source == null ? Map.of() : source.claimQuantities(), "destinationLots", destination == null ? Map.of() : destination.lotQuantities(),
                                    "destinationSlot", destination == null ? "NONE" : destination.actorPresentation().map(Object::toString).orElse("NONE"),
                                    "pendingMeals", SettlementMealReview.pendingStoragePortions(state, resources).getOrDefault(portion.sourceAccountId(), Map.of())));
                });
            });
            var reviewing = AskPattern.<PersistentSettlementActivity.Command, PersistentSettlementActivity.Receipt>ask(home.actor, reply -> new PersistentSettlementActivity.Review(input, reply),
                    Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            awaitReview(actor, state, reviewing);
        }
        private static Optional<io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse> seat(SettlementActivityState.Person person) {
            return person.meal().flatMap(SettlementActivityState.Meal::seat).or(() -> person.rest().flatMap(HouseholdRest::seat));
        }
        private Optional<GuardRecruitmentState> security() {
            return Optional.ofNullable(bindings.homes().get(home.owner.subject())).flatMap(value -> value.view()).map(value -> value.state());
        }
        private Optional<io.farfrontier.palemirror.frontier.v3.model.security.GuardShift> shift(SubjectId actor) {
            return security().flatMap(value -> io.farfrontier.palemirror.frontier.v3.model.security.GuardRelief.shift(value, actor));
        }
        /** Going to bed or taking time off, staying there and getting up. Returns whether the household was asked to change anything. */
        private boolean reviewRest(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, SettlementActivityState state, SettlementActivityState.Person activity,
                ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorActuationId> hot, boolean mealFirst) {
            var life = bootstrap.ruleset().residentLife(); long tick = level.getGameTime(); var sleep = activity.rest().orElse(null);
            var security = security().orElse(null); var shift = shift(actor);
            // A guard's hours are unknown until the security owner has recovered.
            if (security == null && bindings.homes().containsKey(home.owner.subject())) { schedule(actor, tick + 20); return false; }
            boolean called = mealFirst || security != null && io.farfrontier.palemirror.frontier.v3.model.security.GuardRelief.needs(security, state, actor, life, bootstrap.ruleset().security(), tick);
            var resident = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)) instanceof net.minecraft.world.entity.Mob mob ? mob : null;
            var vacancy = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body) : Optional.<ActorBodyTravel.Vacancy>empty();
            var place = sleep == null ? Optional.ofNullable(ownBeds.get(actor)) : sleep.seat().map(io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse::place);
            var movement = navigation.get(actor);
            boolean tired = SettlementRestReview.tired(actor, activity, shift, life, tick), idle = false; var leisure = Optional.<LeisurePlaces.Choice>empty();
            if (authority.current().filter(value -> value.execution().activityKind() != ActorActivityKind.PRESENCE).isPresent() || !authority.continuations().isEmpty()) vacantSince.remove(actor);
            else {
                long free = vacantSince.computeIfAbsent(actor, ignored -> tick), due = free + life.rest().orElseThrow().leisure().idleTicks(); idle = tick >= due;
                if (sleep == null && !idle && !called && SettlementRestReview.wantsLeisure(actor, activity, shift, life, true, tick)) schedule(actor, due);
            }
            if (sleep == null && !called && !tired && SettlementRestReview.wantsLeisure(actor, activity, shift, life, idle, tick)) {
                var unusable = LeisurePlaces.seats(bootstrap, home.owner.subject()).stream().filter(value -> FrontierV3SeatProvider.find(value.kind())
                        .flatMap(provider -> provider.available(level, value, resident)).filter(Boolean.FALSE::equals).isPresent()).map(value -> value.id()).collect(java.util.stream.Collectors.toSet());
                leisure = Optional.of(LeisurePlaces.choose(environment.geometry(), state, actor, body.body().location().supportingSurface(), unusable, tick));
            }
            boolean refused = sleep != null && (sleep.seat().isPresent() || !sleep.settled()) && sleep.seatSettled() && movement != null && movement.movementFailure(environment.geometry()).isPresent()
                    || (sleep == null || sleep.seatSettled()) && place.filter(value -> io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.furnitureKnowledge(environment.geometry(), value)
                            == io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.FurnitureKnowledge.MISSING
                        || FrontierV3SeatProvider.find(value.kind()).flatMap(provider -> provider.available(level, value, resident)).filter(Boolean.FALSE::equals).isPresent()).isPresent();
            var progress = sleep == null || sleep.seat().isEmpty() ? Optional.<ResidentSeatProgress>empty() : FrontierV3SeatAttempt.progress(level, bootstrap.worldId(), resident,
                    residents.get(actor)::actuationFacts, authority, body, vacancy, sleep.seat().orElseThrow(), SettlementRestReview.bedAction(sleep, authority, vacancy.isPresent()), seatAttempts);
            var input = new SettlementRestReview.Input(state.revision(), activity, new ResidentBehaviourReview.Person(authority, body, Optional.empty(), vacancy), sleep == null ? place : Optional.empty(), leisure, refused, progress, called, idle, shift, tick);
            if (SettlementRestReview.review(state, input, life, restingPlaces).isEmpty()) {
                // Most of a night nothing happens: look again when the sleeper would wake, and now and then at a body in sight.
                if (sleep != null) schedule(actor, Math.min(SettlementRestReview.nextReview(actor, activity, shift, life, tick).orElse(Long.MAX_VALUE),
                        tick + (sleep.seat().filter(use -> use.pendingBody().isPresent()).isPresent() ? 1 : hot.isEmpty() ? 200 : sleep.asleep() && !sleep.seatSettled() ? 40 : 5)));
                if (sleep != null && sleep.atLeisure() && hot.isPresent() && resident != null) FrontierV3OwnedResidentBehaviour.present(level, resident, pastime(level, sleep, resident), sleep.phaseAt(), hot.orElseThrow(), tick);
                else if (called && !mealFirst) schedule(actor, tick + 200);
                // Their work goes on until it can be paused, so somebody has to come back for them.
                else if (sleep == null && !called && (tired || SettlementRestReview.wantsLeisure(actor, activity, shift, life, false, tick))) schedule(actor, tick + 20);
                return false;
            }
            progress.ifPresent(value -> seatReviews.put(actor, value));
            awaitReview(actor, state, AskPattern.<PersistentSettlementActivity.Command, PersistentSettlementActivity.Receipt>ask(home.actor,
                    reply -> new PersistentSettlementActivity.RestReview(input, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture());
            return true;
        }
        private static Optional<io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine.Kind> pastime(ServerLevel level, HouseholdRest rest, net.minecraft.world.entity.Mob resident) {
            if (rest.seat().isPresent()) return Optional.of(io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine.Kind.SIT);
            boolean company = !level.getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, resident.getBoundingBox().inflate(5), other -> other != resident && other.isAlive()).isEmpty();
            return Optional.of(company ? io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine.Kind.GREET : io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine.Kind.LOOK_AROUND);
        }
        private void clearProductionPreparation(SubjectId actor) {
            var preparation = producers.remove(actor);
            if (preparation != null) preparation.clear();
        }
        private Optional<SettlementProductionReview.ApproachRecovery> productionRecovery(ServerLevel level, FrontierV3ResidentEnvironment environment,
                SubjectId actor, HouseholdProductionJob job, ResidentAuthorityState authority, ActorActuationFacts facts, ActivityRouteRefusal refusal) {
            var origin = facts.location().supportingSurface(); var geometry = environment.geometry();
            productionRefusals.values().removeIf(value -> value.expired(geometry, level.getGameTime()));
            var rejected = new FrontierV3RejectedApproach.Contact(actor, origin, job.target());
            if (job.materialReturn().isPresent() && job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION)
                productionReturns.rejectedContact(job.movingMaterial(), geometry);
            productionRefusals.putIfAbsent(rejected, new FrontierV3RejectedApproach(geometry,
                    KnownPedestrianRouteKnowledge.geometryFootprint(List.of(origin, job.target()), 3),
                    SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).nextWindowBoundaryAfter(level.getGameTime())));
            if (job.stage() == SettlementActivityState.Stage.CLEARING || job.phase() == HouseholdProductionJob.Phase.WORK
                    || job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER)
                return Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty()));
            boolean equipment = job.maintenance().filter(value -> !value.delivered()).isPresent()
                    || job.output() instanceof HouseholdProductionJob.EquipmentDelivery && job.trip() == job.materials().size() && job.refuelling().isEmpty();
            if (equipment && job.phase() == HouseholdProductionJob.Phase.TO_SOURCE)
                return Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty()));
            List<SurfaceAnchor> contacts;
            if (equipment) {
                var destination = job.equipmentTransport().destination();
                var source = stock.sources.get(destination.containerId());
                contacts = destination instanceof ShipmentEndpoint.ProductionPort port ? List.of(port.station())
                        : source == null ? List.of() : StorageInteractionStations.potential(source.surface().position(), destination.station());
            } else {
                var order = job.movingMaterial();
                var source = stock.sources.get(order.containerEndpoint().containerId());
                contacts = order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port
                        ? ProductionInteractionStations.potential(port.spec(), facts.location().navigationProfile())
                        : source == null ? List.of() : StorageInteractionStations.potential(source.surface().position(), order.station());
            }
            var candidates = contacts.stream().filter(point -> !productionRefusals.containsKey(new FrontierV3RejectedApproach.Contact(actor, origin, point))).toList();
            if (candidates.isEmpty()) return Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty()));
            var planner = productionRecovery.computeIfAbsent(actor, ignored -> new FrontierV3FollowingApproach());
            var result = planner.advance(refusal.grant().execution(), new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner.subject()),
                    origin, candidates, facts.location().navigationProfile(), geometry, true, level.getGameTime(),
                    () -> PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(), facts,
                            FrontierV3ResidentBodyActivities.productionPassages(bindings, geometry, home.owner.subject(), job)), () -> wake(actor));
            if (result.readiness() == FrontierV3FollowingApproach.Readiness.WAITING) return Optional.empty();
            return Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, result.contact()));
        }
        private void reviewProduction(ServerLevel level, FrontierV3ResidentEnvironment environment, SubjectId actor, SettlementActivityState.Person activity,
                ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, Optional<ActorActuationId> hot) {
            var economy = bindings.economies().get(home.owner.subject()).state().orElse(null);
            if (economy == null) { schedule(actor, level.getGameTime() + 1); return; }
            var state = home.state().orElseThrow(); var job = activity.production().orElse(null);
            var arrivedSupplies = FrontierV3OwnedProductionStations.arrivedSupplies(level, bindings.logistics().get(home.owner.subject()), residents);
            var approaching = FrontierV3OwnedProductionStations.approachingSupplies(level, bootstrap.ruleset(), bindings.logistics().get(home.owner.subject()), residents);
            var offer = Optional.<HouseholdProductionJob>empty();
            if (job == null) {
                var retiredReceiving = productionEquipmentReturns.remove(actor); if (retiredReceiving != null) retiredReceiving.clear();
                var oldRecovery = productionRecovery.remove(actor); if (oldRecovery != null) oldRecovery.clear();
                productionRefusals.values().removeIf(value -> value.expired(environment.geometry(), level.getGameTime()));
                var living = state.people().keySet().stream().map(residents::get).flatMap(value -> value.authorityView().stream()).map(PersistentResidentAuthority.Projection::state)
                        .filter(ResidentAuthorityState::alive).map(value -> value.profile().orElseThrow()).toList();
                var stations = machines.stream().flatMap(value -> value.state().stream()).toList();
                var busy = state.people().values().stream().flatMap(value -> value.production().stream()).filter(HouseholdProductionJob::occupiesStation)
                        .map(value -> value.station().id()).collect(java.util.stream.Collectors.toSet());
                var origin = facts.location().supportingSurface();
                stations.stream().filter(value -> productionRefusals.containsKey(new FrontierV3RejectedApproach.Contact(actor, origin, value.station().workerStation())))
                        .map(value -> value.station().id()).forEach(busy::add);
                offer = producers.computeIfAbsent(actor, ignored -> new FrontierV3OwnedProductionPlanning(() -> wake(actor))).advance(environment,
                        new StationWorkSelection.Input(environment.geometry(), home.owner, authority, facts, stock.read().orElseThrow().state(), stock.sources, stations, living, state, busy, arrivedSupplies, approaching,
                            FrontierV3OwnedManufacturing.capture(bootstrap, bindings, home.owner.subject(), stock.state().orElseThrow(),
                                stock.containers, state, stations, living, level.getGameTime(), residents)), level.getGameTime());
                if (offer.isEmpty()) { schedule(actor, producers.get(actor).nextReviewTick(level.getGameTime())); return; }
            }
            var retained = job == null ? offer.orElseThrow() : job;
            var machine = bindings.stations().get(retained.station().id());
            var station = machine == null ? Optional.<ProductionStationOwnerState>empty() : machine.state();
            var arrival = Optional.<ActorStationArrival>empty();
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            if (job != null && hot.isPresent() && entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, job.target()))
                arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.target()));
            var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(value -> new ResourceStockColdChange.Actor(body, value))
                    : Optional.<ResourceStockColdChange.Actor>empty();
            var use = state.stock().filter(value -> value.resident().equals(actor)).orElse(null);
            var step = Optional.<ActorItemTransferStep>empty(); boolean unavailable = false;
            var cold = Optional.<ResourceStockColdChange.Transfer>empty();
            if (job != null && use != null && use.request() instanceof ResourceStockChange.Borrow access && stock.state().orElseThrow().accepted(access)) {
                var order = job.interaction();
                if (hot.isPresent()) {
                    if (!access.equals(transferAccess)) { transferAccess = access; transfer = null; }
                    if (transfer == null) {
                        var ledger = stock.state().orElseThrow().resources();
                        environment.<Optional<List<MaterialSourceSelection.Slice>>>prepareAssignedSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner.subject()),
                            FrontierV3ResidentEnvironment.actionCommand("stock-portions", access.activity().execution()), ScheduledExecutionUrgency.ORDINARY,
                                () -> { try { return Optional.of(Optional.of(MaterialSourceSelection.select(ledger, order))); } catch (IllegalArgumentException changed) { return Optional.of(Optional.empty()); } })
                                .ifPresent(value -> { transfer = value; value.whenComplete((ignored, error) -> wake(actor)); });
                    } else if (transfer.isDone()) {
                        var slices = transfer.join(); unavailable = slices.isEmpty();
                        if (slices.isPresent()) step = FrontierV3OwnedMaterialPlacement.step(level, order, hot.orElseThrow(), body.sequence(), slices.orElseThrow(),
                                stock.read().orElseThrow(), stock.sources.get(order.containerEndpoint().containerId()));
                        if (slices.isPresent() && step.isEmpty()) unavailable = true;
                    }
                } else if (coldActor.isPresent() && body.body().location().supportingSurface().equals(job.target())) {
                    var pinned = coldPins.get(actor);
                    if (pinned instanceof ResourceStockColdChange.Transfer value && value.actor().equals(coldActor.orElseThrow())) cold = Optional.of(value);
                    else if (pinned == null) {
                        var resources = stock.state().orElseThrow(); var source = resources.sources().containers().get(order.containerEndpoint().containerId());
                        if (source != null && source.permitsCold()) {
                            var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? FrontierV3ColdStorageCapacity.capture(bindings, stock, source, order.portion().itemKind())
                                    : Optional.<ColdContainerCapacity>empty();
                            if (order.direction() == ActorContainerItemOrder.Direction.TAKE || capacity.isPresent()) {
                            var request = new ResourceStockColdChange.Transfer(resources.owner(), new OwnerOperationId(home.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                    resources.operationSequences().getOrDefault(new ResourceStockState.Requester(home.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                                    access, coldActor.orElseThrow(), order, source, capacity);
                            stock.prepareCold(request); coldPins.put(actor, request); cold = Optional.of(request);
                            }
                        }
                    }
                }
            }
            if (job != null && job.phase() == HouseholdProductionJob.Phase.WORK && hot.isPresent() && entity instanceof Villager resident
                    && station.flatMap(value -> value.machine().operation()).flatMap(ProductionOperation::progress).filter(value -> value.running() && value.activeUntilTick() > level.getGameTime()).isPresent()
                    && FrontierV3SemanticMovement.arrived(level, resident, job.station().workerStation())) {
                var socket = job.station().socketSurface();
                FrontierV3WorkPresentation.work(resident, io.farfrontier.palemirror.internal.network.ResidentWorkGesture.HANDLE,
                        new net.minecraft.world.phys.Vec3(socket.x() + .5, socket.y() + 1.5, socket.z() + .5),
                        station.orElseThrow().machine().operation().orElseThrow().progress().orElseThrow().activeUntilTick());
            }
            var produced = Optional.<StationEquipmentOrigin>empty();
            var equipment = new FrontierV3OwnedEquipmentTransactions.Facts(Optional.empty(), Optional.empty());
            var equipmentAction = Optional.<ExactEquipmentChange>empty();
            if (job != null && job.output() instanceof HouseholdProductionJob.StationOutput) {
                var item = bindings.equipment().get(job.outputId());
                if (item != null && item.state().isPresent() && item.seed instanceof StationEquipmentOrigin origin) produced = Optional.of(origin);
            }
            if (job != null && (job.output() instanceof HouseholdProductionJob.EquipmentDelivery || job.maintenance().isPresent())) {
                var delivery = job.equipmentTransport();
                equipment = equipmentTransactions.advance(level, delivery.target(), delivery.request());
                var item = bindings.equipment().get(delivery.target().subject());
                if (item != null && !item.failed() && item.state().isPresent() && item.owner.equals(delivery.target()) && item.seed instanceof StationEquipmentOrigin origin)
                    produced = Optional.of(origin);
                var grant = authority.current().filter(value -> value.execution().equals(retained.admission().successor())).orElse(null);
                if (equipment.item().isPresent() && grant != null && delivery.reservation().isPresent() && delivery.request().isEmpty()
                        && (job.maintenance().filter(value -> !value.delivered()).isPresent()
                            || job.maintenance().isEmpty() && job.trip() == job.materials().size() && job.refuelling().isEmpty())
                        && (job.phase() == HouseholdProductionJob.Phase.TAKE || job.phase() == HouseholdProductionJob.Phase.PLACE))
                    equipmentAction = FrontierV3OwnedEquipmentTransactions.prepare(level, bindings, stock, equipment.item().orElseThrow(), delivery.reservation().orElseThrow(), grant,
                            job.phase() == HouseholdProductionJob.Phase.TAKE ? delivery.source() : delivery.destination(), job.phase() == HouseholdProductionJob.Phase.TAKE,
                            ServiceAccessDemand.Kind.PRODUCTION, hot, body, coldActor.map(ResourceStockColdChange.Actor::vacancy));
            }
            if (equipment.item().flatMap(ExactEquipmentState::maintenance).isPresent() && station.isPresent()) {
                var fence = equipment.item().orElseThrow().maintenance().orElseThrow();
                var unused = stock.state().orElseThrow().nativeEffects().closed().values().stream()
                        .filter(value -> (value instanceof ResourceStockNativeChange.UnusedBeforeNative
                                || value instanceof ResourceStockNativeChange.Closed closed && closed.observed().outcome() == ResourceStockChange.Outcome.UNUSED)
                            && value.request().effect() instanceof StationStockNative stationEffect && stationEffect.use() instanceof StationStockUse.Repair repair
                            && repair.maintenance().equals(fence)).findFirst();
                if (unused.isPresent()) equipmentAction = Optional.of(new EquipmentMaintenance.Cancelled(fence,
                        new OwnerOperationId(fence.operation().producer(), OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED,
                                equipment.item().orElseThrow().acceptedSequences().get(fence.operation().producer()) + 1), station.orElseThrow(), unused));
            }
            if (job != null && job.maintenance().filter(HouseholdProductionJob.Maintenance::delivered).isPresent()
                    && equipment.item().filter(value -> !value.nativePending() && !value.retired() && value.reservation().isPresent()).isPresent()
                    && station.flatMap(value -> value.machine().operation()).filter(value -> value.complete() && !value.transformed() && value.samePlan(job.operation())).isPresent()) {
                var item = equipment.item().orElseThrow(); var completed = station.orElseThrow().machine().operation().orElseThrow();
                var recipe = bootstrap.ruleset().production().require(completed.recipeId());
                if (completed.inputCustody().maintenanceTarget().equals(item.currentItem())) {
                    var after = ProductionIndividualResult.resolve(recipe, bootstrap.ruleset().tools(), item.item().id(), item.item().economicOwnerId(),
                            new InventoryCustody.ContainerSlot(job.station().containerId(), job.station().outputSlot()), item.currentItem());
                    equipmentAction = Optional.of(new EquipmentMaintenance.Prepared(item.owner(),
                            new OwnerOperationId(job.admission().operation().producer(), OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, item.acceptedSequences().get(job.admission().operation().producer()) + 1),
                            item.revision(), item.reservation().orElseThrow(), job.station(), completed, after));
                }
            }
            boolean mealReady = false;
            boolean safeBoundary = SettlementProductionReview.mealBoundary(job, station);
            if (safeBoundary && authority.pending().isEmpty() && authority.continuations().isEmpty()) {
                int metabolism = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(level.getGameTime());
                var nutrition = activity.nutrition().accrueThrough(level.getGameTime(), bootstrap.ruleset().residentLife(), metabolism);
                if (nutrition.wantsFood(bootstrap.ruleset().residentLife())) {
                    var meal = SettlementMealReview.personal(home.owner, authority, stock.state().orElseThrow(), facts.location().supportingSurface(), nutrition,
                            bootstrap.ruleset().residentLife(), level.getGameTime());
                    if (meal.isEmpty()) {
                        var mealPlan = plans.computeIfAbsent(actor, ignored -> new FrontierV3OwnedMealPlanning(() -> wake(actor)));
                        var foodStock = stock.read().orElseThrow();
                        meal = mealPlan.advance(environment, new FrontierV3OwnedMealPlanning.Input(environment.geometry(), home.owner, authority, facts, foodStock, stock.sources, nutrition,
                                        Set.of(), SettlementMealReview.pendingStoragePortions(state, foodStock.state().resources())), level.getGameTime());
                    }
                    mealReady = meal.isPresent();
                }
            }
            var recovery = Optional.<SettlementProductionReview.ApproachRecovery>empty();
            var navigator = navigation.get(actor);
            if (job != null && navigator != null && use == null && job.phase() != HouseholdProductionJob.Phase.WAITING_RETURN
                    && job.phase() != HouseholdProductionJob.Phase.PARKING) {
                var refusal = navigator.routeRefusal(environment.geometry());
                if (refusal.isPresent()) recovery = productionRecovery(level, environment, actor, job, authority, facts, refusal.orElseThrow());
                else { var oldRecovery = productionRecovery.remove(actor); if (oldRecovery != null) oldRecovery.clear(); }
            }
            var equipmentReceiver = Optional.<ShipmentEndpoint>empty();
            if (job != null && (job.maintenance().filter(value -> !value.delivered()).isPresent() || job.output() instanceof HouseholdProductionJob.EquipmentDelivery)
                    && (job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION || job.phase() == HouseholdProductionJob.Phase.PLACE)
                    && equipment.item().filter(value -> !value.nativePending() && value.item().custody().equals(new InventoryCustody.Actor(actor))).isPresent()
                    && job.equipmentTransport().request().isEmpty() && job.equipmentTransport().reservation().isPresent()) {
                var item = equipment.item().orElseThrow();
                var grant = authority.current().filter(value -> value.execution().equals(retained.admission().successor()) && authority.permitsActuation(value.execution())).orElse(null);
                if (grant != null) {
                    var target = job.equipmentTransport().destination();
                    var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, stock, item, target, hot.isPresent());
                    boolean exhausted = recovery.filter(value -> value.alternative().isEmpty()).isPresent();
                    if (available.equals(Optional.of(false)) || exhausted) {
                        var receiving = productionEquipmentReturns.computeIfAbsent(actor, ignored -> new FrontierV3OwnedEquipmentReceiving(() -> wake(actor)));
                        if (navigator != null) navigator.routeRefusal(environment.geometry()).ifPresent(value -> receiving.rejectContact(value, environment.geometry(), level.getGameTime()));
                        equipmentReceiver = receiving.advanceAvailable(level, environment, bindings, stock, grant, authority.profile().orElseThrow(), facts, item,
                                hot.isPresent(), level.getGameTime()).filter(endpoint -> !endpoint.equals(target));
                    }
                }
            }
            var returnReceiver = Optional.<ActorContainerItemOrder>empty();
            if (job != null && job.phase() == HouseholdProductionJob.Phase.WAITING_RETURN
                    && use != null && use.request() instanceof ResourceStockChange.Release)
                productionReturns.rejectSelectedReceiver(actor, level.getGameTime(), bootstrap.ruleset());
            if (job != null && job.phase() == HouseholdProductionJob.Phase.WAITING_RETURN
                    && job.stage() == SettlementActivityState.Stage.ACTIVE && authority.current().filter(value ->
                        value.execution().equals(job.admission().successor()) && authority.permitsActuation(value.execution())).isPresent()
                    && state.stock().isEmpty()) {
                var original = (ActorContainerItemOrder.Portion.Fungible) job.originalPlacement().portion();
                var heldCargo = stock.state().orElseThrow().resources().accounts().get(original.sourceAccountId());
                if (heldCargo != null && !heldCargo.lotQuantities().isEmpty() && heldCargo.custody().equals(original.sourceCustody())) {
                    var visit = new FrontierV3OwnedCargo.Job(job.admission(), original.sourceAccountId(),
                            List.of(job.returnTo(), job.station().workerStation()), false);
                    var receiver = productionReturns.destination(level, environment, visit, hot.isEmpty());
                    returnReceiver = receiver.order();
                    if (returnReceiver.isEmpty()) {
                        // No effect or authority release is submitted during
                        // receiving preparation. A route/stock wake or bounded
                        // audit returns to this exact retained cargo.
                        long retryAt = level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval());
                        schedule(actor, retryAt);
                        var scope = FrontierV3ActivityTrace.scope(level, home.owner.subject());
                        if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope))
                            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, job.admission().successor(),
                                    "production-return", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                                    receiver.state().name(), receiver.reason(), job.outputId().value(), level.getGameTime(), state.revision(), "REVIEW",
                                    Map.of("owner", home.owner.toString(), "cargo", heldCargo.id().value(), "lots", heldCargo.lotQuantities().size(),
                                            "quantity", heldCargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(),
                                            "nextReviewTick", retryAt, "dependency", "WAREHOUSE_CAPACITY_AND_ROUTE"));
                        return;
                    }
                }
            }
            var attendance = new SettlementProductionReview.AttendancePlan(bootstrap.ruleset(),
                    mealReady || OrdinaryWorkReadiness.needsRest(bootstrap.ruleset(), state, authority.profile().orElseThrow(), level.getGameTime()), arrivedSupplies, approaching);
            var input = new SettlementProductionReview.Input(activity, authority, body, stock.state().orElseThrow(), economy, station, hot, arrival, coldActor, cold, offer, step,
                    unavailable, level.getGameTime(), produced, equipment.item(), equipmentAction, equipment.rejected(), Optional.of(attendance), recovery, returnReceiver, equipmentReceiver);
            var trace = FrontierV3ActivityTrace.scope(level, home.owner.subject());
            if (recovery.isPresent() && io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(trace)) {
                var result = recovery.orElseThrow();
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(trace, result.refusal().grant().execution(),
                        "production-approach-recovery", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                        job.phase().name(), result.alternative().isPresent() ? "ALTERNATE_CONTACT" : "CONTACTS_EXHAUSTED",
                        job.outputId().value(), level.getGameTime(), state.revision(), "", Map.of("target", job.target().toString(),
                                "origin", result.refusal().origin().toString(), "failure", result.refusal().failure().name(),
                                "alternative", result.alternative().map(SurfaceAnchor::toString).orElse("")));
            }
            if (safeBoundary && io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(trace)) {
                var continuation = SettlementProductionReview.attendanceContinuation(input);
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(trace, job.admission().successor(),
                        "production-continuation", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                        continuation.outcome().name(), "ACTUAL_REVIEW_INPUT", job.outputId().value(), level.getGameTime(), state.revision(), "ADVISORY",
                        Map.of("station", job.station().id().value(), "stage", job.stage().name(), "phase", job.phase().name(),
                                "nextOrder", continuation.order().map(value -> value.output().value()).orElse(""),
                                "stationPublished", continuation.order().isPresent() && station.flatMap(ProductionStationOwnerState::supply).equals(continuation.order()),
                                "stockPlan", stock.state().orElseThrow().allocations().sequence()));
            }
            var future = AskPattern.<PersistentSettlementActivity.Command,PersistentSettlementActivity.Receipt>ask(home.actor,
                    reply -> new PersistentSettlementActivity.ProductionReview(input, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            awaitReview(actor, state, future);
        }

    }
    private static boolean loadedContact(ServerLevel level, SurfaceAnchor station) {
        var support = new net.minecraft.core.BlockPos(station.x(), station.y(), station.z());
        return FrontierV3LoadedWorld.ready(level, support) && FrontierV3LoadedWorld.ready(level, support.above(2));
    }
}

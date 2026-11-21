package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentForestry;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Economically requested timber source admission. Survey/choice uses ordinary owner slices;
 * current land rights alone grant a tree, not discovery or an artificial order. */
final class FrontierV3OwnedForestry {
    private record Input(FrontierWorldState geometry, ForestryOwnerState forest, SiteUseState rights, SettlementActivityState household, ResourceStockState stock,
            List<ResidentProfile> living, List<ProductionStationOwnerState> stations, List<ContainerRecord> containers, long tick,
            Set<TreeId> routeBlocked, FrontierV3OwnedManufacturing.Input manufacturing) { }
    private static final class Preparation {
        final Input input;
        List<GrayboxForestPlan.Header> candidates;
        int cursor;
        Preparation(Input input) { this.input = input; }
        Optional<Optional<ForestryOwnerState.Pending>> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.forest().owner().subject();
            if (candidates == null) {
                if (input.forest().sources().values().stream().anyMatch(source -> source.tree().remaining() > 0
                        && !input.routeBlocked().contains(source.tree().declaration().id())
                        && input.forest().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.felling().tree().equals(source.tree().reference()))))
                    return Optional.of(Optional.empty());
                long fuel = HouseholdFuelDemand.missingBurnTicks(rules, input.living(), input.household(), input.stock(), input.stations(), input.containers(), input.tick());
                if (fuel == 0 && input.manufacturing().timberMissing(input.manufacturing().calculate()) == 0) return Optional.of(Optional.empty());
                var origin = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), home).anchor();
                candidates = ForestKnowledge.knownBy(input.geometry(), home).stream().sorted(Comparator
                        .comparingLong((GrayboxForestPlan.Header value) -> Math.abs((long)value.origin().x() - origin.x()) + Math.abs((long)value.origin().z() - origin.z()))
                        .thenComparing(value -> value.tree().id())).toList();
                return Optional.empty();
            }
            var budget = PreparationSliceBudget.bounded(128);
            while (cursor < candidates.size() && budget.tryAcquire()) {
                var header = candidates.get(cursor++);
                if (input.forest().sources().containsKey(header.tree().id()) || header.logs() > rules.forestry().cargoItems()) continue;
                var area = input.rights().areas().get(header.operation().id());
                if (area == null || !input.rights().available(area.id(), SiteUseState.Kind.FORESTRY, home)) continue;
                var tree = ForestKnowledge.require(input.geometry(), header.tree()).declaration();
                if (tree.logs().size() > io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionBatch.MAX_BLOCKS) continue;
                try {
                    rules.production().requireFuel(rules.forestry().requireHarvest(tree.species(), tree.logs().block(0).kind()).outputItem());
                    return Optional.of(Optional.of(new ForestryOwnerState.Pending(tree, header.operation(), area)));
                } catch (IllegalArgumentException unavailable) { /* Unregistered content or a border tree is not this parcel's usable source. */ }
            }
            return cursor == candidates.size() ? Optional.of(Optional.empty()) : Optional.empty();
        }
    }
    private static final class Task {
        final Preparation cursor;
        CompletableFuture<Optional<ForestryOwnerState.Pending>> planning;
        CompletableFuture<PersistentForestry.Receipt> delivery;
        Task(Input input) { cursor = new Preparation(input); }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<FrontierV3SecurityOwners.ForestryHandle> homes;
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final FrontierV3OwnedForestrySources sources;
    private final FrontierV3OwnedForestryWork work;
    FrontierV3OwnedForestrySources sources() { return sources; }
    FrontierV3OwnedForestry(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bindings.forestries().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList();
        sources = new FrontierV3OwnedForestrySources(bootstrap, bindings, system, ready);
        work = new FrontierV3OwnedForestryWork(bootstrap, bindings, residents, system, ready);
    }
    int size() { return homes.size(); }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var home = homes.get(index); var state = home.state().orElse(null); var land = bindings.land().orElse(null);
        if (home.failed() || land != null && land.failed()) throw new IllegalStateException("forestry/land owner stopped");
        if (state == null || land == null || land.state().isEmpty()) return;
        sources.advance(level, home); work.advance(level, environment, home); var id = home.owner.subject(); var task = tasks.get(id); long tick = level.getGameTime();
        if (task != null) {
            if (task.delivery != null) {
                if (!task.delivery.isDone()) return;
                if (task.delivery.isCompletedExceptionally()) { tasks.remove(id); nextReview.remove(id); return; }
                var receipt = task.delivery.join(); if (!receipt.accepted()) nextReview.remove(id); home.published(new PersistentForestry.Projection(receipt.state().revision(), receipt.state())); tasks.remove(id); return;
            }
            if (task.planning == null) {
                environment.<Optional<ForestryOwnerState.Pending>>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, id), ScheduledExecutionUrgency.ORDINARY,
                        () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(task.cursor::advance)))
                        .ifPresent(future -> { task.planning = future; future.whenComplete((ignored, error) -> bindings.signalEconomicReady(home.owner, ready)); });
                return;
            }
            if (!task.planning.isDone()) return;
            var selected = task.planning.join();
            if (state.revision() != task.cursor.input.forest().revision() || state.pending().isPresent()
                    || !task.cursor.input.routeBlocked().isEmpty() && !KnownPedestrianRouteKnowledge.sameGeometryInputs(task.cursor.input.geometry(), environment.geometry())) { tasks.remove(id); nextReview.remove(id); return; }
            nextReview.put(id, tick + bootstrap.ruleset().forestry().reviewTicks());
            if (selected.isEmpty()) { tasks.remove(id); return; }
            task.delivery = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(home.actor,
                    reply -> new PersistentForestry.Offer(state.revision(), selected.orElseThrow(), nextReview.get(id), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.delivery.whenComplete((ignored, error) -> bindings.signalEconomicReady(home.owner, ready)); return;
        }
        if (state.pending().isPresent() || tick < Math.max(state.nextReviewTick(), nextReview.getOrDefault(id, 0L))) return;
        var stock = bindings.resources().get(id); var household = bindings.activities().get(id);
        if (stock == null || stock.state().isEmpty() || household == null || household.state().isEmpty()) return;
        var living = new ArrayList<ResidentProfile>();
        for (var actor : household.state().orElseThrow().people().keySet()) {
            var resident = residents.get(actor); if (resident == null || resident.authorityView().isEmpty()) return;
            var authority = resident.authorityView().orElseThrow().state(); if (authority.alive()) living.add(authority.profile().orElseThrow());
        }
        var stations = bindings.stations().values().stream().filter(value -> value.stock.owner.equals(stock.owner)).flatMap(value -> value.state().stream()).toList();
        var containers = stock.sources.values().stream().filter(value -> value.surface().status() == ContainerSurfaceStatus.ACTIVE).map(ResourceStockGenesis.Source::container).toList();
        var routeBlocked = work.routeBlockedSources(environment.geometry(), state);
        if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, id)))
            ActivityTrace.record(FrontierV3ActivityTrace.scope(level, id), null, "forestry-discovery", ActivityTrace.Kind.DECISION,
                    routeBlocked.isEmpty() ? "ORDINARY" : "EXPLORING_ALTERNATIVE", "", "source-discovery", tick, state.revision(), "",
                    Map.of("routeBlockedSources", routeBlocked));
        tasks.put(id, new Task(new Input(environment.geometry(), state, land.state().orElseThrow().rights(), household.state().orElseThrow(), stock.state().orElseThrow(), living, stations, containers, tick, routeBlocked,
                FrontierV3OwnedManufacturing.capture(bootstrap, bindings, id, stock.state().orElseThrow(), containers, household.state().orElseThrow(), stations, living, tick))));
    }
}

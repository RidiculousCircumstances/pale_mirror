package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Bounded ready adapter. Survey and area valuation run through the existing owner-slice scheduler. */
final class FrontierV3OwnedCultivation {
    private static final class Task {
        final CultivationOwnerState owner;
        final java.util.function.Supplier<CultivationLandPlanning> factory;
        CultivationLandPlanning preparation;
        CultivationLandPlanning.Result result;
        Validation validation;
        CompletableFuture<Boolean> checked;
        CompletableFuture<CultivationLandPlanning.Result> future;
        CompletableFuture<PersistentCultivation.Receipt> delivery;
        Task(CultivationOwnerState owner, java.util.function.Supplier<CultivationLandPlanning> factory) { this.owner = owner; this.factory = factory; }
    }
    private record Validation(FrontierWorldState geometry, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> layouts) { }
    private record Review(long stock, long household, long decision, long next) { }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final FrontierV3OwnedFieldWork work;
    private final FrontierV3OwnedFieldSources sources;
    FrontierV3OwnedFieldSources sources() { return sources; }
    private final List<FrontierV3SecurityOwners.CultivationHandle> homes;
    private final Map<SubjectId, FrontierV3ResourceProspecting.Survey> surveys = new HashMap<>();
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Integer> cropCursors = new HashMap<>();
    private record LandObservation(long atTick, CultivationLandPlanning.Observation advice) { }
    private final Map<SubjectId, EnumMap<ResourceSiteKind, LandObservation>> observations = new HashMap<>();
    Map<ResourceSiteKind, LandObservation> observations(SubjectId home) {
        var values = observations.get(home); return values == null ? Map.of() : Map.copyOf(values);
    }
    private final Map<SubjectId, Review> reviews = new HashMap<>();
    private final Map<SubjectId, CompletableFuture<PersistentCultivation.Receipt>> growth = new HashMap<>();
    private final java.util.function.BiConsumer<CanonicalOwnerId, Long> deadline;
    private final java.util.function.BiConsumer<CanonicalOwnerId, Long> currentDeadline;
    FrontierV3OwnedCultivation(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready,
            java.util.function.BiConsumer<CanonicalOwnerId, Long> deadline,
            java.util.function.BiConsumer<CanonicalOwnerId, Long> currentDeadline) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready; this.deadline = Objects.requireNonNull(deadline);
        this.currentDeadline = Objects.requireNonNull(currentDeadline);
        work = new FrontierV3OwnedFieldWork(bootstrap, bindings, residents, system, ready);
        sources = new FrontierV3OwnedFieldSources(bindings, system, ready);
        homes = bindings.cultivations().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList();
        homes.forEach(home -> home.sourceReviews = tick -> sourceReviews(home, tick));
    }
    int size() { return homes.size(); }
    void releaseNativeSources(ServerLevel level) { work.releaseNativeSources(level); }
    void adoptCompleted(ServerLevel level, int index) { work.adoptCompleted(level, homes.get(index)); }
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(index);
        work.resumeCurrent(level, environment, home, budget);
        work.requeueCurrent(home);
        work.nextCurrentDeadline(home).ifPresent(tick -> currentDeadline.accept(home.owner, tick));
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        advanceHome(level, environment, index, budget);
        var home = homes.get(index); var state = home.state().orElse(null); if (state == null) return;
        work.requeueCurrent(home);
        work.nextCurrentDeadline(home).ifPresent(tick -> currentDeadline.accept(home.owner, tick));
        long tick = level.getGameTime(), next = work.nextDeadline(home, tick).orElse(Long.MAX_VALUE);
        var clock = growth.get(home.owner.subject());
        if (!state.fields().cycles().isEmpty() && (clock == null || clock.isDone())) {
            next = Math.min(next, CultivationProductionRequests.nextGrowthReviewTick(state, bootstrap.ruleset()));
        }
        var schedule = SettlementDailySchedule.from(bootstrap.ruleset().residentLife());
        if (schedule.windowAt(tick) != SettlementDailySchedule.Window.WORK)
            next = Math.min(next, schedule.nextWindowBoundaryAfter(tick));
        if (state.nextReviewTick() > tick) next = Math.min(next, state.nextReviewTick());
        if (next < Long.MAX_VALUE) deadline.accept(home.owner, next);
    }
    private void advanceHome(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(index); var land = bindings.land().orElse(null);
        if (home.failed() || land != null && land.failed()) throw new IllegalStateException("cultivation/land owner stopped");
        var clock = growth.get(home.owner.subject());
        if (clock != null && clock.isDone()) {
            var receipt = clock.join(); home.published(new PersistentCultivation.Projection(receipt.state().revision(), receipt.state())); growth.remove(home.owner.subject());
        }
        var current = home.state().orElse(null); if (current == null) return;
        if (!growth.containsKey(home.owner.subject()) && !current.fields().cycles().isEmpty()
                && Math.floorDiv(level.getGameTime(), bootstrap.ruleset().cadence().resourceGrowthStageInterval())
                    > Math.floorDiv(current.plantTick(), bootstrap.ruleset().cadence().resourceGrowthStageInterval())) {
            long growThrough = level.getGameTime();
            var future = FrontierV3RetainedOwnerAsk.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(home.actor,
                    reply -> new PersistentCultivation.Grow(growThrough, reply), system, home::failed,
                    timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_GROWTH_REPLY_WAIT owner={} tick={}", home.owner, growThrough),
                    Duration.ofSeconds(3));
            growth.put(home.owner.subject(), future); future.whenComplete((ignored, error) -> bindings.signalEconomicReady(home.owner, ready));
        }
        sources.advance(level, home);
        work.advance(level, environment, home, budget);
        if (land == null || land.state().isEmpty()) return;
        var id = home.owner.subject(); var task = tasks.get(id);
        var scouting = surveys.get(id);
        if (scouting != null && scouting.busy() && scouting.advance(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,
                terrain -> FieldAgronomy.admitsProspectedLand(bootstrap, terrain), land, system,
                () -> bindings.signalEconomicReady(home.owner, ready))) reviews.remove(id);
        if (task != null) {
            if (task.delivery != null) {
                if (!task.delivery.isDone()) return;
                if (!task.delivery.isCompletedExceptionally()) { var reply = task.delivery.join(); home.published(new PersistentCultivation.Projection(reply.state().revision(), reply.state())); }
                tasks.remove(id); return;
            }
            if (current.landRevision() != task.owner.landRevision() || current.pending().isPresent()) {
                if (task.future == null || task.future.isDone()) tasks.remove(id);
                return;
            }
            if (task.result == null) {
                if (task.future != null) {
                    if (!task.future.isDone()) return;
                    task.result = task.future.join(); task.future = null;
                    observations.computeIfAbsent(id, ignored -> new EnumMap<>(ResourceSiteKind.class))
                            .put(task.result.observation().crop(), new LandObservation(level.getGameTime(), task.result.observation()));
                } else { prepare(environment, home, task); return; }
            }
            if (task.result.request().isEmpty() && CultivationOwnerState.sameLand(task.result.fields(), current.fields())) {
                var advice = task.result.observation();
                if (advice.missingOutput() > 0 && advice.newCellLimit() > 0
                        && Set.of("NO_REGISTERED_PARCEL_IN_RANGE", "NO_REACHABLE_CELLS_FOUND", "NO_SUITABLE_CONFIRMED_CELLS",
                                "UNCONFIRMED_APPROACHES", "SEARCH_LIMIT_REACHED").contains(advice.outcome()))
                    surveys.computeIfAbsent(id, key -> new FrontierV3ResourceProspecting.Survey(bootstrap, key, FrontierV3ProspectingProgress.get(level)))
                            .request(Set.of("arable"), io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,
                                    land.state().orElseThrow(), level.getGameTime(), environment, () -> bindings.signalEconomicReady(home.owner, ready));
                tasks.remove(id);
                return;
            }
            var geometry = environment.geometry(); var rights = land.state().orElseThrow().rights(); var layouts = bindings.managedFields();
            // Directory publications and immutable layout views can cross in flight.
            // This is an ordinary publication gap, not corrupt owner state.
            if (current.fields().cycles().entrySet().stream().anyMatch(entry -> !entry.getValue().layout().equals(layouts.get(entry.getKey())))) return;
            if (task.checked != null && !task.checked.isDone()) return;
            if (task.checked == null || !task.preparation.geometryInputsUnchanged(task.validation.geometry(), geometry)
                    || task.validation.rights() != rights || task.validation.layouts() != layouts) {
                task.checked = null; task.validation = new Validation(geometry, rights, layouts); var captured = task.validation; var cursor = task;
                environment.<Boolean>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner.subject()), ScheduledExecutionUrgency.ORDINARY,
                        () -> Optional.of(cursor.preparation.current(FieldDevelopmentLand.Input.owned(captured.geometry(), current.fields(), captured.rights(), captured.layouts(), bindings.landSurveys()))))
                        .ifPresent(future -> { cursor.checked = future; future.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready)); });
                return;
            }
            if (!task.checked.join()) { tasks.remove(id); reviews.remove(id); return; }
            var result = task.result; var base = task.owner.fields(); long next = level.getGameTime() + bootstrap.ruleset().cadence().strategicReviewInterval();
            task.delivery = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(home.actor,
                    reply -> result.request().isPresent() ? new PersistentCultivation.Offer(current.landRevision(), base, result.fields(), result.request().orElseThrow(), next, reply)
                            : new PersistentCultivation.Select(current.landRevision(), base, result.fields(), next, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.delivery.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready)); return;
        }
        if (current.pending().isPresent() || level.getGameTime() < current.nextReviewTick()) return;
        var resource = bindings.resources().get(id); var activity = bindings.activities().get(id);
        if (resource == null || resource.state().isEmpty() || activity == null || activity.state().isEmpty()) return;
        var stock = resource.state().orElseThrow(); var household = activity.state().orElseThrow(); var prior = reviews.get(id);
        long decision = bindings.economies().get(id).state().flatMap(SettlementEconomyState::production).map(SettlementProductionPlan::sequence).orElse(0L);
        if (prior != null && prior.stock() == stock.revision() && prior.household() == household.revision() && prior.decision() == decision && level.getGameTime() < prior.next()) return;
        var living = new ArrayList<ResidentProfile>();
        for (var person : household.people().keySet()) {
            var resident = residents.get(person); if (resident == null || resident.authorityView().isEmpty() || resident.bodyView().isEmpty()) return;
            var authority = resident.authorityView().orElseThrow().state();
            if (authority.alive() && resident.bodyView().orElseThrow().state().body().location().condition().status() == ActorLifeStatus.ALIVE)
                living.add(authority.profile().orElseThrow());
        }
        var crops = bootstrap.ruleset().fields().cultivationCrops();
        int cropIndex = Math.floorMod(cropCursors.getOrDefault(id, 0), crops.size()); var crop = crops.get(cropIndex);
        var definition = bootstrap.ruleset().workCatalog().require(crop.resourceKind(), WorkOperation.HARVEST);
        var workers = living.stream().filter(resident -> resident.capability(definition.capability()) > 0).toList();
        var stores = resource.sources.values().stream().filter(source -> ResourceStorageSelection.permits(source.container(), id,
                crop.resourceKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                .map(source -> source.surface().position()).toList();
        if (stores.isEmpty()) { cropCursors.put(id, cropIndex + 1); return; }
        var selected = bindings.economies().get(id).state().flatMap(SettlementEconomyState::production);
        if (selected.isEmpty()) return;
        var production = selected.orElseThrow();
        var geometry = environment.geometry(); var rights = land.state().orElseThrow().rights(); var layouts = bindings.managedFields(); long tick = level.getGameTime();
        if (current.fields().cycles().entrySet().stream().anyMatch(entry -> !entry.getValue().layout().equals(layouts.get(entry.getKey())))) return;
        var landSurveys = bindings.landSurveys();
        task = new Task(current, () -> {
            var demand = HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, household, stock, tick);
            var input = FieldDevelopmentLand.Input.owned(geometry, current.fields(), rights, layouts, landSurveys);
            var needed = OwnedCropDemand.read(bootstrap.ruleset(), demand, production.shortfalls(), production.supply());
            return new CultivationLandPlanning(input, current, crop, needed.getOrDefault(crop, 0L), OwnedCropDemand.consumption(bootstrap.ruleset(), demand, production.supply()).get(crop), workers,
                SettlementDailySchedule.from(bootstrap.ruleset().residentLife()), stores);
        });
        cropCursors.put(id, cropIndex + 1);
        tasks.put(id, task); reviews.put(id, new Review(stock.revision(), household.revision(), decision, level.getGameTime() + bootstrap.ruleset().cadence().strategicReviewInterval()));
        prepare(environment, home, task);
    }
    /** Projection of the real producer's biological/calendar service. It owns
     * no second timer or request and cannot grant grain or a harvest date. */
    private List<SourceProductionPursuit> sourceReviews(FrontierV3SecurityOwners.CultivationHandle home, long tick) {
        var state = home.state().orElse(null); var resource = bindings.resources().get(home.owner.subject());
        if (state == null || home.failed() || resource == null || resource.state().isEmpty()) return List.of();
        var stock = resource.state().orElseThrow();
        return CultivationProductionRequests.read(stock, state).stream()
                .flatMap(request -> CultivationProductionRequests.reviewPursuit(request, state, stock, bootstrap.ruleset(), tick,
                        growth.containsKey(home.owner.subject())).stream()).toList();
    }
    private void prepare(FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.CultivationHandle home, Task task) {
        environment.<CultivationLandPlanning.Result>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.owner.subject()),
                ScheduledExecutionUrgency.ORDINARY, () -> { if (task.preparation == null) task.preparation = task.factory.get(); return task.preparation.advance(128); }).ifPresent(future -> {
                    task.future = future; future.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready));
                });
    }
}

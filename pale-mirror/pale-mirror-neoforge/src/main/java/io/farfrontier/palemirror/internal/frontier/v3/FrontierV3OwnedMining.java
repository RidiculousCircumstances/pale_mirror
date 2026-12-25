package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExtraction;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Economic finite-source admission; progress survives route preparation waits.
 * Surveyed material is a forecast, never inventory or a command to mine. */
final class FrontierV3OwnedMining {
    record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, SettlementManufacturing.Input manufacturing, OwnedProductionDemand.FuelProspect fuel, Optional<String> previewProduct) { }
    static final class Preparation {
        final Input input;
        volatile FrontierWorldState latestGeometry;
        volatile ActivityTrace.Scope traceScope;
        OwnedMiningSourceSelection selection;
        List<String> requested = List.of();
        volatile boolean preview;
        boolean renewingOpportunity;
        volatile Optional<MiningSourceOpportunity> acceptedOpportunity = Optional.empty();
        Preparation(Input input) { this.input = input; latestGeometry = input.geometry(); }
        Optional<Optional<ExtractionOwnerState.Pending>> advance() {
            if (selection == null) {
                var plan = input.manufacturing().economy().production();
                requested = plan.stream().flatMap(value -> value.steps().stream()).map(value -> value.recipe().value() + ":" + value.phase()).toList();
                var accepted = plan.stream().flatMap(value -> value.chain().stream()).map(value -> value.process())
                        .filter(value -> value.startsWith("mining-opportunity:")).collect(java.util.stream.Collectors.toSet());
                var preferred = input.manufacturing().mineralOpportunities().stream().filter(value -> accepted.contains(value.processId())).findFirst();
                acceptedOpportunity = preferred;
                renewingOpportunity = !accepted.isEmpty() && preferred.isEmpty();
                // A revoked selection prohibits its admission, not discovery
                // of a replacement. Otherwise the old canonical chain prevents
                // the preview the next economic decision needs from ever existing.
                preview = preferred.isEmpty() && input.previewProduct().isPresent()
                        && (renewingOpportunity || !uncovered(input));
                if (renewingOpportunity && !preview) return Optional.of(Optional.empty());
                var missing = preview ? Map.of(input.previewProduct().orElseThrow(), Long.MAX_VALUE)
                        : plan.map(SettlementProductionPlan::shortfalls).orElse(Map.of());
                selection = new OwnedMiningSourceSelection(new OwnedMiningSourceSelection.Input(input.geometry(), input.mines(), input.rights(), input.fields(),
                        missing, input.manufacturing().surveys(), preview ? OwnedProductionDemand.FuelProspect.NONE : input.fuel()), preferred);
            }
            var result = selection.advance(latestGeometry);
            if (ActivityTrace.enabled(traceScope)) {
                var facts = new TreeMap<String, Object>(selection.progress()); facts.put("requested", requested); facts.put("purpose", preview ? "OPPORTUNITY" : "ADMISSION");
                ActivityTrace.record(traceScope, null, "mining-selection", ActivityTrace.Kind.DECISION,
                        result.isEmpty() ? "PREPARING" : result.orElseThrow().isEmpty() ? "NO_CANDIDATE" : "OFFERED", selection.gate(),
                        "source-selection", input.manufacturing().tick(), input.mines().revision(), "", facts);
            }
            return result;
        }
    }
    private static final class Task {
        final Preparation cursor;
        final PedestrianPreparationWaitIndex.Key key;
        final FrontierV3PreparationContinuation preparation = new FrontierV3PreparationContinuation();
        final FrontierV3PreparationContinuation reply = new FrontierV3PreparationContinuation();
        OwnerCalculationDependency attempt;
        OwnerReplyDependency replyIdentity;
        ExtractionOwnerState.Pending offered;
        FrontierV3PreparationContinuation.Failure failure;
        boolean reconciling;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Optional<ExtractionOwnerState.Pending>>>> planning;
        CompletableFuture<PersistentExtraction.Receipt> delivery;
        Task(Input input) {
            cursor = new Preparation(input);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.mines().owner().subject()),
                    new io.farfrontier.palemirror.frontier.v3.api.CommandId("executor:mineral-source-admission"));
        }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<FrontierV3SecurityOwners.ExtractionHandle> homes;
    private record Prospecting(FrontierV3ResourceProspecting.Survey survey, Set<String> wanted) { }
    private final Map<SubjectId, Prospecting> prospects = new HashMap<>();
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final FrontierV3OwnedMiningSources sources;
    private final FrontierV3OwnedMiningWork work;
    FrontierV3OwnedMiningSources sources() { return sources; }
    FrontierV3OwnedMining(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bindings.extractions().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList();
        sources = new FrontierV3OwnedMiningSources(bootstrap, bindings, system, ready); work = new FrontierV3OwnedMiningWork(bootstrap, bindings, residents, system, ready);
        homes.forEach(home -> home.sourceAdmissions = tick -> sourceAdmissions(home, tick));
    }
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(index);
        sources.resumeCurrent(level, home, budget);
        work.resumeCurrent(level, environment, home, budget);
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var home = homes.get(index); var state = home.state().orElse(null); var land = bindings.land().orElse(null);
        if (home.failed() || land != null && land.failed()) throw new IllegalStateException("mining/land owner stopped");
        if (state == null || land == null || land.state().isEmpty()) return;
        sources.advance(level, home); work.advance(level, environment, home); var id = home.owner.subject(); var task = tasks.get(id); long tick = level.getGameTime();
        if (task != null && task.failure != null) return;
        if (home.opportunities.expire(state, land.state().orElseThrow().rights(), bindings.managedFields(), land.state().orElseThrow().surveys(), tick)) {
            bindings.staffingReady(id); ready.run();
        }
        if (task != null && task.cursor.preview && (task.planning == null || task.planning.isDone()) && (!state.sourceDeclarations().equals(task.cursor.input.mines().sourceDeclarations())
                || !task.cursor.renewingOpportunity && economyNeedsOpening(id, state, tick))) {
            discard(id, task); nextReview.remove(id); return;
        }
        if (task != null && task.delivery == null && (task.planning == null || task.planning.isDone())
                && task.cursor.acceptedOpportunity.filter(o -> !accepted(o, state, land.state().orElseThrow().rights(), tick)).isPresent()) {
            discard(id, task); nextReview.remove(id);
            bindings.staffingReady(id); ready.run(); return;
        }
        var prospect = prospects.get(id);
        if (prospect != null && prospect.survey().busy()
                && prospect.survey().advance(SiteUseState.Kind.EXTRACTION,
                        terrain -> NativeMineralProspects.hasRequestedMineral(bootstrap, terrain, prospect.wanted()), land, system,
                        () -> bindings.signalEconomicReady(home.owner, ready))) nextReview.remove(id);
        if (task != null) {
            task.cursor.latestGeometry = environment.geometry();
            task.cursor.traceScope = FrontierV3ActivityTrace.scope(level, id);
            if (task.delivery != null) {
                adoptReply(home, task, tick); return;
            }
            if (task.preparation.awaitingInputs()) {
                if (!task.preparation.inputsReady()) return;
                task.preparation.clear();
            }
            if (task.planning == null) {
                var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(task.key);
                environment.<PedestrianRoutePlanning.Prepared<Optional<Optional<ExtractionOwnerState.Pending>>>>prepareAssignedSlices(task.key.owner(), task.key.command(), task.cursor.preview ? ScheduledExecutionUrgency.BACKGROUND :
                    ScheduledExecutionUrgency.ORDINARY,
                        () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(task.cursor::advance)))
                        .ifPresent(future -> { task.planning = future; task.preparation.submitted(future, "MINERAL_SOURCE_SELECTION", tick, () -> bindings.signalEconomicReady(home.owner, ready)); });
                return;
            }
            if (!task.preparation.completed(task.planning)) return;
            var result = task.preparation.read(task.planning);
            task.attempt = task.preparation.consume(task.planning); task.planning = null;
            if (result instanceof FrontierV3PreparationContinuation.Result.Failed<?> failed) {
                admission(task, state, "PREPARATION_FAILED", tick);
                if (failed.failure().runtimeRestartRequired()) task.failure = failed.failure();
                else { discard(id, task); nextReview.put(id, tick + bootstrap.ruleset().extraction().reviewTicks()); }
                return;
            }
            var step = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Optional<ExtractionOwnerState.Pending>>>>) result).value();
            if (step.observation().result().isEmpty()) {
                boolean blocking = task.preparation.awaitInputs(task.attempt, task.key, step, "MINERAL_SOURCE_NAVIGATION_INPUT", tick, bindings.economicContinuation(home.owner, ready));
                if (!blocking) bindings.signalEconomicReady(home.owner, ready);
                return;
            }
            var selected = step.observation().result().orElseThrow();
            FrontierV3ResidentNavigation.releaseNative(task.key);
            if (task.cursor.renewingOpportunity && !task.cursor.preview) {
                discard(id, task); nextReview.remove(id); bindings.staffingReady(id); ready.run(); return;
            }
            String invalid = !state.sourceDeclarations().equals(task.cursor.input.mines().sourceDeclarations()) ? "SOURCE_DECLARATIONS_CHANGED"
                    : state.pending().isPresent() ? "PENDING_OFFER"
                    : selected.filter(value -> value.areas().entrySet().stream().anyMatch(area ->
                            !area.getValue().equals(land.state().orElseThrow().rights().areas().get(area.getKey()))
                            || !land.state().orElseThrow().rights().available(area.getKey(), SiteUseState.Kind.EXTRACTION, id))).isPresent()
                            ? "SOURCE_RIGHTS_CHANGED"
                    : selected.filter(value -> !NativeMiningBlueprint.avoidsFields(value.site().layout(), bindings.managedFields().values())).isPresent() ? "FIELD_COLUMN_CONFLICT" : "";
            if (!invalid.isEmpty()) {
                admission(task, state, invalid, tick);
                discard(id, task); nextReview.remove(id); return;
            }
            nextReview.put(id, tick + bootstrap.ruleset().extraction().reviewTicks());
            if (task.cursor.preview) {
                var product = task.cursor.input.previewProduct().orElseThrow();
                long expires = Math.addExact(tick, bootstrap.ruleset().goodsTrade().orderLifetime());
                var opportunity = selected.map(proposal -> new MiningSourceOpportunity(product, task.cursor.selection.selectedTarget(),
                        task.cursor.selection.selectedOpening(), proposal, state.sourceDeclarations(), expires));
                home.opportunities.publish(product, state, task.cursor.input.rights(), task.cursor.input.fields(),
                        task.cursor.input.manufacturing().surveys(), opportunity.isPresent() ? task.cursor.selection.selectedSurveyReads() : Set.of(), expires, opportunity);
                ActivityTrace.record(task.cursor.traceScope, null, "mining-opportunity", ActivityTrace.Kind.DECISION,
                        opportunity.isPresent() ? "PUBLISHED" : "UNAVAILABLE", task.cursor.selection.gate(), "source-forecast",
                        tick, state.revision(), "", Map.of("product", product, "process", opportunity.map(MiningSourceOpportunity::processId).orElse("")));
                discard(id, task); nextReview.remove(id); bindings.staffingReady(id); ready.run(); return;
            }
            if (selected.isEmpty()) {
                var selection = task.cursor.selection;
                if (selection.gate().equals("ACCEPTED_PROSPECT_CHANGED")) {
                    task.cursor.input.manufacturing().mineralOpportunities().forEach(o -> home.opportunities.discard(o.product(), state,
                            land.state().orElseThrow().rights(), bindings.managedFields(), land.state().orElseThrow().surveys(), tick));
                    bindings.staffingReady(id); ready.run();
                }
                if (selection.gate().equals("PROSPECTS_EXHAUSTED") && !selection.wanted().isEmpty()) {
                    var survey = prospect == null ? new FrontierV3ResourceProspecting.Survey(bootstrap, id, FrontierV3ProspectingProgress.get(level)) : prospect.survey();
                    if (!survey.busy()) {
                        prospects.put(id, new Prospecting(survey, selection.wanted()));
                        survey.request(selection.wanted(), SiteUseState.Kind.EXTRACTION, land.state().orElseThrow(), tick, environment, () -> bindings.signalEconomicReady(home.owner, ready));
                    }
                }
                discard(id, task);
                return;
            }
            if (task.cursor.acceptedOpportunity.filter(o -> !accepted(o, state, land.state().orElseThrow().rights(), tick)).isPresent()) {
                discard(id, task); nextReview.remove(id); bindings.staffingReady(id); ready.run(); return;
            }
            task.offered = task.cursor.acceptedOpportunity.map(opportunity -> selected.orElseThrow().withDevelopment(opportunity.processId())).orElseGet(selected::orElseThrow);
            sendReply(home, task, tick, false); return;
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
        var containers = stock.activeContainers;
        var economy = bindings.economies().get(id);
        var fuel = economy == null ? OwnedProductionDemand.FuelProspect.NONE : economy.foodOutlook(tick, economy.owner.subject(), FrontierV3ForecastUse.Kind.MINING_HEAT).map(OwnedProductionDemand.FoodOutlook::fuelProspect)
                .orElse(OwnedProductionDemand.FuelProspect.NONE);
        tasks.put(id, new Task(new Input(environment.geometry(), state, land.state().orElseThrow().rights(), bindings.managedFields(),
                FrontierV3OwnedManufacturing.capture(bootstrap, bindings, id, stock.state().orElseThrow(), containers, household.state().orElseThrow(), stations, living, tick, residents), fuel,
                home.opportunities.next(bootstrap.ruleset(), state, land.state().orElseThrow().rights(), bindings.managedFields(), land.state().orElseThrow().surveys(), tick))));
        bindings.signalEconomicReady(home.owner, ready);
    }
    private void discard(SubjectId home, Task task) {
        task.preparation.clear(); task.reply.clear(); FrontierV3ResidentNavigation.releaseNative(task.key);
        tasks.remove(home, task);
    }
    private void sendReply(FrontierV3SecurityOwners.ExtractionHandle home, Task task, long tick, boolean reconcile) {
        task.reconciling = reconcile;
        String phase = reconcile ? "MINERAL_SOURCE_READ" : "MINERAL_SOURCE_OFFER";
        task.delivery = AskPattern.<PersistentExtraction.Command, PersistentExtraction.Receipt>ask(home.actor, reply -> {
            task.replyIdentity = new OwnerReplyDependency(home.owner, Objects.requireNonNull(task.attempt), phase, reply.path().toSerializationFormat());
            return reconcile ? new PersistentExtraction.Read(reply)
                    : new PersistentExtraction.Offer(task.cursor.input.mines().sourceDeclarations(), task.offered, nextReview.get(home.owner.subject()), reply);
        }, Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        task.reply.submittedReply(task.delivery, task.replyIdentity, phase, tick, () -> bindings.signalEconomicReady(home.owner, ready));
    }
    /** A timed-out Ask is not a rejection. Read the actual owner after the
     * original offer, without submitting another write to discover its result. */
    private void adoptReply(FrontierV3SecurityOwners.ExtractionHandle home, Task task, long tick) {
        var current = home.state().orElseThrow();
        if (admittedProposal(current, task.offered)) {
            admission(task, current, "CANONICAL_ADMISSION_CONFIRMED", tick); discard(home.owner.subject(), task); return;
        }
        if (!task.reply.completed(task.delivery)) return;
        var result = task.reply.read(task.delivery); task.reply.consumeReply(task.delivery); task.delivery = null;
        if (result instanceof FrontierV3PreparationContinuation.Result.Failed<?> failed) {
            admission(task, current, "OWNER_REPLY_UNCERTAIN", tick);
            if (failed.failure().runtimeRestartRequired()) task.failure = failed.failure();
            else sendReply(home, task, tick, true);
            return;
        }
        var receipt = ((FrontierV3PreparationContinuation.Result.Completed<PersistentExtraction.Receipt>) result).value();
        home.published(new PersistentExtraction.Projection(receipt.state().revision(), receipt.state()));
        current = home.state().orElseThrow();
        boolean accepted = admittedProposal(current, task.offered);
        if (!accepted && !task.reconciling && receipt.accepted()) {
            admission(task, current, "OWNER_REPLY_WITHOUT_MATCHING_RESULT", tick); sendReply(home, task, tick, true); return;
        }
        admission(task, current, accepted ? "CANONICAL_ADMISSION_CONFIRMED" : task.reconciling ? "NO_CURRENT_ADMISSION" : "OWNER_REFUSED", tick);
        if (!accepted) nextReview.remove(home.owner.subject());
        discard(home.owner.subject(), task);
        bindings.signalEconomicReady(home.owner, ready);
    }
    static boolean admittedProposal(ExtractionOwnerState state, ExtractionOwnerState.Pending proposal) {
        if (proposal == null) return false;
        if (state.pending().filter(proposal::equals).isPresent()) return true;
        var source = state.sources().get(proposal.site().id());
        return source != null && source.deposit().site().equals(proposal.site()) && source.operation().equals(proposal.operation())
                && source.areas().equals(proposal.areas());
    }
    private List<SourceProductionPursuit> sourceAdmissions(FrontierV3SecurityOwners.ExtractionHandle home, long tick) {
        var state = home.state().orElse(null); var resource = bindings.resources().get(home.owner.subject());
        if (state == null || home.failed() || resource == null || resource.state().isEmpty()) return List.of();
        var result = new ArrayList<SourceProductionPursuit>(); var task = tasks.get(home.owner.subject());
        for (var request : MiningProductionRequests.read(resource.state().orElseThrow(), state)) {
            var witness = (MiningProductionWitness) request.witness();
            if (witness.development().isEmpty() || MiningProductionRequests.progress(request, resource.state().orElseThrow(), state).awaitingAdmission() == 0) continue;
            if (state.pending().filter(pending -> pending.development().equals(witness.development())).isPresent()) {
                var wait = new OwnerWait(new OwnerVersionDependency(Map.of(home.owner, state.revision())), OwnerWait.ExpectedResult.PUBLICATION_CHANGE,
                        "MINERAL_LAND_ADMISSION", Math.max(0, state.nextReviewTick() - bootstrap.ruleset().extraction().reviewTicks()));
                result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(wait), "LAND_ADMISSION_PENDING"));
                continue;
            }
            if (task == null || task.failure != null || task.cursor.preview
                    || task.cursor.acceptedOpportunity.filter(opportunity -> witness.development().equals(Optional.of(opportunity.processId()))).isEmpty()) continue;
            var observed = task.delivery != null ? task.reply.observation() : task.preparation.observation();
            observed.filter(value -> !value.state().equals("FAILED") && !value.state().equals("CANCELLED"))
                    .ifPresent(value -> result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(value.condition()), value.state())));
        }
        return List.copyOf(result);
    }
    private boolean accepted(MiningSourceOpportunity opportunity, ExtractionOwnerState state, SiteUseState rights, long tick) {
        var economy = bindings.economies().get(state.owner().subject());
        return economy != null && economy.state().flatMap(SettlementEconomyState::production)
                .map(plan -> opportunity.selectedBy(plan.chain(), state, rights, bindings.managedFields().values(), tick)).orElse(false);
    }
    private boolean economyNeedsOpening(SubjectId home, ExtractionOwnerState mines, long tick) {
        var economy = bindings.economies().get(home);
        if (economy == null || economy.state().isEmpty()) return false;
        var fuel = economy.foodOutlook(tick, economy.owner.subject(), FrontierV3ForecastUse.Kind.MINING_HEAT)
                .map(OwnedProductionDemand.FoodOutlook::fuelProspect).orElse(OwnedProductionDemand.FuelProspect.NONE);
        return uncovered(bootstrap.ruleset(), mines,
                economy.state().orElseThrow().production().map(SettlementProductionPlan::shortfalls).orElse(Map.of()), fuel);
    }
    private static boolean uncovered(Input input) {
        return uncovered(input.geometry().bootstrap().ruleset(), input.mines(),
                input.manufacturing().economy().production().map(SettlementProductionPlan::shortfalls).orElse(Map.of()), input.fuel());
    }
    private static boolean uncovered(FrontierRuleset rules, ExtractionOwnerState mines, Map<String, Long> missing, OwnedProductionDemand.FuelProspect fuel) {
        var remaining = new HashMap<String, Long>();
        for (var source : mines.sources().values()) for (var cell : source.deposit().site().layout().cells())
            if (source.deposit().cells().get(cell.id()).disposition() == ExtractionDeposit.Disposition.PRESENT)
                for (var output : cell.definition().coldOutput()) remaining.merge(output.itemKind(), (long) output.quantity(), Long::sum);
        var materials = rules.extraction().nativeSources().orElseThrow().materials().stream()
                .flatMap(m -> m.coldOutput().stream()).map(o -> o.itemKind()).collect(java.util.stream.Collectors.toSet());
        return materials.stream().anyMatch(p -> missing.getOrDefault(p, 0L) > remaining.getOrDefault(p, 0L))
                || fuel.needsSources(materials, remaining);
    }
    private static void admission(Task task, ExtractionOwnerState current, String reason, long tick) {
        ActivityTrace.record(task.cursor.traceScope, null, "mining-admission", ActivityTrace.Kind.DECISION,
                reason.equals("CANONICAL_ADMISSION_CONFIRMED") ? "ACCEPTED" : "OBSERVED", reason, "source-admission", tick, current.revision(), "",
                Map.of("preparedRevision", task.cursor.input.mines().revision(), "currentRevision", current.revision(),
                        "process", task.cursor.acceptedOpportunity.map(MiningSourceOpportunity::processId).orElse(""),
                        "capturedTick", task.cursor.input.manufacturing().tick(),
                        "resultKey", task.replyIdentity != null ? task.replyIdentity.resultKey() : task.attempt != null ? task.attempt.resultKey() : ""));
    }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSite;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Mining's ready adapter. Shared body, equipment, stock and navigation ports
 * execute the retained block job; economic staffing supplies actual demand. */
final class FrontierV3OwnedMiningWork {
    private record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold) { }
    private record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold) { }
    private record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SettlementEconomyState economy, List<Person> people, List<Tool> tools,
            ResourceStockState stock, List<ContainerRecord> stores, SettlementActivityState household,
            Set<FrontierV3RejectedApproach.Contact> rejected, long tick) { }
    private record Result(Optional<MiningJob> job) { }
    private static final class Preparation {
        final Input input;
        volatile FrontierWorldState latestGeometry;
        FrontierWorldState geometry;
        List<Person> people;
        List<OwnedMiningWork.Candidate> faces;
        final Map<SubjectId, Tool> toolsById = new HashMap<>();
        List<Tool> faceTools;
        MiningProductionRequests.Selection selection;
        Map<String, Long> missing = Map.of();
        KnownPedestrianRouteKnowledge knowledge;
        int person, tool, face;
        volatile ActivityTrace.Scope traceScope;
        String traceGate = "FILTERING", routeReason = "";
        String traceSource = "";
        int traceBlocked = -1, traceSaved = -1;
        boolean traceCold;
        long traceProjectWork, traceTargetCell;
        Preparation(Input input) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            input.tools().forEach(tool -> toolsById.put(tool.state().owner().subject(), tool));
        }
        Optional<Result> advance() {
            var result = advanceStep();
            if (ActivityTrace.enabled(traceScope)) {
                var facts = new TreeMap<String, Object>();
                facts.put("peopleEligible", people == null ? -1 : people.size()); facts.put("tools", input.tools().size()); facts.put("faces", faces == null ? -1 : faces.size());
                facts.put("personCursor", person); facts.put("toolCursor", tool); facts.put("quotedTools", faceTools == null ? -1 : faceTools.size()); facts.put("faceCursor", face); facts.put("routeReason", routeReason);
                facts.put("missing", missing); facts.put("source", traceSource); facts.put("sourceCold", traceCold); facts.put("sourceBlocked", traceBlocked); facts.put("sourceSaved", traceSaved);
                facts.put("projectWorkTicks", traceProjectWork); facts.put("targetCell", traceTargetCell);
                ActivityTrace.record(traceScope, result.flatMap(Result::job).map(job -> job.admission().successor()).orElse(null), "mining-work-selection", ActivityTrace.Kind.DECISION,
                        result.isEmpty() ? "PREPARING" : result.orElseThrow().job().isPresent() ? "OFFERED" : "NO_CANDIDATE", traceGate,
                        "worker-selection", input.tick(), input.mines().revision(), "", facts);
            }
            return result;
        }
        private Optional<Result> advanceStep() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.mines().owner().subject();
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) { geometry = latestGeometry; knowledge = null; }
            if (people == null) {
                people = input.people().stream().filter(value -> (value.hot() || value.cold().isPresent()) && value.authority().alive()
                        && input.economy().permissions().permits(ResidentWorkKind.EXTRACTION, value.authority().owner().subject())
                        && value.authority().current().isEmpty() && value.authority().pending().isEmpty() && value.authority().continuations().isEmpty()
                        && !input.mines().jobs().containsKey(value.authority().owner().subject())
                        && OrdinaryWorkReadiness.admission(rules, input.household(), value.authority().profile().orElseThrow(), input.tick()).permitted()).sorted(Comparator.comparing(value -> value.authority().owner().subject())).toList();
                if (people.isEmpty() || input.mines().jobs().size() >= rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers())
                    return Optional.of(new Result(Optional.empty()));
                if (!people.isEmpty()) missing = input.economy().production().map(SettlementProductionPlan::shortfalls).orElse(Map.of());
                selection = new MiningProductionRequests.Selection(input.stock(), input.mines());
                return Optional.empty();
            }
            if (faces == null) {
                var ordered = selection.advance();
                if (ordered.isEmpty()) { traceGate = "PROJECT_ORDERING"; return Optional.empty(); }
                faces = ordered.orElseThrow();
            }
            if (person >= people.size() || faces.isEmpty() || input.mines().jobs().size() >= rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers()) return Optional.of(new Result(Optional.empty()));
            if (face >= faces.size()) { PedestrianRoutePlanning.retireCompletedReadPhase(); person++; tool = 0; face = 0; faceTools = null; knowledge = null; return Optional.empty(); }
            var selected = faces.get(face);
            if (faceTools == null) faceTools = selection.quotedTools(selected).stream().map(toolsById::get).filter(Objects::nonNull).toList();
            if (tool >= faceTools.size()) { traceGate = "QUOTED_TOOLS_EXHAUSTED"; nextFace(); return Optional.empty(); }
            var worker = people.get(person); var source = faceTools.get(tool); var item = source.state();
            if (ActivityTrace.enabled(traceScope)) {
                traceSource = selected.source().deposit().site().id().value(); var surface = selected.source().surface().orElse(null);
                traceProjectWork = selected.projectWorkTicks(); traceTargetCell = selected.targetCell();
                traceCold = surface != null && surface.cold(); traceBlocked = surface == null ? -1 : surface.blocked().size(); traceSaved = surface == null ? -1 : surface.saved().size();
            }
            // Planning selects a known destination, not the effect executor.
            if (!selected.source().surface().map(value -> value.permitsCold(selected.source().deposit())
                    || !value.cold() && value.loading().isEmpty()).orElse(worker.hot())) {
                traceGate = "SOURCE_UNAVAILABLE"; nextFace(); return Optional.empty();
            }
            if (!(source.hot() || source.cold()) || item.retired() || item.nativePending() || item.reservation().isPresent()
                    || !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(source.storage().container().id())
                    || !rules.tools().serviceable(item.item(), selected.cell().definition().toolRequirement())) { traceGate = "TOOL_UNAVAILABLE"; rejectTool(); return Optional.empty(); }
            var sourceUse = selection.bind(worker.authority().profile().orElseThrow(), item.item(), rules,
                    selected.source().deposit().site().id(), selected.cell().id(), selected.targetCell());
            if (sourceUse.isEmpty()) { traceGate = "SOURCE_NOT_ADMITTED"; rejectTool(); return Optional.empty(); }
            var declared = EquipmentSourceAccess.pickup(source.storage(), item.item(), input.geometry().bootstrap());
            if (declared.isEmpty()) { traceGate = "TOOL_SOURCE_UNAVAILABLE"; rejectTool(); return Optional.empty(); }
            var endpoint = declared.orElseThrow(); var returnEndpoint = source.returning().container().storage().orElseThrow().endpoint();
            var returnSlot = slot.containerId().equals(returnEndpoint.containerId()) ? slot : new InventoryCustody.ContainerSlot(returnEndpoint.containerId(), 0);
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, home, worker.body().body().location().supportingSurface()));
                passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.facts(), passages);
            }
            var from = worker.body().body().location().supportingSurface();
            var contacts = EquipmentSourceAccess.pickupContacts(source.storage(), endpoint).stream().filter(knowledge::clearStation)
                    .filter(point -> !input.rejected().contains(new FrontierV3RejectedApproach.Contact(worker.authority().owner().subject(), from, point))).toList();
            if (contacts.isEmpty()) { traceGate = "NO_TOOL_CONTACT"; rejectTool(); return Optional.empty(); }
            try {
                var route = KnownPedestrianNavigation.plannedToAny(knowledge.localPlaceRequest(home, from, contacts, PedestrianRouteExtent.COMPLETE));
                endpoint = endpoint.withStation(route.getLast());
            } catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("TO_TOOL", wait); return Optional.empty(); }
            var station = selected.cell().workstation();
            if (input.rejected().contains(new FrontierV3RejectedApproach.Contact(worker.authority().owner().subject(), endpoint.station(), station))) {
                traceGate = "FACE_CONTACT_REFUSED"; nextFace(); return Optional.empty();
            }
            try { knowledge.localPlaceBetween(home, endpoint.station(), station); }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("MINE_ACCESS", wait); return Optional.empty(); }
            // The retained job cuts one block. If the familiar return route
            // used it as a step, ask for an actual surviving route.
            var removedSupport = new SurfaceAnchor(selected.cell().source());
            try {
                var retreat = knowledge.localPlaceBetween(home, station, endpoint.station());
                if (retreat.contains(removedSupport)) {
                    retreat = knowledge.withTaskExclusions(Set.of(removedSupport)).localPlaceBetween(home, station, endpoint.station());
                    if (retreat.contains(removedSupport)) {
                        traceGate = "RETURN_APPROACH_DEPENDS_ON_CUT"; rejectTool(); return Optional.empty();
                    }
                }
            }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("MINE_RETURN", wait); return Optional.empty(); }
            var controller = input.mines().owner(); var acquire = new ResidentAuthorityChange.Acquire(worker.authority().owner(),
                    new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, worker.authority().acceptedSequences().getOrDefault(controller, 0L) + 1),
                    worker.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, input.mines().jobId(input.mines().workSequence() + 1),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var claim = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                    item.acceptedSequences().getOrDefault(controller, 0L) + 1), item.revision(), item.item(), acquire, endpoint);
            var work = MiningJob.prepare(selected.source(), selected.cell(), selected.targetCell(), acquire.successor(), acquire.successor().activityOwnerId(), rules, input.tick()).source(sourceUse.orElseThrow());
            traceGate = "WORKER_AND_FACE_SELECTED";
            return Optional.of(new Result(Optional.of(new MiningJob(acquire, MiningJob.Phase.ADMITTING, claim, returnEndpoint, returnSlot, Optional.empty(), Optional.of(work),
                    Optional.empty(), Optional.empty(), worker.body().body().location().supportingSurface(), Optional.empty(), 1, input.tick()))));
        }
        private void nextFace() { PedestrianRoutePlanning.retireCompletedReadPhase(); face++; tool = 0; faceTools = null; knowledge = null; }
        private void rejectTool() { PedestrianRoutePlanning.retireCompletedReadPhase(); tool++; knowledge = null; }
        private void refused(String leg, KnownPedestrianNavigation.RouteUnavailable wait) {
            traceGate = leg + "_" + wait.status() + (wait.awaitable() ? "_WAIT" : "_TERMINAL");
            routeReason = Objects.toString(wait.getMessage(), ""); if (routeReason.length() > 256) routeReason = routeReason.substring(0, 256);
            if (!wait.awaitable()) rejectTool();
        }
    }

    private static final class Home {
        final Runnable ready;
        final FrontierV3ActivityContinuations cargoContinuations;
        final PedestrianPreparationWaitIndex.Key key;
        Preparation preparation;
        boolean admissionRetired;
        final FrontierV3PreparationContinuation preparationWait = new FrontierV3PreparationContinuation();
        List<SourceProductionRequest> sourceRequests = List.of();
        Map<SubjectId, ExtractionSite> declarations = Map.of();
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> planning;
        CompletableFuture<PersistentExtraction.Receipt> delivery;
        boolean currentReceipt;
        java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentExtraction.Receipt>, PersistentExtraction.Command> retry;
        FrontierV3OwnedCargo cargo;
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Map<FrontierV3RejectedApproach.Contact, FrontierV3RejectedApproach> rejected = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentExecutor> equipment = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentReceiving> returning = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> coldStock = new HashMap<>();
        final Map<SubjectId, UUID> coldWork = new HashMap<>();
        final Map<SubjectId, ColdEquipmentUse.Prepared> coldTools = new HashMap<>();
        Optional<UUID> cancelledTicket = Optional.empty(); UUID cancelledIntent;

        int cursor, nativeCursor;
        long nextPlan;
        volatile ActivityTrace.Scope continuationTraceScope;
        Home(CanonicalOwnerId owner, Runnable ready) {
            this.ready = ready;
            cargoContinuations = FrontierV3ActivityContinuations.traced(owner, "mining-cargoContinuations", () -> continuationTraceScope);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.subject()),
                    new CommandId("executor:mineral-worker-admission"));
        }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Home> homes = new HashMap<>();
    FrontierV3OwnedMiningWork(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        bindings.extractions().values().forEach(owner -> owner.sourcePursuits = () -> sourcePursuits(owner));
    }
    private List<SourceProductionPursuit> sourcePursuits(FrontierV3SecurityOwners.ExtractionHandle owner) {
        var state = owner.state().orElse(null); var resources = bindings.resources().get(owner.owner.subject());
        if (state == null || resources == null || resources.state().isEmpty()) return List.of();
        var requests = MiningProductionRequests.read(resources.state().orElseThrow(), state);
        var home = homes.get(owner.owner.subject());
        var result = new ArrayList<SourceProductionPursuit>();
        for (var request : requests) {
            var selected = ProductionMaterialProgramme.Source.of(request);
            for (var job : state.jobs().values()) {
                boolean unloading = job.phase() == MiningJob.Phase.DRAIN || job.phase() == MiningJob.Phase.TO_STORE || job.phase() == MiningJob.Phase.DEPOSIT;
                boolean productive = switch (job.phase()) {
                    case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_FACE, WORK, EFFECT, ACKNOWLEDGE -> true;
                    default -> false;
                };
                if (unloading) {
                    var economy = bindings.economies().get(owner.owner.subject());
                    var tool = bindings.equipment().get(job.toolClaim().target().subject());
                    productive = economy != null && economy.state().isPresent() && tool != null && tool.state().isPresent()
                            && OwnedMiningWork.canResumeAfterDeposit(bootstrap.ruleset(), state, job, economy.state().orElseThrow(), tool.state().orElseThrow());
                }
                if (!productive || job.work().isEmpty() || job.work().orElseThrow().completed().isPresent()) continue;
                job.work().flatMap(MiningJob.Work::sourceUse).filter(selected::accepts).ifPresent(use -> result.add(new SourceProductionPursuit(request,
                        Optional.of(job.admission().successor()), Optional.of(use), Optional.empty(), unloading ? "RETAINED_CUT_AWAITING_CARGO" : "ACTIVE")));
            }
            if (home == null || home.admissionRetired || home.preparation == null
                    || !MiningProductionRequests.read(home.preparation.input.stock(), home.preparation.input.mines()).contains(request)) continue;
            home.preparationWait.observation().filter(observation -> !observation.state().equals("FAILED") && !observation.state().equals("CANCELLED"))
                    .ifPresent(observation -> result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(observation.condition()), observation.state())));
        }
        return List.copyOf(result);
    }

    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.ExtractionHandle owner) {
        var economy = bindings.economies().get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        if (owner.state().isEmpty() || economy == null || economy.state().isEmpty() || resources == null || resources.state().isEmpty()) return;
        var home = homes.computeIfAbsent(owner.owner.subject(), ignored -> {
            var created = new Home(owner.owner, bindings.economicContinuation(owner.owner, ready));
            bindings.onEquipmentContainerChange(owner.owner, container -> owner.state().stream().flatMap(current -> current.jobs().values().stream())
                    .filter(job -> job.toolReturn().containerId().equals(container)
                        && (job.phase() == MiningJob.Phase.RETURN_TOOL || job.phase() == MiningJob.Phase.TO_RETURN_TOOL)).forEach(job -> created.ready.run()));
            return created;
        });
        home.continuationTraceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        boolean replyOnly = adoptCompleted(level, owner, resources, home);
        var state = owner.state().orElseThrow();
        var requests = MiningProductionRequests.read(resources.state().orElseThrow(), state);
        if (!MiningProductionRequests.sameSelection(requests, home.sourceRequests) || !state.hasDeclarations(home.declarations)) {
            home.sourceRequests = requests; home.declarations = state.sourceDeclarations();
            home.admissionRetired = true; home.nextPlan = level.getGameTime();
            if (home.planning == null) {
                home.preparation = null; home.preparationWait.clear(); FrontierV3ResidentNavigation.releaseNative(home.key);
            }
        }
        home.returning.entrySet().removeIf(entry -> {
            var retained = state.jobs().get(entry.getKey());
            if (retained != null && (retained.phase() == MiningJob.Phase.RETURN_TOOL || retained.phase() == MiningJob.Phase.TO_RETURN_TOOL)) return false;
            entry.getValue().clear(); return true;
        });
        if (home.cargo == null) home.cargo = new FrontierV3OwnedCargo(owner.owner,
                () -> owner.state().map(value -> value.jobs().keySet()).orElse(Set.of()),
                request -> owner.state().flatMap(value -> Optional.ofNullable(value.jobs().get(request.actorId())))
                    .filter(job -> job.phase() == MiningJob.Phase.DEPOSIT && job.admission().successor().equals(request.access().activity().execution())
                        && job.stock().filter(use -> use.equals(request)).isPresent()).isPresent(),
                resources, bindings, residents, system, home.ready, execution -> {
                    if (home.cargoContinuations.signal(execution)) signalCurrent(owner.owner);
                });
        home.cargo.advance(level);
        if (home.preparation != null) { if (home.planning == null || home.planning.isDone()) home.preparation.latestGeometry = environment.geometry(); home.preparation.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject()); }
        var nativeJobs = state.jobs().values().stream().sorted(Comparator.comparing(MiningJob::actor)).toList();
        if (!nativeJobs.isEmpty()) {
            home.nativeCursor = Math.floorMod(home.nativeCursor, nativeJobs.size()); var job = nativeJobs.get(home.nativeCursor++);
            var item = bindings.equipment().get(job.toolClaim().target().subject()); if (item == null) return;
            home.equipment.computeIfAbsent(item.owner.subject(), ignored -> new FrontierV3OwnedEquipmentExecutor(item.owner, item.actor, system,
                    FrontierV3OwnedEquipmentSources.source(bindings, item, actor -> Optional.ofNullable(residents.get(actor)).flatMap(FrontierV3ResidentOwners.ResidentHandle::actuationFacts)), home.ready, Duration.ofSeconds(3))).advance(level);
            var resident = residents.get(job.actor());
            if (resident != null && resident.authorityView().flatMap(value -> value.state().current()).filter(value -> value.controller().equals(owner.owner) && value.execution().activityOwnerId().equals(job.id())).isPresent())
                home.navigation.computeIfAbsent(job.actor(), ignored -> new FrontierV3OwnedActivityNavigation(resident, state.owner(),
                    new FrontierV3ResidentBodyActivities(() -> bindings), home.ready)).advance(level, environment);
        }
        if (home.delivery != null) return;
        var readyCargo = readyCargo(state, home);
        // An unchanged owner reply suppresses its own redundant poll. It cannot
        // suppress an independently completed cargo route for the current job.
        if (replyOnly && readyCargo.isEmpty()) return;
        retireColdTools(home, state); retireColdStock(home, state, resources, level.getGameTime());
        boolean admissionOpen = SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).windowAt(level.getGameTime())
                == SettlementDailySchedule.Window.WORK;
        if (!admissionOpen && home.preparation != null) home.admissionRetired = true;
        var offer = Optional.<MiningJob>empty();
        if (home.preparationWait.inputsReady()) home.preparationWait.clear();
        if (home.planning != null && home.planning.isDone()) {
            var future = home.planning;
            var attempt = home.preparationWait.consume(future);
            home.planning = null; var step = future.join();
            if (!admissionOpen || home.admissionRetired) {
                home.preparation = null; home.preparationWait.clear();
                FrontierV3ResidentNavigation.releaseNative(home.key);
                home.nextPlan = level.getGameTime();
            } else if (step.observation().result().isEmpty()) {
                home.preparationWait.awaitInputs(attempt, home.key, step, "SOURCE_WORK_SELECTION_INPUTS", level.getGameTime(), home.ready);
            } else {
                offer = step.observation().result().orElseThrow().job().filter(job -> economy.state().orElseThrow().permissions().permits(ResidentWorkKind.EXTRACTION, job.actor()));
                home.preparation = null; FrontierV3ResidentNavigation.releaseNative(home.key);
                home.nextPlan = level.getGameTime() + (offer.isPresent() ? 0 : Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()));
            }
        }
        // Retire only speculative admission. Existing jobs must still deposit,
        // return tools and release ownership outside the work window.
        if (!admissionOpen && home.planning == null) {
            home.preparation = null; home.preparationWait.clear();
            FrontierV3ResidentNavigation.releaseNative(home.key);
            home.nextPlan = level.getGameTime();
        }
        if (admissionOpen && offer.isEmpty() && home.planning == null && !home.preparationWait.awaitingInputs() && level.getGameTime() >= home.nextPlan) {
            if (home.preparation == null) {
                home.admissionRetired = false;
                var people = new ArrayList<Person>();
                var householdState = bindings.activities().get(owner.owner.subject()).state().orElse(null);
                for (var declaration : FrontierWorldStateSupport.settlement(bootstrap, owner.owner.subject()).residents()) {
                    var person = residents.get(declaration.id()); if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
                    var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), declaration.id()));
                    var body = person.bodyView().orElseThrow().state();
                    var cold = body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
                    people.add(new Person(person.authorityView().orElseThrow().state(), body, person.actuationFacts().orElseThrow(), entity instanceof Villager && entity.isAlive(), cold));
                }
                var tools = new ArrayList<Tool>();
                for (var item : bindings.homeEquipment(owner.owner.subject())) item.state().ifPresent(value -> {
                    if (!(value.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)) return;
                    var storage = bindings.equipmentSources().get(slot.containerId());
                    var returning = EquipmentSourceAccess.returning(bindings.equipmentSources(), value.lastItem());
                    if (storage != null && returning.isPresent()) tools.add(new Tool(value, storage, returning.orElseThrow(), resources.state().orElseThrow().sources().hot(slot.containerId()),
                            Optional.ofNullable(resources.state().orElseThrow().sources().containers().get(slot.containerId())).filter(ResourceStockSource::permitsCold).isPresent()));
                });
                home.rejected.values().removeIf(value -> value.expired(environment.geometry(), level.getGameTime()));
                home.preparation = new Preparation(new Input(environment.geometry(), state, economy.state().orElseThrow(), List.copyOf(people), List.copyOf(tools),
                        resources.state().orElseThrow(), resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), householdState, Set.copyOf(home.rejected.keySet()), level.getGameTime()));
            }
            var preparation = home.preparation;
            preparation.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(home.key);
            environment.prepareAssignedSlices(home.key.owner(), home.key.command(), ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(preparation::advance)))
                    .ifPresent(future -> { home.planning = future; home.preparationWait.submitted(future, "SOURCE_WORK_SELECTION", preparation.input.tick(), home.ready); });
        }
        if (state.jobs().isEmpty() && offer.isEmpty()) return;
        var offeredActor = offer.map(MiningJob::actor);
        var actor = offeredActor.or(() -> home.cargoContinuations.next(readyCargo).map(ActorExecutionId::actorId)).orElseGet(() -> {
            var actors = state.jobs().keySet().stream().sorted().toList(); home.cursor = Math.floorMod(home.cursor, actors.size()); return actors.get(home.cursor++);
        });
        reviewWorker(level, environment, owner, resources, economy, state, home, actor, offer, false);
    }

    /** Already prepared cargo advances on the existing completion allowance.
     * Discovery, source surveys and normal worker admission stay in advance. */
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.ExtractionHandle owner, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(owner.owner.subject());
        if (home == null || home.cargo == null || !home.currentReceipt && !home.cargoContinuations.hasReady()) return;
        var economy = bindings.economies().get(owner.owner.subject());
        var resources = bindings.resources().get(owner.owner.subject());
        if (owner.state().isEmpty() || economy == null || economy.state().isEmpty() || resources == null || resources.state().isEmpty()) return;
        if (!budget.tryStart()) { signalCurrent(owner.owner); return; }
        adoptCompleted(level, owner, resources, home);
        if (home.delivery != null) return;
        var state = owner.state().orElseThrow();
        var next = home.cargoContinuations.next(readyCargo(state, home));
        if (next.isEmpty()) return;
        reviewWorker(level, environment, owner, resources, economy, state, home, next.orElseThrow().actorId(), Optional.empty(), true);
        if (home.delivery == null && home.cargoContinuations.hasReady()) signalCurrent(owner.owner);
    }

    private void signalCurrent(CanonicalOwnerId owner) {
        bindings.economicCompletionReady(owner);
        ready.run();
    }

    private static List<ActorExecutionId> readyCargo(ExtractionOwnerState state, Home home) {
        return home.cargoContinuations.eligible(actor -> Optional.ofNullable(state.jobs().get(actor))
                .filter(job -> job.phase() == MiningJob.Phase.DRAIN).map(job -> job.admission().successor()).orElse(null), Optional.empty());
    }

    private boolean adoptCompleted(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, Home home) {
        boolean replyOnly = home.delivery != null;
        if (home.delivery != null && home.delivery.isDone()) {
            if (home.delivery.isCompletedExceptionally()) {
                send(home, owner, Objects.requireNonNull(home.retry), home.currentReceipt);
            } else {
                var result = home.delivery.join(); owner.published(new PersistentExtraction.Projection(result.state().revision(), result.state()));
                if (home.cancelledIntent != null && result.state().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.execution().filter(value -> value.intent().equals(home.cancelledIntent)).isPresent())) {
                    home.cancelledTicket.ifPresent(ticket -> FrontierV3OwnedMiningEffect.acknowledge(level, ticket)); home.cancelledTicket = Optional.empty(); home.cancelledIntent = null;
                }
                home.delivery = null; home.retry = null; home.currentReceipt = false; retireColdTools(home, result.state()); retireColdStock(home, result.state(), resources, level.getGameTime());
                home.coldWork.forEach(owner::completeColdPreparation); home.coldWork.clear();
                replyOnly = !result.accepted();
                if (result.accepted()) home.ready.run();
                if (home.cargoContinuations.hasReady()) signalCurrent(owner.owner);
            }
        }
        return replyOnly;
    }

    private void reviewWorker(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.ExtractionHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, FrontierV3SecurityOwners.EconomyHandle economy, ExtractionOwnerState state, Home home,
            SubjectId actor, Optional<MiningJob> offer, boolean currentOnly) {
        var job = state.jobs().get(actor); var offered = offer.orElse(null); var retained = job == null ? offered : job;
        var person = residents.get(actor); if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
        var navigator = home.navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, state.owner(), new FrontierV3ResidentBodyActivities(() -> bindings), home.ready));
        var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
        var tool = bindings.equipment().get(retained.toolClaim().target().subject()); if (tool == null || tool.state().isEmpty()) return;
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)); var hot = Optional.<ActorActuationId>empty();
        var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor)); var grant = retained.activeGrant(authority).orElse(null);
        if (currentOnly && grant == null) return;
        if (entity instanceof Villager nativeBody && grant != null && binding != null) {
            var actuation = new ActorActuationId(new ActorBodyId(actor, binding.authorityEpoch()), grant.execution());
            if (FrontierV3ActorActuation.current(facts, actuation, nativeBody)) hot = Optional.of(actuation);
        }
        var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
        var arrival = Optional.<ActorStationArrival>empty();
        if (job != null && job.goal().isPresent() && hot.isPresent() && entity instanceof Villager nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, job.goal().orElseThrow()))
            arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.goal().orElseThrow()));
        if (job != null && hot.isPresent() && job.work().filter(work -> work.execution().isEmpty()).isPresent()) {
            var work = job.work().orElseThrow(); var source = state.sources().get(work.site());
            if (source != null && source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isEmpty()) {
                var child = work.extraction(); var position = new BlockPos(child.target().x(), child.target().y(), child.target().z());
                if (FrontierV3LoadedWorld.ready(level, position)) {
                    var actual = FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position));
                    if (source.deposit().cells().get(work.cell()).disposition() == io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionDeposit.Disposition.PRESENT && !child.definition().before().equals(actual)) {
                        var observation = new ExtractionOwnerState.BlockObserved(source, child.target(), actual);
                        send(home, owner, reply -> new PersistentExtraction.ObserveBlock(observation, reply)); return;
                    }
                }
            }
        }
        var action = Optional.<ExactEquipmentChange>empty(); var item = tool.state().orElseThrow();
        var returnDestination = Optional.<ShipmentEndpoint>empty();
        if (job != null && grant != null && (job.phase() == MiningJob.Phase.RETURN_TOOL || job.phase() == MiningJob.Phase.TO_RETURN_TOOL)
                && job.toolRequest().isEmpty() && !item.nativePending() && item.item().custody().equals(new InventoryCustody.Actor(actor))) {
            var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, resources, item, job.toolReturn(), hot.isPresent());
            if (FrontierV3OwnedEquipmentReceiving.needsReselection(available, navigator.movementFailure(environment.geometry()))) {
                var receiving = home.returning.computeIfAbsent(actor, ignored -> new FrontierV3OwnedEquipmentReceiving(home.ready));
                navigator.routeRefusal(environment.geometry()).ifPresent(value -> receiving.rejectContact(value, environment.geometry(), level.getGameTime()));
                returnDestination = receiving.advanceAvailable(level, environment, bindings, resources, grant, authority.profile().orElseThrow(), facts, item, hot.isPresent(), level.getGameTime());
            }
            else { var prior = home.returning.remove(actor); if (prior != null) prior.clear(); }
        }
        if (job != null && requiresTransfer(job, item) && arrival.isPresent() && hot.isPresent()) {
            boolean taking = job.phase() == MiningJob.Phase.TAKE_TOOL;
            var endpoint = taking ? job.toolClaim().source() : job.toolReturn(); var storage = bindings.equipmentSources().get(endpoint.containerId());
            var slot = taking && item.item().custody() instanceof InventoryCustody.ContainerSlot value ? Optional.of(value) : Optional.<InventoryCustody.ContainerSlot>empty();
            if (!taking && storage != null) {
                var position = storage.surface().position(); var physical = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), storage.container()).orElse(null);
                if (physical != null && physical.declared()) for (int index = 0; index < physical.inventory().getContainerSize();
                        index++) if (physical.inventory().getItem(index).isEmpty()) { slot = Optional.of(new InventoryCustody.ContainerSlot(endpoint.containerId(), index)); break; }
            }
            if (storage != null && slot.isPresent()) action = Optional.of(new ExactEquipmentChange.Transfer(item.owner(), new OwnerOperationId(owner.owner, OwnerOperationId.Kind.EQUIPMENT_TRANSFER,
                    item.acceptedSequences().getOrDefault(owner.owner, 0L) + 1), job.toolClaim().operation(), item.revision(), item.item(), hot.orElseThrow(),
                    new EquipmentVisit(taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                        new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.EXTRACTION, job.id(), actor, endpoint.containerId()), level.getGameTime()),
                        new FixedPosition(new FixedScalar(Math.round(entity.getX() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getY() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getZ() * FixedScalar.SCALE)))),
                    endpoint, slot.orElseThrow(), storage.custody()));
        }
        if (job != null && requiresTransfer(job, item)
                && grant != null && coldActor.isPresent()) {
            action = coldTool(job, grant, item, resources, coldActor.orElseThrow()).map(value -> (ExactEquipmentChange) value);
        }
        if (job != null && job.phase() == MiningJob.Phase.WORK && job.work().filter(value -> value.progress().running() && value.progress().activeUntilTick() > level.getGameTime()).isPresent()
                && hot.filter(value -> value.execution().equals(job.admission().successor())).isPresent() && arrival.isPresent() && entity instanceof Villager nativeBody) {
            var crop = job.work().orElseThrow().extraction().target();
            FrontierV3WorkPresentation.face(nativeBody, new net.minecraft.world.phys.Vec3(crop.x() + .5, crop.y() + .5, crop.z() + .5));
            FrontierV3WorkPresentation.pulse(nativeBody, io.farfrontier.palemirror.internal.network.ResidentWorkGesture.STRIKE);
        }
        if (job != null && job.phase() == MiningJob.Phase.EFFECT && job.work().orElseThrow().completed().isEmpty()) {
            var outcome = FrontierV3OwnedMiningEffect.apply(level, bootstrap.ruleset(), state, job, person, item, resources.state().orElseThrow(), navigator, home.ready);
            if (outcome.completed().isPresent()) {
                var completed = outcome.completed().orElseThrow();
                long completedAt = level.getGameTime();
                send(home, owner, reply -> new PersistentExtraction.WorkCompleted(job, completed, completedAt, reply));
            } else if (outcome.unused()) {
                home.cancelledTicket = outcome.ticket(); home.cancelledIntent = job.work().orElseThrow().execution().orElseThrow().intent();
                long cancelledAt = level.getGameTime();
                send(home, owner, reply -> new PersistentExtraction.WorkCancelled(job, cancelledAt, reply));
            }
            if (home.delivery != null) home.delivery.whenComplete((ignored, failure) -> home.ready.run());
            return;
        }
        if (job != null && job.phase() == MiningJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().hot().isPresent()) {
            job.work().orElseThrow().completed().orElseThrow().effect().nativeResult().ifPresent(value -> FrontierV3OwnedMiningEffect.acknowledge(level, value.ticket()));
            long acknowledgedAt = level.getGameTime();
            send(home, owner, reply -> new PersistentExtraction.NativeAcknowledged(job, acknowledgedAt, reply));
            home.delivery.whenComplete((ignored, failure) -> home.ready.run()); return;
        }
        var effect = Optional.<MiningJob.Execution>empty();
        if (job != null && job.phase() == MiningJob.Phase.WORK && job.work().orElseThrow().progress().complete()
                && hot.isPresent() && arrival.isPresent() && grant != null)
            effect = entity instanceof Villager nativeBody ? FrontierV3OwnedMiningEffect.prepare(level, bootstrap.ruleset(), state, job, grant, hot.orElseThrow(), item, resources.state().orElseThrow(), nativeBody, navigator,
                home.ready) : Optional.empty();
        if (job != null && job.phase() == MiningJob.Phase.WORK && job.work().orElseThrow().progress().complete() && coldActor.isPresent() && grant != null
                && FrontierV3OwnedMiningEffect.supportAvailable(level, job.work().orElseThrow().extraction().target(), state.owner(), home.ready))
            effect = OwnedMiningWork.cold(bootstrap.ruleset(), state, job, grant, item, resources.state().orElseThrow(), coldActor.orElseThrow());
        // Completion-only restricts discovery, not the meaning of a work gate.
        // A made-up false here discards the retained next cut while depositing.
        var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
        boolean ordinary = OrdinaryWorkReadiness.admission(bootstrap.ruleset(), household, authority.profile().orElseThrow(), level.getGameTime()).permitted();
        var deposit = job != null && job.phase() == MiningJob.Phase.DRAIN ? home.cargo.destination(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), job.cargoAccount(), List.of(job.returnTo())),
                coldActor.isPresent(), currentOnly).order() : Optional.<ActorContainerItemOrder>empty();
        var transfer = job != null && job.phase() == MiningJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent()
                    ? home.cargo.step(level, job.delivery().orElseThrow(), hot.orElseThrow(), body.sequence()) : Optional.<ActorItemTransferStep>empty();
        var coldTransfer = Optional.<ResourceStockColdChange.Transfer>empty();
        if (job != null && job.phase() == MiningJob.Phase.DEPOSIT && grant != null && coldActor.isPresent() && body.body().location().supportingSurface().equals(job.delivery().orElseThrow().station())
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent()) {
            var order = job.delivery().orElseThrow(); var source = resources.state().orElseThrow().sources().containers().get(order.containerEndpoint().containerId());
            if (source != null && source.permitsCold()) {
                var capacity = FrontierV3ColdStorageCapacity.capture(bindings, resources, source, order.portion().itemKind());
                if (capacity.isPresent()) coldTransfer = Optional.of(new ResourceStockColdChange.Transfer(resources.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        resources.state().orElseThrow().operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                        MiningJob.access(job.stock().orElseThrow()), new ResourceStockColdChange.Actor(body, coldActor.orElseThrow().vacancy()), order, source, capacity));
            }
        }
        var refusal = navigator.routeRefusal(environment.geometry());
        if (job != null && job.phase() == MiningJob.Phase.TO_STORE && refusal.isPresent())
            home.cargo.rejectedContact(job.delivery().orElseThrow(), environment.geometry());
        if (job != null && (job.phase() == MiningJob.Phase.TO_TOOL || job.phase() == MiningJob.Phase.TO_FACE)) refusal.ifPresent(value -> {
            var point = job.goal().orElseThrow();
            var key = new FrontierV3RejectedApproach.Contact(actor, value.origin(), point);
            if (!home.rejected.containsKey(key)) {
                home.rejected.put(key, new FrontierV3RejectedApproach(environment.geometry(),
                        KnownPedestrianRouteKnowledge.geometryFootprint(List.of(value.origin(), point), 3),
                        SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).nextWindowBoundaryAfter(level.getGameTime())));
                home.admissionRetired = true;
            }
        });
        boolean unavailable = job != null && job.phase() == MiningJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent() && transfer.isEmpty();
        if (currentOnly && deposit.isEmpty()) {
            if (home.cargo.needsDiscovery(actor)) home.ready.run();
            return;
        }
        if (currentOnly) {
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, job.admission().successor(), "mining-completion-review", ActivityTrace.Kind.DECISION,
                    job.phase().name(), "CURRENT_FACTS", job.id().value(), level.getGameTime(), state.revision(), "",
                    Map.of("ordinaryWork", ordinary, "nextCell", job.work().map(MiningJob.Work::cell).orElse(-1L), "stockRevision", resources.state().orElseThrow().revision()));
        }
        var input = new MiningWorkReview.Input(actor, Optional.ofNullable(job), authority, body, economy.state().orElseThrow(), item, resources.state().orElseThrow(), arrival, coldActor,
                offer, action, effect, deposit, transfer, coldTransfer, unavailable, ordinary, level.getGameTime(), returnDestination, refusal);
        coldTransfer.ifPresent(prepared -> { resources.prepareCold(prepared); home.coldStock.put(actor, prepared); });
        if (effect.filter(value -> value.cold().isPresent()).isPresent()) {
            owner.prepareColdWork(job, effect.orElseThrow()); home.coldWork.put(actor, effect.orElseThrow().intent());
        }
        if (action.orElse(null) instanceof ColdEquipmentUse.Prepared prepared) {
            tool.prepareCold(prepared); home.coldTools.put(actor, prepared);
        }
        send(home, owner, reply -> new PersistentExtraction.ReviewWork(input, reply), currentOnly);
    }
    private void retireColdStock(Home home, ExtractionOwnerState current, FrontierV3SecurityOwners.ResourceHandle stock, long tick) {
        for (var iterator = home.coldStock.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            if (stock.state().filter(state -> state.accepted(request)).isPresent() || job == null || !job.stock().equals(Optional.of(request))) {
                if (!stock.state().orElseThrow().accepted(request)) home.cargo.rejected(request.order(), tick, bootstrap.ruleset());
                stock.completeCold(request); iterator.remove();
            }
        }
    }
    private void retireColdTools(Home home, ExtractionOwnerState current) {
        for (var iterator = home.coldTools.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            var item = bindings.equipment().get(request.target().subject());
            if (job == null || !job.toolRequest().equals(Optional.of(request)) || item.state().filter(value -> value.coldUse().last().filter(last -> last.request().equals(request)).isPresent()).isPresent()) {
                item.completeCold(request); iterator.remove();
            }
        }
    }
    private Optional<ColdEquipmentUse.Prepared> coldTool(MiningJob job, ResidentAuthorityState.Grant grant, ExactEquipmentState item,
            FrontierV3SecurityOwners.ResourceHandle resources, OwnedWorkEffect.ColdResult actor) {
        boolean taking = job.phase() == MiningJob.Phase.TAKE_TOOL;
        var endpoint = taking ? job.toolClaim().source() : job.toolReturn();
        if (!actor.actor().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var stock = resources.state().orElseThrow(); var source = stock.sources().containers().get(endpoint.containerId());
        if (source == null || !source.permitsCold() || bindings.containerEquipment(source.container()).stream().anyMatch(handle -> handle.state().isEmpty() || handle.failed() || handle.state().orElseThrow().nativePending())) return Optional.empty();
        var snapshot = FrontierV3ColdStorageCapacity.captureExact(bindings, resources, source); if (snapshot.isEmpty()) return Optional.empty();
        var capacity = snapshot.orElseThrow().capacity();
        var exact = snapshot.orElseThrow().exact();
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
    private static boolean requiresTransfer(MiningJob job, ExactEquipmentState item) {
        if (job.toolRequest().isPresent() || item.retired() || item.nativePending() || !item.reservation().equals(Optional.of(job.toolClaim()))) return false;
        return job.phase() == MiningJob.Phase.TAKE_TOOL && item.item().custody() instanceof InventoryCustody.ContainerSlot
                || job.phase() == MiningJob.Phase.RETURN_TOOL && item.item().custody().equals(new InventoryCustody.Actor(job.actor()));
    }
    private void send(Home home, FrontierV3SecurityOwners.ExtractionHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentExtraction.Receipt>, PersistentExtraction.Command> request) {
        send(home, owner, request, false);
    }

    private void send(Home home, FrontierV3SecurityOwners.ExtractionHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentExtraction.Receipt>, PersistentExtraction.Command> request, boolean current) {
        home.retry = request;
        home.currentReceipt = current;
        home.delivery = AskPattern.<PersistentExtraction.Command, PersistentExtraction.Receipt>ask(owner.actor, request::apply, Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        home.delivery.whenComplete((ignored, failure) -> {
            home.ready.run();
            if (current || home.cargoContinuations.hasReady()) signalCurrent(owner.owner);
        });
    }

}

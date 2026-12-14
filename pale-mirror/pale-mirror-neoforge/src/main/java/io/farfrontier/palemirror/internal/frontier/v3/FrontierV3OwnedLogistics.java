package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.AuthoredStoragePlan;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;

/** Registered logistics adapter. Worker threads prepare immutable choices;
 * Minecraft performs only the existing bounded physical transfer steps. */
final class FrontierV3OwnedLogistics {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private record StationDemand(SubjectId id, Optional<StationSupplyOrder> supply, Optional<ProductionOperation.Id> operation,
            boolean transformed, boolean burning, List<Optional<CustodyAccount>> ports) { }
    /** Demand depends on orders and physical ports, not attendance/clock churn.
     * Keep the captured basis with the result: a change during preparation must
     * still bypass the periodic fallback after that older result is adopted. */
    private record DemandBasis(long allocation, List<StationDemand> stations, List<CargoDeliveryNeed> exports) {
        static DemandBasis read(ResourceStockState stock, List<ProductionStationOwnerState> stations, List<CargoDeliveryNeed> exports, long tick) {
            return new DemandBasis(stock.allocations().sequence(), stations.stream().map(station -> {
                var operation = station.machine().operation();
                var ports = new ArrayList<Optional<CustodyAccount>>();
                for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.OUTPUT, ActorContainerItemOrder.StationPort.FUEL)) {
                    if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) continue;
                    ports.add(Optional.ofNullable(stock.resources().accounts().get(ContainerResourceAccounts.id(station.station().custody(port)))));
                }
                return new StationDemand(station.station().id(), station.supply(), operation.map(ProductionOperation::id),
                        operation.filter(ProductionOperation::transformed).isPresent(), station.machine().burnRemaining(tick) > 0, List.copyOf(ports));
            }).toList(), List.copyOf(exports));
        }
    }
    record DemandPreparationState(long allocationSequence, long plannedAtTick, String phase,
            Optional<OwnerWait> condition, String failure) { }
    private record DemandPreparation(List<CargoDeliveryNeed> deliveries, Map<SubjectId, StationFuelReceiving.Requirement> fuel,
            Set<SubjectId> buffers, DemandBasis basis, String trigger, long plannedAtTick, long completedAtNanos) {
        DemandPreparation { deliveries = List.copyOf(deliveries); fuel = Map.copyOf(fuel); buffers = Set.copyOf(buffers); }
    }
    FrontierV3OwnedLogistics(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        CargoReceivingRules.prepare();

        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bindings.logistics().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) { homes.get(index).advance(level, environment); }
    void adoptCompleted(ServerLevel level, int index) { homes.get(index).adoptCompleted(level); }
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        homes.get(index).resumeCurrent(level, environment, budget);
    }
    void releaseNativeSources(ServerLevel level) { homes.forEach(home -> home.cargo.releaseNativeSources(level)); }
    private final class Home {
        final Runnable ready;
        final FrontierV3SecurityOwners.LogisticsHandle owner;
        final FrontierV3SecurityOwners.ResourceHandle stock;
        final FrontierV3OwnedCargo cargo;
        final FrontierV3OwnedEquipmentTransactions equipment;
        final List<SubjectId> people;
        final FrontierV3OwnedLogisticsPlanning planning;
        boolean preparationTurn = true;
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Set<SubjectId> rejectedReceivers = new HashSet<>();
        final Set<SubjectId> rejectedSources = new HashSet<>();
        final Map<SubjectId, ActorContainerItemOrder> alternativeReceivers = new HashMap<>();
        final Map<SubjectId, Map<SubjectId, Long>> exactRejected = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentReceiving> exactReceiving = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedServiceParking> parking = new HashMap<>();
        final Map<SubjectId, FrontierV3FollowingApproach> onward = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> pins = new HashMap<>();
        final Map<SubjectId, ResourceStockSourceTransfer> sourcePins = new HashMap<>();
        CompletableFuture<PersistentLogistics.ReviewReceipt> reply;
        LogisticsOwnerState replyBasis;
        ResourceStockState replyStock;
        ActorExecutionId replyExecution;
        Map<CanonicalOwnerId, Long> replyPublications = Map.of();
        final Set<CanonicalOwnerId> publicationSubscriptions = new HashSet<>();
        ResourceStockChange reviewedStockResponse;
        final FrontierV3ActivityContinuations continuations;
        volatile ActivityTrace.Scope traceScope;
        boolean suppressReview;
        CompletableFuture<DemandPreparation> demands;
        final FrontierV3PreparationContinuation demandContinuation = new FrontierV3PreparationContinuation();
        DemandBasis preparingDemandBasis, failedDemandBasis;
        long preparingDemandTick;
        FrontierV3PreparationContinuation.Failure demandFailure;
        DemandBasis demandedBasis;
        Map<SubjectId, StationFuelReceiving.Requirement> fuelRequirements = Map.of();
        long nextDemands;
        Set<SubjectId> buffers = Set.of();
        final ImmutableInputView<Set<SubjectId>> fieldContacts = new ImmutableInputView<>();
        final FrontierV3FairTurn<SubjectId> turns = new FrontierV3FairTurn<>();
        LogisticsOwnerState traced;
        ServerLevel nativeLevel;
        FrontierV3ResidentEnvironment nativeEnvironment;
        Home(FrontierV3SecurityOwners.LogisticsHandle owner) {
            this.owner = owner; ready = bindings.economicContinuation(owner.owner, FrontierV3OwnedLogistics.this.ready); stock = bindings.resources().get(owner.owner.subject());
            continuations = new FrontierV3ActivityContinuations(this::traceContinuation);
            owner.continuations = continuations::observations;
            owner.demandPreparation = this::demandPreparation;
            owner.followingApproaches = () -> onward.values().stream().flatMap(value -> value.observation().stream()).toList();
            stock.onPublication(owner.owner, () -> publicationChanged(stock.owner));
            owner.onPublication(owner.owner, () -> publicationChanged(owner.owner));
            people = bootstrap.settlements().stream().filter(value -> value.id().equals(owner.owner.subject())).findFirst().orElseThrow().residents().stream().map(Resident::id).sorted().toList();
            planning = new FrontierV3OwnedLogisticsPlanning(ready, () -> bindings.economicCompletionReady(owner.owner), event -> {
                if (nativeLevel == null) return;
                var scope = FrontierV3ActivityTrace.scope(nativeLevel, owner.owner.subject());
                if (!ActivityTrace.enabled(scope)) return;
                var details = new TreeMap<String, Object>(event.facts().get());
                details.put("economyRevision", bindings.economies().get(owner.owner.subject()).state().map(SettlementEconomyState::revision).orElse(-1L));
                ActivityTrace.record(scope, null, "logistics-preparation", ActivityTrace.Kind.DECISION, event.phase(), event.reason(),
                        owner.owner.subject().value(), nativeLevel.getGameTime(), owner.state().map(LogisticsOwnerState::revision).orElse(-1L), "ADVISORY", details);
            });
            owner.preparations = planning::preparationStates;
            cargo = new FrontierV3OwnedCargo(owner.owner, () -> owner.state().map(value -> value.jobs().keySet()).orElse(Set.of()),
                    this::admitted, stock, bindings, residents, system, this::wakeStockWork, execution -> wakeCourier(execution.actorId()));
            equipment = new FrontierV3OwnedEquipmentTransactions(bindings, system, this::wakeEquipmentWork, actor -> Optional.ofNullable(residents.get(actor)).flatMap(FrontierV3ResidentOwners.ResidentHandle::actuationFacts));
            for (var actor : people) {
                var person = residents.get(actor);
                if (person == null) continue;
                person.onBodyChange(owner.owner, () -> { publicationChanged(person.bodyId()); wakeBody(person); });
                person.onAuthorityChange(owner.owner, () -> {
                    publicationChanged(person.authorityId());
                    wakeCourier(actor);
                    if (!owner.demands.isEmpty() && currentJob(actor) == null
                            && person.authorityView().filter(view -> FrontierV3OwnedLogisticsPlanning.Worker.available(view.state())).isPresent()
                            && bindings.economies().get(owner.owner.subject()).state().filter(economy ->
                                economy.permissions().permits(ResidentWorkKind.LOGISTICS, actor)).isPresent())
                        ready.run();
                });
            }
        }
        private void signalCurrent() {
            bindings.economicCompletionReady(owner.owner);
            FrontierV3OwnedLogistics.this.ready.run();
        }
        private LogisticsJob currentJob(SubjectId actor) {
            return owner.state().map(state -> state.jobs().get(actor)).orElse(null);
        }
        private void wakeCourier(SubjectId actor) {
            var job = currentJob(actor);
            if (job != null && continuations.requestService(job.admission().successor())) signalCurrent();
        }
        private void wakeBody(FrontierV3ResidentOwners.ResidentHandle person) {
            var job = currentJob(person.declaration().id());
            var body = person.bodyView().map(value -> value.state()).orElse(null);
            if (job == null || body == null) return;
            boolean atTarget = body.travel().isEmpty() && body.body().location().supportingSurface().equals(job.target());
            if (atTarget && job.assignedStationDelivery().isPresent())
                bindings.staffingReady(owner.owner.subject());
            if (atTarget || job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE
                    || job.phase() == LogisticsJob.Phase.CLEARING && body.travel().isEmpty()) {
                if (continuations.requestService(job.admission().successor())) signalCurrent();
            }
        }
        private void publicationChanged(CanonicalOwnerId producer) {
            if (continuations.published(producer)) signalCurrent();
        }
        private void wakeEquipmentWork() {
            // A refused transaction may leave the item revision unchanged. Its
            // completed native reply is itself the wake, not a fake publication.
            owner.state().ifPresent(state -> state.jobs().values().stream()
                    .filter(job -> job.cargo() instanceof LogisticsJob.Equipment item && item.pending().isPresent())
                    .forEach(job -> wakeCourier(job.actor())));
            ready.run();
        }
        private void wakeStockWork() {
            owner.state().flatMap(LogisticsOwnerState::stock).ifPresent(request -> {
                continuations.signal(LogisticsOwnerState.access(request).activity().execution());
                signalCurrent();
            });
            ready.run();
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var state = owner.state().orElse(null); if (state == null) return false;
            var job = state.jobs().get(request.actorId());
            var order=switch(request) {case ResourceStockChange.Transfer transfer -> transfer.order();case ResourceStockSourceTransfer transfer -> transfer.order();default -> null;};
            if (job == null || !job.admission().successor().equals(request.access().activity().execution()) || !(job.cargo() instanceof LogisticsJob.Materials)
                    || job.phase() != LogisticsJob.Phase.TAKE && job.phase() != LogisticsJob.Phase.PLACE || !job.interaction().equals(order)) return false;
            var entity = nativeLevel == null ? null : nativeLevel.getEntity(ActorBodyId.entityId(bootstrap.worldId(), job.actor()));
            return !(entity instanceof Villager resident) || FrontierV3SemanticMovement.arrived(nativeLevel, resident, job.target());
        }
        private boolean canAdmit() {
            // Admission owns the approach. The subsequent TAKE/PLACE still
            // competes for the single stock visit on actual arrival.
            return reply == null;
        }
        private FrontierV3OwnedLogisticsPlanning.Input preparationInput(FrontierV3ResidentEnvironment environment,
                LogisticsOwnerState state, ResourceStockState resources, SettlementEconomyState economy) {
            var workers = economy.permissions().workers(ResidentWorkKind.LOGISTICS).stream().sorted().map(residents::get)
                    .filter(person -> person != null && !person.failed() && person.authorityView().isPresent() && person.actuationFacts().isPresent())
                    .map(person -> new FrontierV3OwnedLogisticsPlanning.Worker(person.authorityView().orElseThrow().state(), person.actuationFacts().orElseThrow()))
                    .filter(worker -> worker.authority().alive()).toList();
            return new FrontierV3OwnedLogisticsPlanning.Input(environment.geometry(), state, resources, stock.sources,
                    bindings.homeEquipment(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList(),
                    workers, owner.demands, buffers);
        }
        void adoptCompleted(ServerLevel level) {
            adoptDemands(level);
            if (reply != null && reply.isDone()) {
                var receipt = reply.join();
                tracePlacement(replyBasis, receipt.state(), replyStock, level.getGameTime());
                boolean overtaken = receipt.state().revision() != replyBasis.revision() && !receipt.accepted();
                var execution = replyExecution; var observed = replyPublications;
                replyBasis = null; replyStock = null; replyExecution = null; replyPublications = Map.of(); reply = null;
                owner.published(new PersistentLogistics.Projection(receipt.state().revision(), receipt.state(), owner.refusedStock(), owner.refusedEquipment()));
                adoptReviewOutcome(level, execution, receipt, observed);
                if (execution != null && (receipt.accepted() || overtaken)) {
                    var currentJob = owner.state().map(state -> state.jobs().get(execution.actorId())).orElse(null);
                    if (currentJob != null && currentJob.id().equals(execution.activityOwnerId()))
                        continuations.signal(currentJob.admission().successor());
                }
                boolean prepared = planning.readyContinuation(canAdmit());
                suppressReview = !receipt.accepted() && !prepared;
                if (receipt.accepted() || prepared) ready.run();
            }
            if (nativeEnvironment == null || owner.failed() || stock.failed()) return;
            var current = owner.state().orElse(null); var resources = stock.state().orElse(null);
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null);
            if (current == null || resources == null || economy == null) return;
            // Adopt the finished calculation even if an existing courier has
            // priority for the next owner transition. The offer can wait intact.
            boolean canAdmit = canAdmit() && !continuations.hasReady();
            if (!planning.readyContinuation(canAdmit)) return;
            var offer = planning.advanceCompleted(nativeEnvironment, preparationInput(nativeEnvironment, current, resources, economy),
                    level.getGameTime(), canAdmit);
            offer.ifPresent(job -> submitPreparedOffer(level, current, economy, job));
        }
        private void adoptReviewOutcome(ServerLevel level, ActorExecutionId execution, PersistentLogistics.ReviewReceipt receipt,
                Map<CanonicalOwnerId, Long> observed) {
            if (execution == null) return;
            var current = owner.state().orElse(null);
            if (current == null || current.revision() != receipt.state().revision()) return;
            var job = current.jobs().get(execution.actorId());
            if (job == null || !job.admission().successor().equals(execution)) return;
            var dependency = receipt.outcome().dependency().orElse(null);
            if (dependency instanceof LogisticsReview.Dependency.Operation operation) {
                receipt.state().stock().filter(request -> request.operation().equals(operation.operation().operation()))
                        .ifPresent(request -> waitForStock(level, receipt.state(), request));
            } else if (dependency instanceof LogisticsReview.Dependency.Publication publication) {
                boolean subscribed = true;
                for (var producer : publication.publications().producers()) subscribed &= subscribe(producer);
                var versions = new HashMap<CanonicalOwnerId, Long>();
                publication.publications().producers().forEach(producer -> versions.put(producer, observed.getOrDefault(producer, -1L)));
                var dependencyVersions = new OwnerVersionDependency(versions);
                var waiting = new OwnerWait(dependencyVersions, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, publication.reason().name(), level.getGameTime());
                if (subscribed && continuations.await(execution, waiting, () -> dependencyVersions.changed(this::publicationSequence))) signalCurrent();
            } else if (dependency instanceof LogisticsReview.Dependency.Preparation preparation
                    && preparation.reason() == LogisticsReview.WaitReason.RECEIVING_APPROACH && job.phase() == LogisticsJob.Phase.TAKE) {
                var approach = onward.get(job.actor());
                if (approach != null && approach.await(execution, continuations, level.getGameTime(), this::signalCurrent)) signalCurrent();
            }
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (!ActivityTrace.enabled(scope)) return;
            var facts = new TreeMap<String, Object>();
            String status, reason;
            if (dependency != null) {
                status = "WAITING"; reason = dependency.reason().name();
                if (dependency instanceof LogisticsReview.Dependency.Operation operation) {
                    facts.put("producer", operation.operation().producer().toString());
                    facts.put("operation", operation.operation().operation().toString());
                } else if (dependency instanceof LogisticsReview.Dependency.Publication publication)
                    facts.put("producers", publication.publications().producers().stream().map(Object::toString).sorted().toList());
            } else if (receipt.outcome() instanceof OwnerReviewOutcome.Superseded<?, ?> superseded) {
                status = "SUPERSEDED"; reason = superseded.reason();
            } else { status = "CHANGED"; reason = "TRANSITION"; }
            ActivityTrace.record(scope, execution, "logistics-review", ActivityTrace.Kind.DECISION, status, reason,
                    job.id().value(), level.getGameTime(), receipt.state().revision(), "OWNER_REPLY", facts);
        }
        private boolean subscribe(CanonicalOwnerId producer) {
            if (publicationSubscriptions.contains(producer)) return true;
            if (producer.kind() == CanonicalOwnerId.Kind.EXACT_CUSTODY) {
                var item = bindings.equipment().get(producer.subject());
                if (item == null || item.failed() || !item.owner.equals(producer)) return false;
                item.onChange(owner.owner, () -> publicationChanged(producer));
            } else if (producer.kind() == CanonicalOwnerId.Kind.PRODUCTION_STATION) {
                var station = bindings.stations().get(producer.subject());
                if (station == null || station.failed() || !station.owner.equals(producer)) return false;
                station.onPublication(owner.owner, () -> publicationChanged(producer));
            }
            publicationSubscriptions.add(producer); return true;
        }
        private long publicationSequence(CanonicalOwnerId producer) {
            if (producer.equals(owner.owner)) return owner.state().map(LogisticsOwnerState::revision).orElse(-1L);
            if (producer.equals(stock.owner)) return stock.state().map(ResourceStockState::revision).orElse(-1L);
            var person = residents.get(producer.subject());
            if (person != null) {
                if (producer.equals(person.authorityId())) return person.authorityView().map(PersistentResidentAuthority.Projection::sequence).orElse(-1L);
                if (producer.equals(person.bodyId())) return person.bodyView().map(value -> value.state().sequence()).orElse(-1L);
            }
            if (producer.kind() == CanonicalOwnerId.Kind.EXACT_CUSTODY) {
                var item = bindings.equipment().get(producer.subject());
                if (item != null && item.owner.equals(producer)) return item.state().map(ExactEquipmentState::revision).orElse(-1L);
            } else if (producer.kind() == CanonicalOwnerId.Kind.PRODUCTION_STATION) {
                var station = bindings.stations().get(producer.subject());
                if (station != null && station.owner.equals(producer)) return station.state().map(ProductionStationOwnerState::revision).orElse(-1L);
            }
            return -1;
        }
        private Map<CanonicalOwnerId, Long> observePublications(LogisticsJob job) {
            var producers = new HashSet<CanonicalOwnerId>(List.of(owner.owner, stock.owner));
            var person = residents.get(job.actor()); producers.add(person.authorityId()); producers.add(person.bodyId());
            if (job.cargo() instanceof LogisticsJob.Equipment equipment) producers.add(equipment.item());
            else if (((LogisticsJob.Materials) job.cargo()).trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port)
                producers.add(new CanonicalOwnerId(owner.owner.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, port.spec().id()));
            var result = new HashMap<CanonicalOwnerId, Long>();
            producers.forEach(producer -> result.put(producer, publicationSequence(producer)));
            return Map.copyOf(result);
        }
        private void submitPreparedOffer(ServerLevel level, LogisticsOwnerState state, SettlementEconomyState economy, LogisticsJob offer) {
            var person = residents.get(offer.actor());
            if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty()) return;
            submitOffer(level, state, economy, person.authorityView().orElseThrow().state(), person.bodyView().orElseThrow().state(), offer);
        }
        private void submitOffer(ServerLevel level, LogisticsOwnerState state, SettlementEconomyState economy,
                ResidentAuthorityState authority, ActorBodyOwnerState body, LogisticsJob offer) {
            var input = new LogisticsReview.Input(authority, body, stock.state().orElseThrow(), economy,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    owner.refusedStock(), Optional.of(offer), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), false, owner.demands.stream().filter(need -> need.requester().equals(offer.requester())
                        && need.id().equals(offer.request()) && (need.materialDestination().isPresent() || need.fungibleCollection())).findFirst(), level.getGameTime(), LogisticsReview.Receiving.READY);
            submitReview(state, input);
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            nativeLevel = level; nativeEnvironment = environment;
            if (owner.failed() || stock.failed()) throw new IllegalStateException("logistics participant stopped");
            var state = owner.state().orElse(null); if (state == null || stock.state().isEmpty()) return;
            cargo.advance(level);
            retireTransfers(state);
            exactReceiving.entrySet().removeIf(entry -> {
                if (state.jobs().containsKey(entry.getKey())) return false; entry.getValue().clear(); return true;
            });
            parking.entrySet().removeIf(entry -> {
                var job = state.jobs().get(entry.getKey());
                if (job != null && job.phase() == LogisticsJob.Phase.CLEARING) return false;
                entry.getValue().clear();
                return true;
            });
            owner.departures.entrySet().removeIf(entry -> {
                var job = state.jobs().get(entry.getKey());
                return job == null || !entry.getValue().execution().equals(job.admission().successor())
                        || !(job.pendingPickup() || job.phase() == LogisticsJob.Phase.TO_DESTINATION);
            });
            onward.entrySet().removeIf(entry -> {
                var job = state.jobs().get(entry.getKey());
                if (job != null && job.pendingPickup() && residents.get(entry.getKey()).authorityView()
                        .filter(view -> view.state().permitsActuation(job.admission().successor())).isPresent()) return false;
                entry.getValue().clear();
                return true;
            });
            alternativeReceivers.keySet().retainAll(state.jobs().keySet());
            exactRejected.keySet().retainAll(state.jobs().keySet()); rejectedReceivers.retainAll(state.jobs().keySet()); rejectedSources.retainAll(state.jobs().keySet());
            trace(level, state);
            updateDemands(level, environment);
            if (reply != null && reply.isDone()) { adoptCompleted(level); suppressReview = false; return; }
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null); if (economy == null) return;
            boolean canAdmit = canAdmit();
            if (preparationTurn || state.jobs().isEmpty() || planning.readyContinuation(canAdmit)) {
                preparationTurn = false;
                var offer = planning.advance(environment, preparationInput(environment, state, stock.state().orElseThrow(), economy),
                        level.getGameTime(), canAdmit);
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "logistics-selection", ActivityTrace.Kind.DECISION,
                        offer.isPresent() ? "OFFER" : "PREPARING", "", owner.owner.subject().value(), level.getGameTime(), state.revision(), "ADVISORY", planning.observation());
                if (offer.isPresent()) { submitPreparedOffer(level, state, economy, offer.orElseThrow()); return; }
            } else preparationTurn = true;
            if (reply != null) return;
            if (suppressReview) { suppressReview = false; return; }
            var pendingStock = state.stock().orElse(null);
            if (pendingStock != null && !ResourceStockResponses.ready(stock.state().orElseThrow(), pendingStock, owner.refusedStock())) {
                waitForStock(level, state, pendingStock);
                return; // Native cargo service and independent preparation ran above.
            }
            var actor = state.stock().map(value -> LogisticsOwnerState.access(value).activity().execution().actorId())
                    .orElseGet(() -> turns.next(state.jobs().keySet(), java.util.function.Function.identity()).orElse(null));
            if (actor == null) return;
            var job = state.jobs().get(actor);
            reviewJob(level, environment, state, economy, job, false);
        }
        private void waitForStock(ServerLevel level, LogisticsOwnerState state, ResourceStockChange request) {
            var execution = LogisticsOwnerState.access(request).activity().execution();
            var dependency = new OwnerStockRequestDependency(request, owner.owner);
            var waiting = new OwnerWait(dependency, ResourceStockResponses.expectedResult(request), "STOCK_RESPONSE", level.getGameTime());
            traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (continuations.await(execution, waiting, () -> owner.state().filter(current -> !dependency.retainedBy(current.stock())).isPresent() || stock.state()
                    .filter(current -> ResourceStockResponses.ready(current, request, owner.refusedStock())).isPresent())) signalCurrent();
        }
        private void traceContinuation(FrontierV3ActivityContinuations.Observation observation, String phase) {
            var scope = traceScope;
            if (scope == null || !ActivityTrace.enabled(scope)) return;
            if (observation.condition().isEmpty()) {
                ActivityTrace.record(scope, observation.execution(), "owner-service", ActivityTrace.Kind.STATE, phase, "OWNER_SERVICE_QUEUED",
                        observation.execution().toString(), -1, -1, "REVIEW", Map.of("consumer", owner.owner.toString(),
                                "statusSource", "ACTUAL_CONTINUATION_QUEUE", "meaning", "SERVICE_NOT_WORK_OR_RESOURCE_AUTHORITY"));
                return;
            }
            var condition = observation.condition().orElseThrow();
            if (!(condition.dependency() instanceof OwnerStockRequestDependency result)) return;
            ActivityTrace.record(scope, observation.execution(), "owner-continuation", ActivityTrace.Kind.STATE, phase, condition.reason(), result.resultKey(),
                    phase.equals("ARMED") ? condition.sinceTick() : -1, -1, "REVIEW", Map.of("resultKey", result.resultKey(),
                            "sinceTick", condition.sinceTick(), "expectedResult", condition.expectedResult().name(),
                            "producer", result.request().target().toString(), "replyOwner", result.replyOwner().toString()));
        }
        private void retireTransfers(LogisticsOwnerState state) {
            sourcePins.entrySet().removeIf(entry -> {
                var request=entry.getValue();boolean done=stock.state().orElseThrow().accepted(request) || owner.refusedStock().equals(Optional.of(request))
                        || reply==null && state.stock().filter(request::equals).isEmpty();
                if(done)stock.completeSourceTransfer(request);return done;
            });
            pins.entrySet().removeIf(entry -> {
                var request = entry.getValue();
                boolean done = stock.state().orElseThrow().accepted(request) || owner.refusedStock().equals(Optional.of(request))
                        || reply == null && state.stock().filter(request::equals).isEmpty();
                if (done) stock.completeCold(request); return done;
            });
        }
        /** Resume admitted work through the existing completion allowance. A
         * borrowed stock slot parks other couriers without consuming their wake. */
        private void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            if (reply != null) return;
            var state = owner.state().orElse(null);
            var resources = stock.state().orElse(null);
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null);
            if (state == null || resources == null || economy == null || owner.failed() || stock.failed()) return;
            var request = state.stock().orElse(null);
            if (request == null) reviewedStockResponse = null;
            var stockExecution = Optional.<ActorExecutionId>empty();
            if (request != null) {
                if (!ResourceStockResponses.ready(resources, request, owner.refusedStock())) {
                    waitForStock(level, state, request);
                    var pending = resources.pending().get(owner.owner);
                    if (request instanceof ResourceStockChange.Prepared && pending != null && pending.request().equals(request)) {
                        if (budget.tryStart()) cargo.advance(level);
                        else signalCurrent();
                    }
                } else if (!request.equals(reviewedStockResponse)) {
                    stockExecution = Optional.of(LogisticsOwnerState.access(request).activity().execution());
                    continuations.signal(stockExecution.orElseThrow());
                }
            }
            var candidates = continuations.eligible(actor -> {
                var job = state.jobs().get(actor);
                return job == null ? null : job.admission().successor();
            }, stockExecution);
            if (request != null && stockExecution.isEmpty()) {
                var holder = LogisticsOwnerState.access(request).activity().execution().actorId();
                candidates = candidates.stream().filter(execution -> {
                    var job = state.jobs().get(execution.actorId());
                    return !execution.actorId().equals(holder)
                            && (job.phase() == LogisticsJob.Phase.CLEARING || job.phase() == LogisticsJob.Phase.RELEASING);
                }).toList();
            }
            if (owner.state().orElse(null) != state) { signalCurrent(); return; }
            if (candidates.isEmpty()) return;
            if (!budget.tryStart()) { signalCurrent(); return; }
            var execution = continuations.select(candidates);
            if (execution.isEmpty()) { signalCurrent(); return; }
            var job = state.jobs().get(execution.orElseThrow().actorId());
            nativeLevel = level; nativeEnvironment = environment;
            retireTransfers(state);
            reviewJob(level, environment, state, economy, job, true);
            if (reply == null && request == null && continuations.hasReady()) signalCurrent();
        }
        private void reviewJob(ServerLevel level, FrontierV3ResidentEnvironment environment, LogisticsOwnerState state,
                SettlementEconomyState economy, LogisticsJob job, boolean addressed) {
            var actor = job.actor();
            var person = residents.get(actor);
            if (person == null || person.failed()) return;
            // Capture before checking absence. A publication between that check
            // and defer must remain newer than the retained wait's baseline.
            var observed = observePublications(job);
            if (person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) {
                var versions = new OwnerVersionDependency(Map.of(person.authorityId(), observed.get(person.authorityId()),
                        person.bodyId(), observed.get(person.bodyId())));
                var waiting = new OwnerWait(versions, OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "RESIDENT_PUBLICATION_UNAVAILABLE", level.getGameTime());
                if (continuations.defer(job.admission().successor(), waiting, () -> versions.changed(this::publicationSequence))) signalCurrent();
                return;
            }
            continuations.consume(job.admission().successor(), "REVIEWING");
            state.stock().filter(request -> LogisticsOwnerState.access(request).activity().execution().equals(job.admission().successor())).ifPresent(request -> {
                var observedStock = stock.state().orElseThrow();
                var response = ResourceStockResponses.observe(observedStock, request, owner.refusedStock());
                if (!response.ready()) return;
                reviewedStockResponse = request;
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) {
                    String key = new OwnerOperationDependency(request.target(), request.operation()).resultKey();
                    ActivityTrace.record(scope, job.admission().successor(), "resource-result", ActivityTrace.Kind.STATE, "OBSERVED", response.name(), key,
                            level.getGameTime(), observedStock.revision(), "REVIEW", Map.of("resultKey", key, "consumer", owner.owner.toString()));
                }
            });
            var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
            navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, owner.owner,
                    new FrontierV3ResidentBodyActivities(() -> bindings), () -> wakeCourier(actor))).advance(level, environment);
            var hot = actuation(level, person, facts);
            var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(value -> new ResourceStockColdChange.Actor(body, value)) : Optional.<ResourceStockColdChange.Actor>empty();
            var arrival = Optional.<ActorStationArrival>empty(); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            if (job != null && hot.isPresent() && entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, job.target()))
                arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.target()));
            var transfer = Optional.<ActorItemTransferStep>empty(); var cold = Optional.<ResourceStockColdChange.Transfer>empty(); boolean unavailable = false; var receivingState = LogisticsReview.Receiving.READY;
            FrontierV3FollowingApproach.Readiness onwardReadiness = null, onwardRoute = null;
            Optional<SurfaceAnchor> onwardContact = Optional.empty();
            var receivingApproachWait = LogisticsReview.Receiving.APPROACH;
            var allocations = stock.state().orElseThrow().allocations();
            boolean withdrawn = job != null && job.economicUse().filter(use -> !allocations.retainsDelivery(use)).isPresent();
            if (job != null && (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TAKE)
                    && authority.permitsActuation(job.admission().successor())) {
                if (!withdrawn) {
                    var receivingApproach = receivingApproach(environment.geometry(), body.body().location().navigationProfile(), job, level.getGameTime());
                    var approach = receivingApproach.route();
                    receivingApproachWait = receivingApproach.waiting();
                    onwardRoute = approach.readiness();
                    if (approach.departure().isPresent()) owner.departures.put(actor, approach.departure().orElseThrow());
                    else owner.departures.remove(actor);
                    var currentDestination = job.cargo().destination();
                    onwardContact = approach.contact().filter(point -> !currentDestination.equals(point));
                }
                onwardReadiness = withdrawn ? FrontierV3FollowingApproach.Readiness.UNAVAILABLE : onwardRoute;
                if (job.phase() == LogisticsJob.Phase.TAKE) {
                    if (onwardReadiness == FrontierV3FollowingApproach.Readiness.WAITING)
                        receivingState = receivingApproachWait;
                    if (onwardReadiness == FrontierV3FollowingApproach.Readiness.REACHABLE
                            && job.cargo() instanceof LogisticsJob.Materials material) {
                        var capacity = receivingCapacity(material.trip().place(), level.getGameTime());
                        onwardReadiness = capacity.readiness();
                        if (onwardReadiness == FrontierV3FollowingApproach.Readiness.WAITING) receivingState = capacity.waiting();
                    }
                    if (!receivingState.pending() && onwardContact.isPresent()) receivingState = LogisticsReview.Receiving.CONTACT_ADOPTION;
                }
                // The materials owner can abandon before any withdrawal, or
                // send already gathered cargo through its existing fallback.
                unavailable = onwardReadiness == FrontierV3FollowingApproach.Readiness.UNAVAILABLE
                        && (job.phase() == LogisticsJob.Phase.TAKE || job.cargo() instanceof LogisticsJob.Materials);
            }
            var sourceAction=Optional.<ResourceStockSourceTransfer>empty();
            var receiving = Optional.<LogisticsJob.Cargo>empty();
            var exact = new FrontierV3OwnedEquipmentTransactions.Facts(Optional.empty(), Optional.empty()); var exactAction = Optional.<ExactEquipmentChange>empty();
            if (job != null && job.cargo() instanceof LogisticsJob.Materials material) {
                var declared = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
                var carried = stock.state().orElseThrow().resources().accounts().get(declared.sourceAccountId());
                if (navigation.get(actor).goalRejected() && (job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TO_DESTINATION)) {
                    cargo.rejectedContact(job.phase() == LogisticsJob.Phase.TO_SOURCE ? material.trip().take() : material.trip().place(), environment.geometry());
                    if (job.phase() == LogisticsJob.Phase.TO_SOURCE) rejectedSources.add(actor);
                    else rejectedReceivers.add(actor);
                }
                // Legitimate consumption survives restart; it must not depend
                // on a transient HOT rejection to refresh the receiving order.
                boolean changedPortion = carried != null && !carried.lotQuantities().equals(declared.lotQuantities());
                if (job.phase() == LogisticsJob.Phase.TO_SOURCE && (sharedWorkContact(material.trip().take()) || rejectedSources.contains(actor))) {
                    var endpoint = cargo.fixedContact(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), declared.sourceAccountId(), List.of(job.returnTo(), job.target()), true,
                            Optional.of(material.trip().place())), material.trip().take(), hot.isEmpty());
                    if (endpoint.isPresent()) {
                        var replacement = new LogisticsJob.Materials(material.trip().withTake(endpoint.orElseThrow()));
                        receiving = Optional.of(replacement);
                        if (material.equals(replacement)) rejectedSources.remove(actor);
                    } else if (!material.trip().gathered().isEmpty() && cargo.exhaustedFixedContact(material.trip().take())) {
                        unavailable = true;
                    }
                }
                if (!unavailable && onwardContact.isPresent()
                        && receiving.filter(replacement -> !replacement.equals(material)).isEmpty()) {
                    var place = material.trip().place().withStation(onwardContact.orElseThrow());
                    receiving = Optional.of(new LogisticsJob.Materials(material.trip().withPlace(place)));
                }
                if (job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE) {
                    var place = material.trip().place();
                    var fuelReception = StationFuelReceiving.Decision.ORDINARY;
                    if (place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port) {
                        var station = bindings.stations().get(port.spec().id());
                        if (station != null) fuelReception = station.state().map(value -> StationFuelReceiving.decide(value,
                                stock.state().orElseThrow().resources(), place, Optional.ofNullable(fuelRequirements.get(port.spec().id())),
                                bootstrap.ruleset().production(), level.getGameTime())).orElse(StationFuelReceiving.Decision.ORDINARY);
                    }
                    boolean receiverFull = withdrawn || fuelReception == StationFuelReceiving.Decision.SELECT_STORAGE || cargo.receiverFull(place, hot.isEmpty());
                    var contactJob = new FrontierV3OwnedCargo.Job(job.admission(), declared.sourceAccountId(), List.of(job.returnTo(), job.target()), true);
                    var advice = cargo.retainedContact(level, environment, contactJob, place, hot.isEmpty(),
                            rejectedReceivers.contains(actor) || sharedWorkContact(place), receiverFull,
                            !withdrawn && fuelReception == StationFuelReceiving.Decision.WAIT_FOR_CAPACITY);
                    receivingState = advice.capacityPending() ? LogisticsReview.Receiving.CAPACITY : LogisticsReview.Receiving.READY;
                    boolean alternate = withdrawn || place.equals(alternativeReceivers.get(actor));
                    if (!alternate) alternativeReceivers.remove(actor);
                    unavailable = receiverFull || receivingState.pending() || advice.receiverUnavailable() || alternate;
                    var endpoint = advice.refreshed();
                    if (job.phase() == LogisticsJob.Phase.TO_DESTINATION && !receivingState.pending()
                            && (alternate || advice.action() == CargoReceivingRules.Action.SELECT_RECEIVER)) {
                        if (place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation && !unavailable) {
                            endpoint = cargo.fixedContact(level, environment, contactJob, place, hot.isEmpty());
                            if (endpoint.isEmpty() && cargo.exhaustedFixedContact(place)) {
                                alternate = unavailable = true;
                                alternativeReceivers.put(actor, place);
                            }
                        } else alternate = true;
                        if (alternate) endpoint = cargo.destination(level, environment, contactJob, hot.isEmpty()).order();
                    }
                    if (endpoint.isPresent()) {
                        var replacement = new LogisticsJob.Materials(material.trip().withPlace(endpoint.orElseThrow()));
                        receiving = Optional.of(replacement);
                        // Preparing an offer is not its adoption. The owner may
                        // still be closing a stock release and ignore this input.
                        // Retry until its published job contains the replacement.
                        if (material.equals(replacement)) rejectedReceivers.remove(actor);
                    }
                }
                var access = state.stock().filter(value -> value instanceof ResourceStockChange.Borrow).map(ResourceStockChange.Borrow.class::cast)
                        .filter(value -> value.activity().execution().actorId().equals(actor) && stock.state().orElseThrow().accepted(value)).orElse(null);
                if (access != null && !unavailable && !receivingState.pending()
                        && (job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE && !changedPortion)) {
                    var order = job.interaction();
                    if (hot.isPresent() && arrival.isPresent()) {
                        transfer = cargo.step(level, order, hot.orElseThrow(), body.sequence()); unavailable = transfer.isEmpty();
                    } else if (coldActor.isPresent() && body.body().location().supportingSurface().equals(job.target())) {
                        var pinned = pins.get(actor);
                        if (pinned != null) cold = Optional.of(pinned);
                        else {
                            var resources = stock.state().orElseThrow(); var source = resources.sources().containers().get(order.containerEndpoint().containerId());
                            if (source != null && !source.permitsCold()) {
                                var preparation=cargo.sourceTransfer(level,access,order,coldActor.orElseThrow(),
                                        () -> owner.state().flatMap(current -> Optional.ofNullable(current.jobs().get(actor)))
                                            .filter(current -> (current.phase() == LogisticsJob.Phase.TAKE || current.phase() == LogisticsJob.Phase.PLACE)
                                                && current.admission().successor().equals(access.activity().execution()) && current.interaction().equals(order)).isPresent());
                                sourceAction=preparation.request(); unavailable=preparation.unavailable();
                                sourceAction.ifPresent(request -> {stock.prepareSourceTransfer(request);sourcePins.put(actor,request);});
                            }
                            if (source != null && source.permitsCold()) {
                                var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? FrontierV3ColdStorageCapacity.capture(bindings, stock, source, order.portion().itemKind()) : Optional.<ColdContainerCapacity>empty();
                                if (order.direction() == ActorContainerItemOrder.Direction.TAKE || capacity.isPresent()) {
                                    var request = new ResourceStockColdChange.Transfer(stock.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                            resources.operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, coldActor.orElseThrow(), order, source, capacity);
                                    stock.prepareCold(request); pins.put(actor, request); cold = Optional.of(request);
                                } else unavailable = true;
                            } else if (source == null) unavailable = true;
                        }
                    }
                    if (unavailable && job.phase() == LogisticsJob.Phase.PLACE) { rejectedReceivers.add(actor); cargo.rejected(order, level.getGameTime(), bootstrap.ruleset()); }
                }
            } else if (job != null && job.cargo() instanceof LogisticsJob.Equipment item) {
                exact = equipment.advance(level, item.item(), item.pending());
                var grant = authority.current().filter(value -> value.execution().equals(job.admission().successor())).orElse(null);
                if (job.phase() == LogisticsJob.Phase.TO_DESTINATION && navigation.get(actor).goalRejected())
                    rejectExactReceiver(level, job.actor(), item.receiving().containerId());
                if (grant != null && exact.item().isPresent() && job.phase() == LogisticsJob.Phase.TO_DESTINATION) {
                    var rejected = exactRejected.get(actor);
                    if (rejected != null) rejected.entrySet().removeIf(entry -> entry.getValue() <= level.getGameTime());
                    var excluded = rejected == null ? Set.<SubjectId>of() : Set.copyOf(rejected.keySet());
                    var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, stock, exact.item().orElseThrow(), item.receiving(), hot.isPresent());
                    if (!excluded.contains(item.receiving().containerId()) && available.equals(Optional.of(true))) {
                        // The published job has adopted a usable receiver. A
                        // proposed endpoint alone cannot release this wait.
                        exactRejected.remove(actor);
                        var prior = exactReceiving.remove(actor); if (prior != null) prior.clear();
                    } else {
                        receivingState = LogisticsReview.Receiving.EQUIPMENT_RECEIVER;
                        if (rejected != null || available.equals(Optional.of(false))) {
                            var endpoint = exactReceiving.computeIfAbsent(actor, ignored -> new FrontierV3OwnedEquipmentReceiving(() -> wakeCourier(actor)))
                                    .advanceAvailable(level, environment, bindings, stock, grant, authority.profile().orElseThrow(), facts,
                                            exact.item().orElseThrow(), hot.isPresent(), excluded, level.getGameTime());
                            if (endpoint.isPresent()) receiving = Optional.of(new LogisticsJob.Equipment(item.item(), item.pickup(), endpoint.orElseThrow(), item.reservation(), item.pending()));
                        }
                    }
                }
                if (grant != null && exact.item().isPresent() && item.reservation().isPresent() && item.pending().isEmpty()
                        && !unavailable && !receivingState.pending() && (job.phase() == LogisticsJob.Phase.TAKE || job.phase() == LogisticsJob.Phase.PLACE))
                    exactAction = FrontierV3OwnedEquipmentTransactions.prepare(level, bindings, stock, exact.item().orElseThrow(), item.reservation().orElseThrow(), grant,
                            job.phase() == LogisticsJob.Phase.TAKE ? item.pickup() : item.receiving(), job.phase() == LogisticsJob.Phase.TAKE, ServiceAccessDemand.Kind.COURIER,
                            hot, body, coldActor.map(ResourceStockColdChange.Actor::vacancy));
                if (grant != null && exact.item().isPresent() && item.pending().isEmpty() && job.phase() == LogisticsJob.Phase.PLACE
                        && (arrival.isPresent() || coldActor.isPresent() && body.body().location().supportingSurface().equals(job.target()))
                        && FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, stock, exact.item().orElseThrow(), item.receiving(), hot.isPresent()).equals(Optional.of(false))) {
                    rejectExactReceiver(level, actor, item.receiving().containerId());
                    unavailable = true;
                }
            }
            var publicClearance = Optional.<SurfaceAnchor>empty();
            var clearance = Optional.<LogisticsReview.Clearance>empty();
            boolean nativeBodyAbsent = entity == null && body.body().recovery().current().isEmpty();
            if (job != null && job.phase() == LogisticsJob.Phase.CLEARING) {
                var at = body.body().location().supportingSurface();
                var geometry = environment.geometry();
                if (ServiceClearanceRoutes.publicParkingPosition(geometry, body.body().location().navigationProfile(), at)) {
                    publicClearance = Optional.of(at);
                    if (hot.isPresent() && entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, at))
                        arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), at));
                } else if (body.travel().isEmpty() && authority.permitsActuation(job.admission().successor())
                        && state.stock().filter(request -> LogisticsOwnerState.access(request).activity().execution().actorId().equals(actor)).isEmpty()) {
                    var exit = parking.computeIfAbsent(actor, ignored -> new FrontierV3OwnedServiceParking());
                    var execution = job.admission().successor();
                    var previous = job.returnTo();
                    if (!exit.selected(execution, previous, geometry,
                            point -> ServiceClearanceRoutes.publicParkingPosition(geometry, facts.location().navigationProfile(), point))
                            || navigation.get(actor).goalRejected())
                        clearance = exit.select(environment, geometry, authority, facts, execution, previous,
                                () -> FrontierV3ResidentBodyActivities.courierPassages(bindings, geometry, job),
                                point -> ServiceClearanceRoutes.publicParkingPosition(geometry, facts.location().navigationProfile(), point),
                                () -> wakeCourier(actor)).map(point -> new LogisticsReview.Clearance(at, previous, point));
                }
            }
            var input = new LogisticsReview.Input(authority, body, stock.state().orElseThrow(), economy, hot, arrival, coldActor, cold, sourceAction, transfer,
                    owner.refusedStock(), Optional.empty(), receiving, exact.item(), exactAction, exact.rejected(), publicClearance, unavailable,
                    Optional.empty(), level.getGameTime(), receivingState, clearance, nativeBodyAbsent);
            if (continuations.dependency(job.admission().successor()).isPresent()) return;
            var traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (job != null && ActivityTrace.enabled(traceScope)) {
                var diagnostic = new TreeMap<String, Object>();
                diagnostic.put("receivingStatus", receivingState.name());
                var exit = parking.get(actor);
                if (exit != null) diagnostic.put("parking", exit.diagnostic());
                if (onwardReadiness != null) {
                    diagnostic.put("onward", onwardReadiness.name());
                    diagnostic.put("allocationWithdrawn", withdrawn);
                    diagnostic.put("onwardRoute", onwardRoute == null ? "NOT_CHECKED" : onwardRoute.name());
                    var receiver = switch (job.cargo()) {
                        case LogisticsJob.Materials material -> material.trip().place().containerEndpoint().containerId();
                        case LogisticsJob.Equipment item -> item.receiving().containerId();
                    };
                    diagnostic.put("receiver", receiver.value());
                    diagnostic.put("receivingContact", job.cargo().destination().toString());
                    onwardContact.ifPresent(point -> diagnostic.put("confirmedReceivingContact", point.toString()));
                    var receivingSource = stock.state().orElseThrow().sources().containers().get(receiver);
                    diagnostic.put("receivingSource", receivingSource == null ? "UNPUBLISHED" : receivingSource.phase().name());
                }
                diagnostic.put("addressed", addressed);
                diagnostic.put("publicClearance", publicClearance.map(Object::toString).orElse(""));
                diagnostic.put("actuation", hot.isPresent()); diagnostic.put("physicalArrival", arrival.isPresent());
                diagnostic.put("arrivalMatches", arrival.filter(value -> value.matches(body, authority, job.target())).isPresent());
                diagnostic.put("bodyAtTarget", body.body().location().supportingSurface().equals(job.target()));
                diagnostic.put("bodyTravel", body.travel().isPresent()); diagnostic.put("bodySequence", body.sequence());
                diagnostic.put("bodyBindingPhase", Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor)))
                        .map(value -> value.phase().name()).orElse("ABSENT"));
                diagnostic.put("authorityCurrent", authority.current().map(value -> value.execution().toString()).orElse(""));
                diagnostic.put("jobExecution", job.admission().successor().toString());
                diagnostic.put("transfer", transfer.isPresent()); diagnostic.put("unavailable", unavailable);
                diagnostic.put("receiving", receiving.isPresent()); diagnostic.put("rejectedStock", owner.refusedStock().isPresent());
                diagnostic.put("stockUse", state.stock().map(value -> value.getClass().getSimpleName()).orElse(""));
                diagnostic.put("stockUseRejected", state.stock().isPresent() && state.stock().equals(owner.refusedStock()));
                var loan = stock.state().orElseThrow().access().get(owner.owner);
                diagnostic.put("borrowExecution", loan == null ? "" : loan.activity().execution().toString());
                diagnostic.put("borrowPermitted", loan != null && authority.permitsActuation(loan.activity().execution()));
                ActivityTrace.record(traceScope, job.admission().successor(), "logistics-review", ActivityTrace.Kind.DECISION,
                        job.phase().name(), "ACTUAL_REVIEW_INPUT", job.id().value(), level.getGameTime(), state.revision(), hot.isPresent() ? "HOT" : "COLD", diagnostic);
            }
            submitReview(state, input, observed);
        }
        private void rejectExactReceiver(ServerLevel level, SubjectId actor, SubjectId receiver) {
            exactRejected.computeIfAbsent(actor, ignored -> new HashMap<>()).put(receiver,
                    level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()));
        }
        private record ReceivingCapacity(FrontierV3FollowingApproach.Readiness readiness, LogisticsReview.Receiving waiting) { }
        private ReceivingCapacity receivingCapacity(ActorContainerItemOrder place, long tick) {
            var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
            var receiver = (ResourceCustody.Container) portion.destinationCustody();
            var read = stock.state().orElseThrow();
            var source = read.sources().containers().get(receiver.containerId());
            if (source == null || source.phase() == ResourceStockSource.Phase.CONFLICT)
                return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.UNAVAILABLE, LogisticsReview.Receiving.READY);
            if (source.phase() == ResourceStockSource.Phase.HOT)
                return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.REACHABLE, LogisticsReview.Receiving.READY);
            if (!source.permitsCold()) return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.SOURCE_PUBLICATION);
            var capacity = FrontierV3ColdStorageCapacity.capture(bindings, stock, source, portion.itemKind());
            if (capacity.isEmpty()) return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.SOURCE_PUBLICATION);
            if (capacity.orElseThrow().remaining(read.resources(), receiver, portion.itemKind()) >= portion.quantity())
                return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.REACHABLE, LogisticsReview.Receiving.READY);
            if (place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port) {
                var station = bindings.stations().get(port.spec().id());
                if (station != null && station.state().map(value -> StationFuelReceiving.decide(value, read.resources(), place,
                        Optional.ofNullable(fuelRequirements.get(port.spec().id())), bootstrap.ruleset().production(), tick))
                        .filter(value -> value == StationFuelReceiving.Decision.WAIT_FOR_CAPACITY).isPresent())
                    return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.CAPACITY);
            }
            return new ReceivingCapacity(FrontierV3FollowingApproach.Readiness.UNAVAILABLE, LogisticsReview.Receiving.READY);
        }
        private record ReceivingApproach(FrontierV3FollowingApproach.Result route, LogisticsReview.Receiving waiting) { }
        private ReceivingApproach receivingApproach(FrontierWorldState geometry,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile, LogisticsJob job, long tick) {
            var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
            var read = stock.state().orElseThrow();
            SubjectId receiver;
            var contacts = List.of(job.cargo().destination());
            if (job.cargo() instanceof LogisticsJob.Equipment item) {
                receiver = item.receiving().containerId();
                passages.addAll(ShipmentEndpointComposition.passages(geometry, item.pickup()));
                passages.addAll(ShipmentEndpointComposition.passages(geometry, item.receiving()));
            } else {
                var trip = ((LogisticsJob.Materials) job.cargo()).trip();
                var endpoint = trip.place().containerEndpoint();
                receiver = endpoint.containerId();
                var receiverSource = stock.sources.get(receiver);
                if (endpoint instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
                    contacts = ProductionInteractionStations.potential(station.spec(), profile);
                else if (receiverSource != null && receiverSource.container().storage().isPresent())
                    contacts = StorageInteractionStations.potential(receiverSource.surface().position(),
                            receiverSource.container().storage().orElseThrow().endpoint().station());
                if (contacts.isEmpty()) contacts = List.of(job.cargo().destination());
                for (var order : List.of(trip.take(), trip.place())) {
                    if (order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
                        passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, owner.owner.subject(), station.spec().workerStation()));
                    else {
                        var source = stock.sources.get(order.containerEndpoint().containerId());
                        if (source != null) source.container().storage().ifPresent(storage ->
                                passages.addAll(ShipmentEndpointComposition.passages(geometry, storage.endpoint())));
                    }
                }
            }
            var declared = read.sources().containers().get(receiver);
            if (declared == null)
                return new ReceivingApproach(stock.sources.containsKey(receiver) ? FrontierV3FollowingApproach.Result.WAITING : FrontierV3FollowingApproach.Result.UNAVAILABLE,
                        LogisticsReview.Receiving.SOURCE_PUBLICATION);
            if (declared.phase() == ResourceStockSource.Phase.CONFLICT)
                return new ReceivingApproach(FrontierV3FollowingApproach.Result.UNAVAILABLE, LogisticsReview.Receiving.READY);
            return new ReceivingApproach(onward.computeIfAbsent(job.actor(), ignored -> new FrontierV3FollowingApproach()).advance(job.admission().successor(),
                    new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()),
                    job.cargo().source(), contacts, profile, geometry, job.phase() == LogisticsJob.Phase.TAKE, tick,
                    () -> FrontierV3FollowingApproach.knowledge(geometry, passages, profile),
                    () -> {
                        var current = currentJob(job.actor());
                        if (current != null && current.admission().successor().equals(job.admission().successor())) wakeCourier(job.actor());
                    }), LogisticsReview.Receiving.APPROACH);
        }
        private void submitReview(LogisticsOwnerState state, LogisticsReview.Input input) { submitReview(state, input, Map.of()); }
        private void submitReview(LogisticsOwnerState state, LogisticsReview.Input input, Map<CanonicalOwnerId, Long> observed) {
            if (reply != null) throw new IllegalStateException("overlapping logistics reviews");
            replyBasis = state; replyStock = input.resources(); replyPublications = observed;
            var existing = state.jobs().get(input.authority().owner().subject());
            replyExecution = existing == null ? input.offer().map(job -> job.admission().successor()).orElse(null) : existing.admission().successor();
            reply = FrontierV3RetainedOwnerAsk.<PersistentLogistics.Command, PersistentLogistics.ReviewReceipt>ask(owner.actor,
                    answer -> new PersistentLogistics.Review(state.revision(), input, answer), system,
                    owner::failed, error -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_LOGISTICS_REPLY_WAIT owner={} result=UNKNOWN retaining=true", owner.owner), Duration.ofSeconds(3));
            reply.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(owner.owner); ready.run(); });
        }
        private void adoptDemands(ServerLevel level) {
            if (demands == null || !demands.isDone()) return;
            var result = demandContinuation.read(demands);
            if (result instanceof FrontierV3PreparationContinuation.Result.Failed<DemandPreparation> failed) {
                demandFailure = failed.failure(); failedDemandBasis = preparingDemandBasis;
                demandContinuation.consume(demands); demands = null;
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "logistics-demand", ActivityTrace.Kind.EVENT,
                        demandFailure.state(), "CALCULATION_NOT_A_DEMAND_LIST", owner.owner.subject().value(), level.getGameTime(),
                        owner.state().orElseThrow().revision(), "ADVISORY", Map.of("resultKey",
                                ((OwnerCalculationDependency) demandFailure.condition().dependency()).resultKey(),
                                "capturedAllocationSequence", preparingDemandBasis.allocation(), "failure", demandFailure.description()));
                // A failed preparation is not an empty demand list. Existing
                // jobs and the last published requests retain their own checks.
                return;
            }
            var selected = ((FrontierV3PreparationContinuation.Result.Completed<DemandPreparation>) result).value();
            var attempt = demandContinuation.consume(demands); FrontierV3DelayTrace.observed(demands);
            demands = null; preparingDemandBasis = null;
            long tick = level.getGameTime();
            boolean changed = !owner.demands.equals(selected.deliveries());
            traceDemandChanges(owner.demands, selected.deliveries(), tick);
            owner.demands = selected.deliveries();
            fuelRequirements = selected.fuel();
            buffers = selected.buffers();
            demandedBasis = selected.basis();
            nextDemands = tick + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval());
            if (changed) {
                bindings.staffingReady(owner.owner.subject());
            }
            // Recheck after the asynchronous handoff even when the old result
            // equals the published demands: its captured basis may be stale.
            ready.run();
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) {
                ActivityTrace.record(scope, null, "logistics-demand", ActivityTrace.Kind.DECISION,
                        "PUBLISHED", "", owner.owner.subject().value(), tick, owner.state().orElseThrow().revision(), "ADVISORY",
                        Map.of("resultKey", attempt.resultKey(), "capturedAllocationSequence", selected.basis().allocation(),
                                "plannedAtTick", selected.plannedAtTick(), "publicationWaitMillis",
                                Math.max(0L, (System.nanoTime() - selected.completedAtNanos()) / 1_000_000),
                                "requests", selected.deliveries().size(), "changed", changed, "trigger", selected.trigger()));
                // One bounded row per actual output connects the calculation
                // result to request identities; a count alone cannot explain a trip.
                for (var need : selected.deliveries()) ActivityTrace.record(scope, null, "logistics-demand", ActivityTrace.Kind.STATE,
                        "REQUEST", "PUBLISHED_RESULT", need.id().value(), tick, owner.state().orElseThrow().revision(), "ADVISORY",
                        Map.of("resultKey", attempt.resultKey(), "capturedAllocationSequence", selected.basis().allocation(),
                                "requesterKind", need.requester().kind().name(), "requester", need.requester().subject().value(),
                                "request", need.id().value(), "intentKey", need.obligation().map(value -> value.consumer().resultKey()).orElse(""),
                                "requiredQuantity", need.obligation().map(DeliveryObligation::quantity).orElse(0)));
            }
        }

        void updateDemands(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            if (demands != null) {
                adoptDemands(level);
                return;
            }
            var stations = bindings.homeStations(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList();
            var resources = stock.state().orElseThrow();
            var exportDemands = Optional.ofNullable(bindings.trades().get(owner.owner.subject())).map(value -> value.exportDemands).orElse(List.of());
            var basis = DemandBasis.read(resources, stations, exportDemands, level.getGameTime());
            if (demandFailure != null) {
                if (demandFailure.runtimeRestartRequired() || basis.equals(failedDemandBasis)) return;
                demandFailure = null; failedDemandBasis = null;
            }
            boolean basisChanged = !basis.equals(demandedBasis);
            if (!basisChanged && level.getGameTime() < nextDemands) return;
            var trigger = basisChanged ? "EXECUTABLE_INPUT_CHANGED" : "REVIEW_DEADLINE";
            var stores = stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
            var household = Optional.ofNullable(bindings.activities().get(owner.owner.subject())).flatMap(value -> value.state());
            var economy = Optional.ofNullable(bindings.economies().get(owner.owner.subject())).flatMap(value -> value.state()).flatMap(SettlementEconomyState::production);
            var fields = Optional.ofNullable(bindings.cultivations().get(owner.owner.subject())).flatMap(value -> value.state())
                    .map(CultivationOwnerState::fields).map(value -> value.descriptors(bootstrap)).orElse(Map.of());
            var items = bindings.homeEquipment(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList();
            long tick = level.getGameTime();
            var previousDemands = List.copyOf(owner.demands);
            var courierManifests = owner.state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of());
            var speeds = new HashMap<SubjectId, Integer>();
            var living = people.stream().map(residents::get).flatMap(person -> person.authorityView().stream()).map(PersistentResidentAuthority.Projection::state)
                    .filter(ResidentAuthorityState::alive).map(value -> value.profile().orElseThrow()).toList();
            stations.forEach(station -> station.supply().ifPresent(order -> {
                int speed = StationSupplyPlanning.provisioningSpeed(bootstrap.ruleset(), bootstrap.ruleset().production().require(order.recipe()), living);
                if (speed > 0) speeds.put(station.station().id(), speed);
            }));
            stations.stream().filter(station -> station.supply().isEmpty()).forEach(station -> station.worker().ifPresent(worker -> {
                var authority = residents.get(worker.execution().actorId()).authorityView().orElseThrow().state(); var recipe = bootstrap.ruleset().production().require(station.machine().operation().orElseThrow().recipeId());
                speeds.put(station.station().id(), ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), bootstrap.ruleset().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE),
                        bootstrap.ruleset().workCatalog()));
            }));
            environment.<DemandPreparation>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()), ScheduledExecutionUrgency.ORDINARY, () -> {
                var result = new ArrayList<CargoDeliveryNeed>();
                result.addAll(exportDemands);
                var staging = ConsumptionStagingNeeds.read(bootstrap, resources, stores);
                result.addAll(staging);
                var heat = new HashMap<SubjectId, StationFuelReceiving.Requirement>();
                var food = household.map(value -> HouseholdFoodDemand.calculate(bootstrap.ruleset(), living, value, resources, tick));
                for (var station : stations) {
                    var facility = FrontierWorldStateSupport.settlement(bootstrap, station.home()).structures().stream().filter(value -> value.id().equals(station.station().facilityId())).findFirst().orElseThrow();
                    int speed = speeds.getOrDefault(station.station().id(), 1000);
                    long fuelFloor = food.map(value -> HouseholdFuelDemand.nextLoadBurnTicks(bootstrap.ruleset(), value, resources, stations, station, stores, speed)).orElse(0L);
                    var order = station.supply().orElse(null);
                    var recipe = order != null ? bootstrap.ruleset().production().require(order.recipe()) : station.machine().operation()
                            .filter(operation -> !operation.transformed()).map(operation -> bootstrap.ruleset().production().require(operation.recipeId())).orElse(null);
                    long required = recipe == null ? 0 : ProductionFuelPolicy.requiredBurnTicks(bootstrap.ruleset().workCatalog(), recipe,
                            station.machine(), order == null ? 1 : order.batches(), speed, tick, 0);
                    heat.put(station.station().id(), new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(station), required));
                    int nextBatches = food.map(value -> HouseholdFoodBuffer.nextBatches(bootstrap.ruleset(), value, resources, stations, station, stores)).orElse(0);
                    var nextInput = nextBatches == 0 ? Map.<String, Integer>of() : Map.of("minecraft:wheat", Math.multiplyExact(nextBatches,
                            bootstrap.ruleset().production().require(BakeryRecipes.BREAD).inputUnitsPerBatch()));
                    result.addAll(StationDeliveryNeeds.read(bootstrap.ruleset(), station, resources, stores, items,
                            SettlementWorkshopServicePort.forWorkplace(facility, station.station().workplaceId()).exteriorApproach(), speed, tick, fuelFloor, nextInput, previousDemands, courierManifests));
                }
                var localBuffers = fieldContacts.getPublished(List.of(fields, stock.sources), () -> {
                    var bufferIds = new HashSet<>(LocalBufferDeliveries.fieldContacts(fields.values(), stores));
                    bufferIds.addAll(AuthoredStoragePlan.cropBuffers(bootstrap));
                    return Set.copyOf(bufferIds);
                });
                if (food.isPresent() && economy.isPresent()) {
                    var crops = new TreeMap<String, Long>();
                    OwnedCropDemand.deliveryBatches(bootstrap.ruleset(), economy.orElseThrow(), food.orElseThrow())
                            .forEach((crop, batch) -> crops.put(crop.resourceKind(), (long) batch.buffer()));
                    result.addAll(LocalBufferDeliveries.read(owner.owner, resources, stores, localBuffers, items, courierManifests, result, crops));
                }
                return Optional.of(new DemandPreparation(ConsumptionStagingNeeds.coordinateCollections(result, staging, courierManifests,
                        resources.allocations()), heat, localBuffers, basis, trigger, tick, System.nanoTime()));
            }).ifPresent(future -> {
                demands = future; preparingDemandBasis = basis; preparingDemandTick = tick;
                demandContinuation.submitted(future, "DELIVERY_DEMANDS", tick, this::signalCurrent);
            });
        }
        private Optional<DemandPreparationState> demandPreparation() {
            if (demandFailure != null) return Optional.of(new DemandPreparationState(failedDemandBasis.allocation(), preparingDemandTick,
                    demandFailure.state(), Optional.of(demandFailure.condition()), demandFailure.description()));
            var active = demandContinuation.observation();
            return active.map(value -> new DemandPreparationState(preparingDemandBasis.allocation(), preparingDemandTick,
                    value.state(), Optional.of(value.condition()), ""));
        }
        private void traceDemandChanges(List<CargoDeliveryNeed> before, List<CargoDeliveryNeed> after, long tick) {
            if (!FrontierV3DelayTrace.pointsEnabled()) return;
            var previous = before.stream().map(FrontierV3OwnedLogisticsPlanning.RequestOrder::of).collect(java.util.stream.Collectors.toSet());
            var current = after.stream().map(FrontierV3OwnedLogisticsPlanning.RequestOrder::of).collect(java.util.stream.Collectors.toSet());
            var revision = owner.state().orElseThrow().revision();
            current.stream().filter(request -> !previous.contains(request)).sorted()
                    .forEach(request -> traceDemand(request, tick, revision, "AVAILABLE"));
            previous.stream().filter(request -> !current.contains(request)).sorted()
                    .forEach(request -> traceDemand(request, tick, revision, "WITHDRAWN"));
        }
        private void traceDemand(FrontierV3OwnedLogisticsPlanning.RequestOrder request, long tick, long revision, String phase) {
            try (var scope = FrontierV3DelayTrace.operation(request.requester(), request.id(), tick, revision)) {
                var executionOwner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject());
                FrontierV3DelayTrace.task("DELIVERY_REQUEST", owner.owner.world().value(), executionOwner).mark(phase);
            }
        }
        void trace(ServerLevel level, LogisticsOwnerState state) {
            if (traced == state) return;
            if (FrontierV3DelayTrace.pointsEnabled()) for (var job : state.jobs().values()) {
                var previous = traced == null ? null : traced.jobs().get(job.actor());
                if (previous == null || !previous.id().equals(job.id()) || previous.phase() != job.phase())
                    traceJob(state, job, level.getGameTime(), job.phase().name(), 0);
            }
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) for (var job : state.jobs().values()) ActivityTrace.record(scope, job.admission().successor(), "logistics", ActivityTrace.Kind.STATE,
                    job.phase().name(), "", job.request().value(), level.getGameTime(), state.revision(), "OWNER_CURSOR", Map.of("requester", job.requester().subject().value(), "cargo", job.cargo() instanceof
                            LogisticsJob.Materials ? "MATERIAL" : "EQUIPMENT", "target", job.target().toString(), "stockPending", state.stock().isPresent(),
                            "intentKey", job.obligation().map(value -> value.consumer().resultKey()).orElse("")));
            traced = state;
        }
    }
    static Optional<LogisticsJob> confirmedMaterialPlacement(LogisticsOwnerState before, LogisticsOwnerState after, ResourceStockState stock) {
        var use = before.stock().orElse(null);
        boolean applied = use instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)
                || use instanceof ResourceStockChange.Prepared prepared && Optional.ofNullable(stock.closed().get(before.owner()))
                    .filter(value -> value.observed().request().equals(prepared) && value.observed().outcome() == ResourceStockChange.Outcome.APPLIED).isPresent();
        if (!applied) return Optional.empty();
        var actor = LogisticsOwnerState.access(use).activity().execution().actorId();
        var job = before.jobs().get(actor);
        var next = after.jobs().get(actor);
        return Optional.ofNullable(job).filter(prior -> prior.phase() == LogisticsJob.Phase.PLACE
                && prior.cargo() instanceof LogisticsJob.Materials && next != null
                && next.id().equals(prior.id()) && next.phase() == LogisticsJob.Phase.CLEARING);
    }
    private static void tracePlacement(LogisticsOwnerState before, LogisticsOwnerState after, ResourceStockState stock, long tick) {
        if (!FrontierV3DelayTrace.pointsEnabled()) return;
        confirmedMaterialPlacement(before, after, stock).ifPresent(job -> {
            var trip = ((LogisticsJob.Materials) job.cargo()).trip();
            var portion = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
            traceJob(after, job, tick, "PLACEMENT_CONFIRMED", portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        });
    }
    private static void traceJob(LogisticsOwnerState state, LogisticsJob job, long tick, String phase, int quantity) {
        try (var scope = FrontierV3DelayTrace.operation(job.requester(), job.request(), tick, state.revision())) {
            var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, state.owner().subject());
            FrontierV3DelayTrace.task("DELIVERY_JOB", state.owner().world().value(), owner).mark(phase, job.id().value(), quantity);
        }
    }
    private static boolean sharedWorkContact(ActorContainerItemOrder order) {
        return order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                && station.spec().workerStation().equals(order.station());
    }
    private Optional<ActorActuationId> actuation(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle person, ActorActuationFacts facts) {
        var binding = facts.body().orElse(null); var execution = facts.execution().orElse(null);
        if (binding == null || execution == null || !facts.executionAdmitted()) return Optional.empty();
        var id = new ActorActuationId(new ActorBodyId(person.declaration().id(), binding.authorityEpoch()), execution);
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), person.declaration().id()));
        return entity instanceof Villager resident && FrontierV3ActorActuation.current(facts, id, resident) ? Optional.of(id) : Optional.empty();
    }
}

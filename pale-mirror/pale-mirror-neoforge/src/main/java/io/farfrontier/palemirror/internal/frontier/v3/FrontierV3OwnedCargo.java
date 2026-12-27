package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.AuthoredStoragePlan;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.CargoReceivingRules;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;

/** A work owner supplies its exact cargo visit and admission predicate. Receiving
 * selection and the shared resource executor do not interpret that domain's jobs. */
final class FrontierV3OwnedCargo {
    private final FrontierV3SecurityOwners.Bindings bindings;
    record Job(ResidentAuthorityChange.Acquire admission, SubjectId cargoAccount, List<SurfaceAnchor> retainedStations,
               boolean nativeSourceExecution, Optional<ActorContainerItemOrder> onward, boolean geographicTravel) {
        Job(ResidentAuthorityChange.Acquire admission, SubjectId cargoAccount, List<SurfaceAnchor> retainedStations) {
            this(admission, cargoAccount, retainedStations, false);
        }
        Job(ResidentAuthorityChange.Acquire admission, SubjectId cargoAccount, List<SurfaceAnchor> retainedStations, boolean nativeSourceExecution) {
            this(admission, cargoAccount, retainedStations, nativeSourceExecution, Optional.empty());
        }
        Job(ResidentAuthorityChange.Acquire admission, SubjectId cargoAccount, List<SurfaceAnchor> retainedStations,
                boolean nativeSourceExecution, Optional<ActorContainerItemOrder> onward) {
            this(admission, cargoAccount, retainedStations, nativeSourceExecution, onward, false);
        }
        Job withGeographicTravel() { return new Job(admission, cargoAccount, retainedStations, nativeSourceExecution, onward, true); }
        Job {
            Objects.requireNonNull(admission); Objects.requireNonNull(cargoAccount); Objects.requireNonNull(onward);
            retainedStations = List.copyOf(retainedStations);
        }
        SubjectId id() { return admission.successor().activityOwnerId(); }
        SubjectId actor() { return admission.successor().actorId(); }
    }
    private record Destination(SubjectId container, SurfaceAnchor approach) { }
    enum ReceivingState { PENDING, READY, EXHAUSTED }
    record Receiving(ReceivingState state, Optional<ActorContainerItemOrder> order, String reason) { }
    private record AnticipatedCargo(String kind, SurfaceAnchor departure) { }

    private static final class Plan {
        volatile FrontierWorldState geometry, latestGeometry;
        final Job job;
        final AnticipatedCargo anticipated;
        final SurfaceAnchor origin;
        final String kind;
        final boolean cold;
        final ActorActuationFacts facts;
        final Optional<ResidentProfile> profile;
        final Set<SurfaceAnchor> excludedContacts;
        final List<ResourceStockGenesis.Source> stores;
        /** The yard that keeps these goods is asked first. The other stores follow only when nobody can walk to it. */
        private List<ResourceStockGenesis.Source> asked;
        final Optional<ActorContainerItemOrder> fixedTemplate;
        KnownPedestrianRouteKnowledge knowledge;
        PedestrianAlternativeRoutes<ResourceStockGenesis.Source> approaches;
        final Set<SurfaceAnchor> disconnectedPickups = new HashSet<>();
        PedestrianRouteCandidates.Selected<ResourceStockGenesis.Source> pickup;
        final Optional<FrontierV3GeographicTravel> geography;
        final FrontierV3GeographicTravel.Read geographicRead;
        FrontierV3GeographicTravel.Waiting forecastWait;
        Map<String, Object> departureObservation = Map.of();
        Plan(FrontierWorldState geometry, Job job, AnticipatedCargo anticipated, String kind, ActorActuationFacts facts, Optional<ResidentProfile> profile,
                List<ResourceStockGenesis.Source> stores, boolean cold, Set<SurfaceAnchor> excludedContacts, Optional<ActorContainerItemOrder> fixedTemplate,
                Optional<FrontierV3GeographicTravel> geography) {
            this.cold = cold; this.geometry = geometry; latestGeometry = geometry;
            this.job = job; this.anticipated = anticipated; this.kind = kind; this.facts = facts; this.profile = profile;
            origin = anticipated == null ? facts.location().supportingSurface() : anticipated.departure();
            this.stores = stores; asked = fixedTemplate.isPresent() ? stores : stores.stream().filter(value -> AuthoredStoragePlan.fieldYard(value.container())).toList();
            if (asked.isEmpty()) asked = stores;
            this.excludedContacts = Set.copyOf(excludedContacts);
            this.fixedTemplate = fixedTemplate; this.geography = job.geographicTravel() ? geography : Optional.empty();
            geographicRead = new FrontierV3GeographicTravel.Read(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, job.admission().operation().producer().subject()));
        }
        private PedestrianRouteRequest routeRequest(SurfaceAnchor from, List<SurfaceAnchor> targets) {
            return cold && !job.geographicTravel()
                    ? knowledge.localPlaceRequest(job.admission().operation().producer().subject(), from, targets, PedestrianRouteExtent.ACTIVITY_SEGMENT)
                    : knowledge.routeToAnyRequest(from, targets, PedestrianRouteExtent.ACTIVITY_SEGMENT);
        }
        private Optional<SurfaceAnchor> propose(SurfaceAnchor start, List<SurfaceAnchor> targets) {
            if (geography.isEmpty() || FrontierV3GeographicTravel.localContacts(start, targets)) return Optional.empty();
            try { return Optional.of(geography.orElseThrow().estimate(FrontierV3GeographicTravel.point(start), targets, geographicRead).destination()); }
            catch (FrontierV3GeographicTravel.Waiting wait) {
                forecastWait = wait;
                throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "WAITING_GEOGRAPHIC_RECEIVER");
            } catch (FrontierV3GeographicTravel.Unavailable failure) {
                throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, failure.getMessage());
            }
        }
        Optional<Optional<Destination>> advance() {
            forecastWait = null;
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null;
                pickup = null;
                disconnectedPickups.clear();
                if (approaches != null) approaches.refreshDescriptions();
            }
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, job.admission().operation().producer().subject(), origin));
                // The activity supplies its retained semantic scope. An actual
                // intermediate stair contact need not itself be an authored
                // station/floor marker from which membership can be rediscovered.
                job.retainedStations().forEach(station -> passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry,
                        job.admission().operation().producer().subject(), station)));
                stores.forEach(value -> {
                    value.container().storage().ifPresent(storage -> passages.addAll(ShipmentEndpointComposition.passages(geometry, storage.endpoint())));
                    value.container().productionStation().ifPresent(station -> passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry,
                            job.admission().operation().producer().subject(), station.workerStation())));
                });
                job.onward().ifPresent(order -> {
                    var receiver = geometry.inventory().containers().get(order.containerEndpoint().containerId());
                    if (receiver != null) receiver.storage().ifPresent(storage ->
                            passages.addAll(ShipmentEndpointComposition.passages(geometry, storage.endpoint())));
                    if (order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
                        passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, job.admission().operation().producer().subject(),
                                station.spec().workerStation()));
                });
                knowledge = profile.map(value -> PedestrianLocalDeparture.forOwnedResident(geometry, value, facts, passages))
                        .orElseGet(() -> PedestrianLocalDeparture.departure(geometry, facts.location().supportingSurface(), passages).forOwnedActor(facts));
            }
            if (approaches == null) approaches = PedestrianAlternativeRoutes.sharedSearch(asked, selected -> fixedTemplate.filter(order -> order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation)
                    .map(order -> ProductionInteractionStations.potential(((ActorContainerItemOrder.ContainerEndpoint.FungibleStation) order.containerEndpoint()).spec(), facts.location().navigationProfile()))
                    .orElseGet(() -> StorageInteractionStations.potential(selected.surface().position(), selected.container().storage().orElseThrow().endpoint().station())), 8,
                    point -> geography.isPresent() && !FrontierV3GeographicTravel.localContacts(origin, List.of(point)) ? 1 : 0);
            if (pickup == null) {
                Optional<Optional<PedestrianRouteCandidates.Selected<ResourceStockGenesis.Source>>> selectedContact;
                try {
                    selectedContact = approaches.advance((origin, points) -> routeRequest(origin, points),
                            origin,
                            point -> !excludedContacts.contains(point) && !disconnectedPickups.contains(point)
                                    && knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point),
                            PreparationSliceBudget.bounded(128), this::propose);
                } catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    if (forecastWait != null && wait.awaitable()) return Optional.empty();
                    throw wait;
                }
                if (selectedContact.isEmpty()) return Optional.empty();
                if (selectedContact.orElseThrow().isEmpty()) {
                    if (asked.size() == stores.size()) return Optional.of(Optional.empty());
                    asked = stores; approaches = null;
                    return Optional.empty();
                }
                pickup = selectedContact.orElseThrow().orElseThrow();
            }
            var selected = pickup.value();
            var point = pickup.proposedContact().orElseGet(() -> pickup.route().destination().orElseThrow());
            if (job.onward().isPresent()) {
                try { KnownPedestrianNavigation.approach(routeRequest(point, List.of(job.onward().orElseThrow().station()))); }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    if (!wait.awaitable()) {
                        disconnectedPickups.add(point);
                        pickup = null;
                        approaches.refreshDescriptions();
                        PedestrianRoutePlanning.retireCompletedReadPhase();
                    }
                    return Optional.empty();
                }
            }
            return Optional.of(Optional.of(new Destination(selected.container().id(), point)));
        }
    }
    private final CanonicalOwnerId owner;
    private final java.util.function.Supplier<Set<SubjectId>> activeActors;
    private final java.util.function.Predicate<ResourceStockChange.Prepared> admitted;
    private final FrontierV3SecurityOwners.ResourceHandle resource;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierV3OwnedResourceExecutor executor;
    private final Runnable ready;
    private final java.util.function.Consumer<ActorExecutionId> actorReady;
    private ServerLevel nativeLevel;
    static final class Choice {
        Plan plan;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Optional<Destination>>>> preparing;
        PedestrianPreparationWaitIndex.Key key;
        boolean waiting;
        FrontierV3GeographicTravel.Waiting forecastWait;
        private final java.util.concurrent.atomic.AtomicBoolean localWake = new java.util.concurrent.atomic.AtomicBoolean();
        void localReady() { localWake.set(true); }
        boolean waitsForForecast() {
            if (forecastWait == null) return false;
            boolean localReady = localWake.getAndSet(false);
            if (forecastWait.dependency.filter(future -> !future.isDone()).isPresent() && !localReady) return true;
            forecastWait = null; waiting = false; return false;
        }
        Optional<Destination> selected = Optional.empty();
        CargoReceivingRules receivingRules;
        ActorExecutionId receivingVisit;
        Map<String, Object> lastSearch = Map.of();
        long nextPlan;
        ActorContainerItemOrder exhaustedFixedContact;
        boolean exhausted;
        ResourceStockState exhaustedStock;
        long unavailableUntil = Long.MAX_VALUE;
        boolean preparationReady() {
            return selected.isPresent() || preparing != null && preparing.isDone()
                    || waiting && key != null && FrontierV3ResidentNavigation.nativeReady(key)
                    || forecastWait != null && (localWake.get() || forecastWait.dependency.map(CompletableFuture::isDone).orElse(true));
        }
    }
    private final Map<SubjectId, Choice> choices = new HashMap<>();
    private final Map<SubjectId, Long> unavailable = new HashMap<>();
    private final Map<SurfaceAnchor, FrontierWorldState> unavailableContacts = new HashMap<>();
    /** A household already owns its resource executor. Reuse the exact
     * receiving preparation without opening another native operation channel. */
    FrontierV3OwnedCargo(CanonicalOwnerId owner, java.util.function.Supplier<Set<SubjectId>> activeActors,
            FrontierV3SecurityOwners.ResourceHandle resource, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, Runnable ready,
            java.util.function.Consumer<ActorExecutionId> actorReady) {
        this.owner = owner;
        this.activeActors = activeActors;
        this.admitted = ignored -> false;
        this.resource = resource;
        this.bindings = bindings;
        this.residents = residents;
        this.ready = ready;
        this.actorReady = Objects.requireNonNull(actorReady);
        this.executor = null;
    }

    FrontierV3OwnedCargo(CanonicalOwnerId owner, java.util.function.Supplier<Set<SubjectId>> activeActors, java.util.function.Predicate<ResourceStockChange.Prepared> admitted,
            FrontierV3SecurityOwners.ResourceHandle resource,
            FrontierV3SecurityOwners.Bindings bindings, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready, java.util.function.Consumer<ActorExecutionId> actorReady) {
        this.owner = owner; this.activeActors = activeActors; this.admitted = admitted; this.resource = resource; this.residents = residents; this.ready = ready; this.actorReady = Objects.requireNonNull(actorReady); this.bindings=bindings;
        executor = new FrontierV3OwnedResourceExecutor(resource.owner, owner, resource.actor, system, new FrontierV3OwnedResourceExecutor.Source() {
            public Optional<FrontierV3OwnedResourceExecutor.Access> current() {
                return resource.read().map(read -> {
                    var pending = read.state().pending().get(owner); var access = Optional.<FrontierV3OwnedResourceExecutor.ContainerAccess>empty();
                    if (pending != null && pending.request() instanceof ResourceStockChange.Transfer request && request.order() instanceof ActorContainerItemOrder order) {
                        var source = resource.sources.get(order.containerEndpoint().containerId()); var person = residents.get(order.actorId());
                        if (request.mobile().isPresent() && person != null) {
                            var mobile = request.mobile().orElseThrow(); var donor = residents.get(mobile.donor().execution().actorId());
                            if (donor != null) access = person.actuationFacts().flatMap(facts -> donor.actuationFacts()
                                    .map(carrier -> new FrontierV3OwnedResourceExecutor.MobileAccess(facts, carrier, mobile, admitted.test(request))));
                        } else if (source != null && person != null) access = person.actuationFacts().map(facts -> new FrontierV3OwnedResourceExecutor.NativeAccess(facts, source, admitted.test(request)));
                    }
                    return new FrontierV3OwnedResourceExecutor.Access(read, access);
                });
            }
            public boolean stillAdmitted(ResourceStockChange.Prepared request) {
                var person = residents.get(request.actorId());
                boolean current = person == null || person.authorityView().isEmpty() || person.authorityView().orElseThrow().state().permitsActuation(request.access().activity().execution()) && admitted.test(request);
                if (request instanceof ResourceStockChange.Transfer transfer && transfer.mobile().isPresent()) {
                    var mobile = transfer.mobile().orElseThrow(); var donor = residents.get(mobile.donor().execution().actorId());
                    current &= donor != null && donor.authorityView().filter(value -> value.state().permitsActuation(mobile.donor().execution())).isPresent()
                            && donor.actuationFacts().flatMap(ActorActuationFacts::body).filter(value -> value.authorityEpoch() == mobile.source().epoch() && value.phase() == FencedRecoveryPhase.RUNNING).isPresent()
                            && nativeLevel != null && nativeLevel.getEntity(ActorBodyId.entityId(owner.world(), mobile.donor().execution().actorId())) instanceof net.minecraft.world.entity.Mob
                            && nativeLevel.getEntity(ActorBodyId.entityId(owner.world(), request.actorId())) instanceof net.minecraft.world.entity.Mob;
                }
                return current;
            }
            public Optional<ResourceStockGenesis.Source> fixedSource(SubjectId container) { return Optional.ofNullable(resource.sources.get(container)); }
            public boolean sourceTransferCurrent(ServerLevel level, ResourceStockSourceTransfer request) {
                return admitted.test(request) && sourceActorCurrent(level, request.access(), request.actor());
            }
            public boolean sourceActorCurrent(ServerLevel level, ResourceStockChange.Borrow access, ResourceStockColdChange.Actor actor) {
                var person = residents.get(actor.id());
                return person != null && person.bodyView().map(value -> value.state()).equals(Optional.of(actor.state()))
                        && person.authorityView().map(value -> value.state().current()).equals(Optional.of(Optional.of(access.activity())))
                        && FrontierV3BodyVacancy.read(level, actor.state()).equals(Optional.of(actor.vacancy()));
            }
            public boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual) {
                return bindings.containerEquipment(slot.containerId()).stream().flatMap(value -> value.state().stream())
                        .anyMatch(value -> !value.retired() && value.item().custody().equals(slot) && FrontierV3ExactItemPresentation.exactMatch(actual, value.item()));
            }
        }, ready, Duration.ofSeconds(3));
    }
    void releaseNativeSources(ServerLevel level) {
        if (executor != null) executor.releaseNativeSources(level);
        choices.values().forEach(choice -> { if (choice.receivingRules != null) choice.receivingRules.close(); choice.receivingRules = null; });
    }
    void advance(ServerLevel level) {
        nativeLevel = level;
        var active = activeActors.get();
        for (var actor : List.copyOf(choices.keySet())) if (!active.contains(actor)) {
            clear(actor); var removed = choices.remove(actor); if (removed.receivingRules != null) removed.receivingRules.close();
        }
        if (active.isEmpty()) unavailableContacts.clear();
        if (executor != null && executor.advance(level) == FrontierV3OwnedResourceExecutor.Step.CONFLICT) throw new IllegalStateException("owned cargo transfer has an ambiguous native result");
    }
    Receiving destination(ServerLevel level, FrontierV3ResidentEnvironment environment, Job job, boolean cold) {
        return destination(level, environment, job, cold, false);
    }
    Receiving destination(ServerLevel level, FrontierV3ResidentEnvironment environment, Job job, boolean cold, boolean currentOnly) {
        var result = contact(level, environment, job, cold, Optional.empty(), null, currentOnly);
        traceReceiving(level, job, cold, result);
        var choice = choices.get(job.actor());
        return new Receiving(result.isPresent() ? ReceivingState.READY : choice != null && choice.exhausted ? ReceivingState.EXHAUSTED : ReceivingState.PENDING,
                result, choice != null && choice.exhausted ? (String) choice.lastSearch.getOrDefault("failure", "NO_ELIGIBLE_RECEIVER") : "");
    }
    record RetainedReceiving(CargoReceivingRules.Action action,
                             Optional<ActorContainerItemOrder> refreshed, boolean capacityPending, boolean receiverUnavailable) { }
    /** The same detached capacity proof applies to warehouse and station receivers. */
    boolean receiverFull(ActorContainerItemOrder place, boolean cold) {
        if (!cold || !(place.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !(portion.destinationCustody() instanceof ResourceCustody.Container destination)) return false;
        var read = resource.state().orElseThrow();
        int quantity = CargoManifestRefresh.read(read, place).remaining().values().stream().mapToInt(Integer::intValue).sum();
        return receiverFull(read, destination, portion.itemKind(), quantity);
    }
    private boolean receiverFull(ResourceStockState read, ResourceCustody.Container destination, String kind, int quantity) {
        var source = read.sources().containers().get(destination.containerId());
        if (source == null || quantity == 0) return false;
        return FrontierV3ColdStorageCapacity.capture(bindings, resource, source, kind)
                .map(capacity -> capacity.remaining(read.resources(), destination, kind) < quantity).orElse(false);
    }
    RetainedReceiving retainedContact(ServerLevel level, FrontierV3ResidentEnvironment environment, Job job,
            ActorContainerItemOrder place, boolean cold, boolean rejected, boolean stationFull, boolean capacityPending) {
        var choice = choices.computeIfAbsent(job.actor(), ignored -> new Choice());
        if (choice.receivingRules == null || !job.admission().successor().equals(choice.receivingVisit)) {
            if (choice.receivingRules != null) choice.receivingRules.close();
            choice.receivingRules = new CargoReceivingRules();
            choice.receivingVisit = job.admission().successor();
        }
        var read = resource.state().orElseThrow();
        var manifest = CargoManifestRefresh.read(read, place);
        var target = place.containerEndpoint().containerId();
        var installed = resource.sources.get(target); var source = read.sources().containers().get(target);
        boolean declared = installed != null && (place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                ? installed.container().productionStation().equals(Optional.of(station.spec()))
                : ResourceStorageSelection.permits(installed.container(), resource.owner.subject(), place.portion().itemKind(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)));
        // LOADING, a cold lease or the visitor's HOT/COLD residence changes the
        // physical admission, not the identity of a still-declared receiver.
        boolean present = declared && source != null && source.phase() != ResourceStockSource.Phase.CONFLICT
                && unavailable.getOrDefault(target, 0L) <= level.getGameTime();
        boolean pendingCapacity = present && capacityPending;
        boolean usable = present && !pendingCapacity && !stationFull;
        var rejectedGeometry = unavailableContacts.get(place.station());
        boolean contact = !rejected && (rejectedGeometry == null
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(rejectedGeometry, environment.geometry()));
        long before = choice.receivingRules.updates();
        var action = choice.receivingRules.update(
                new CargoReceivingRules.Cargo(manifest.remaining(), manifest.unchanged(), manifest.refreshable()),
                new CargoReceivingRules.Receiver(target, source != null || installed == null, usable, pendingCapacity),
                new CargoReceivingRules.Approach(target, place.station(), contact));
        var result = action == CargoReceivingRules.Action.REFRESH_MANIFEST
                ? Optional.of(manifest.apply(place)) : Optional.<ActorContainerItemOrder>empty();
        if (choice.receivingRules.updates() != before) {
            var scope = FrontierV3ActivityTrace.scope(level, owner.subject());
            if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, job.admission().successor(), "cargo-receiving-policy", ActivityTrace.Kind.DECISION,
                    action.name(), "DERIVED_RECEIVING_FACTS", job.id().value(), level.getGameTime(), read.revision(), cold ? "COLD" : "HOT",
                    Map.of("container", target.value(), "quantity", manifest.remaining().values().stream().mapToInt(Integer::intValue).sum(),
                        "retainedContact", contact, "receiverUsable", usable, "factUpdates", choice.receivingRules.updates(),
                        "manifestRefreshable", manifest.refreshable(), "manifestUnchanged", manifest.unchanged(),
                        "receiverSelectionRequired", action == CargoReceivingRules.Action.SELECT_RECEIVER));
        }
        return new RetainedReceiving(action, result, pendingCapacity, !declared
                || source != null && source.phase() == ResourceStockSource.Phase.CONFLICT
                || unavailable.getOrDefault(target, 0L) > level.getGameTime());
    }
    Optional<ActorContainerItemOrder> fixedContact(ServerLevel level, FrontierV3ResidentEnvironment environment, Job job, ActorContainerItemOrder template, boolean cold) {
        if (!(template.portion() instanceof ActorContainerItemOrder.Portion.Fungible))
            throw new IllegalArgumentException("fixed material contact requires a fungible resource order");
        var result = contact(level, environment, job, cold, Optional.of(template));
        traceReceiving(level, job, cold, result);
        return result;
    }
    boolean exhaustedFixedContact(ActorContainerItemOrder order) {
        var choice = choices.get(order.actorId());
        return choice != null && order.equals(choice.exhaustedFixedContact);
    }
    void prepareDestination(ServerLevel level, FrontierV3ResidentEnvironment environment, Job job,
            String itemKind, SurfaceAnchor departure, boolean cold) {
        contact(level, environment, job, cold, Optional.empty(), new AnticipatedCargo(itemKind, departure), false);
    }

    private Optional<ActorContainerItemOrder> contact(ServerLevel level, FrontierV3ResidentEnvironment environment,
            Job job, boolean cold, Optional<ActorContainerItemOrder> fixedTemplate) {
        return contact(level, environment, job, cold, fixedTemplate, null, false);
    }

    private Optional<ActorContainerItemOrder> contact(ServerLevel level, FrontierV3ResidentEnvironment environment,
            Job job, boolean cold, Optional<ActorContainerItemOrder> fixedTemplate, AnticipatedCargo hint, boolean currentOnly) {
        var choice = currentOnly ? choices.get(job.actor()) : choices.computeIfAbsent(job.actor(), ignored -> new Choice());
        if (choice == null) return Optional.empty();
        var stock = resource.state().orElseThrow();
        var accountId = fixedTemplate.map(order -> ((ActorContainerItemOrder.Portion.Fungible) order.portion()).sourceAccountId()).orElse(job.cargoAccount());
        var cargo = stock.resources().accounts().get(accountId);
        boolean loaded = cargo != null && !cargo.lotQuantities().isEmpty();
        if (!loaded && hint == null) return Optional.empty();
        var person = residents.get(job.actor()); if (person == null || person.actuationFacts().isEmpty() || person.authorityView().isEmpty()) return Optional.empty();
        var facts = person.actuationFacts().orElseThrow();
        var kind = loaded ? stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind() : hint.kind();
        var anticipated = hint == null && choice.plan != null && fixedTemplate.isEmpty()
                && choice.plan.anticipated != null && choice.plan.origin.equals(facts.location().supportingSurface()) ? choice.plan.anticipated : hint;
        if (choice.plan != null && (choice.plan.cold != cold || !choice.plan.job.equals(job) || !choice.plan.kind.equals(kind)
                || !choice.plan.fixedTemplate.equals(fixedTemplate) || !Objects.equals(choice.plan.anticipated, anticipated)
                || choice.plan.geometry.bootstrap() != environment.geometry().bootstrap()
                || !choice.plan.facts.location().navigationProfile().equals(facts.location().navigationProfile())
                || choice.selected.isEmpty() && anticipated == null && !choice.exhausted && !choice.plan.facts.equals(facts)
                || choice.exhausted && (!choice.plan.origin.equals(facts.location().supportingSurface())
                    || !KnownPedestrianRouteKnowledge.sameGeometryInputs(choice.plan.geometry, environment.geometry())
                    || choice.exhaustedStock.resources() != stock.resources() || choice.exhaustedStock.sources() != stock.sources()
                    || level.getGameTime() >= choice.unavailableUntil))) {
            clear(job.actor());
        }
        // Exhaustion belongs to this visit and captured input, not to the job's
        // cargo lifetime. Preserve custody and wake through ordinary owner
        // publications; unchanged input must not launch the whole scan again.
        if (choice.exhausted) return Optional.empty();
        // Drain may immediately resubmit: a completed future is the input boundary,
        // even if no owner visit ever observes preparing == null. Keep running
        // futures stable across their internal CPU yields.
        if (choice.plan != null && (choice.preparing == null || choice.preparing.isDone())) choice.plan.latestGeometry = environment.geometry();
        if (choice.waitsForForecast()) return Optional.empty();
        if (choice.waiting && FrontierV3ResidentNavigation.nativeReady(choice.key)) choice.waiting = false;
        if (choice.preparing != null && choice.preparing.isDone()) {
            FrontierV3DelayTrace.observed(choice.preparing);
            var step = choice.preparing.join(); choice.preparing = null;
            // A joined slice publishes a stable captured view. Record its
            // failed departure before a large receiver catalogue finishes.
            if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, owner.subject()))
                    && choice.plan.departureObservation.isEmpty() && choice.plan.knowledge != null && choice.plan.approaches != null
                    && choice.plan.approaches.progress().lastStatus().equals("NO_PATH"))
                choice.plan.departureObservation = Map.of("atTick", level.getGameTime(), "geometry", departureFacts(choice.plan));
            if (step.observation().result().isEmpty()) {
                if (choice.plan.forecastWait != null) {
                    choice.forecastWait = choice.plan.forecastWait;
                    choice.forecastWait.dependency.ifPresent(future -> future.whenComplete((done, failure) -> actorReady.accept(job.admission().successor())));
                    if (choice.forecastWait.dependency.isEmpty()) actorReady.accept(job.admission().successor());
                    if (!step.observation().requests().isEmpty()) choice.waiting = FrontierV3ResidentNavigation.awaitNative(choice.key, step, () -> {
                        choice.localReady(); actorReady.accept(job.admission().successor());
                    });
                } else choice.waiting = FrontierV3ResidentNavigation.awaitNative(choice.key, step, () -> actorReady.accept(job.admission().successor()));
            } else {
                choice.selected = step.observation().result().orElseThrow();
                var progress = choice.plan.approaches == null ? null : choice.plan.approaches.progress();
                var trace = new LinkedHashMap<String, Object>();
                trace.put("stores", choice.plan.stores.size()); trace.put("origin", choice.plan.facts.location().supportingSurface().toString());
                trace.put("excludedContacts", choice.plan.excludedContacts.size());
                trace.put("preparationKind", choice.plan.pickup != null && choice.plan.pickup.proposedContact().isPresent() ? "GEOGRAPHIC_PROPOSAL" : "LOCAL_ROUTE");
                if (progress != null) {
                    trace.put("inspected", progress.inspected()); trace.put("routeStatus", progress.lastStatus()); trace.put("routeReason", progress.lastReason());
                    if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, owner.subject()))
                            && (progress.lastStatus().equals("NO_PATH") || progress.lastReason().equals("ENDPOINT_KNOWN_BLOCKED_SUPPORT")))
                        trace.put("departure", departureFacts(choice.plan));
                }
                if (choice.selected.isEmpty()) trace.put("failure", choice.plan.stores.isEmpty() ? "NO_ELIGIBLE_RECEIVER"
                        : progress == null || progress.lastReason().isEmpty() ? "NO_ELIGIBLE_CONTACT" : progress.lastReason());
                choice.lastSearch = Map.copyOf(trace);
                FrontierV3ResidentNavigation.releaseNative(choice.key); choice.key = null;
                if (choice.selected.isEmpty()) {
                    if (!choice.plan.stores.isEmpty()) choice.exhaustedFixedContact = choice.plan.fixedTemplate.orElse(null);
                    choice.exhausted = true; choice.exhaustedStock = stock;
                }
                choice.nextPlan = level.getGameTime() + Math.max(1, environment.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval());
            }
        }
        int quantity = loaded ? cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() : 1;
        boolean checkWarehouseRoom = cold && fixedTemplate.isEmpty();
        if (choice.selected.isPresent()) {
            var target = choice.selected.orElseThrow();
            var source = stock.sources().containers().get(target.container());
            if (source != null && available(source, cold, job.nativeSourceExecution())
                    && (!checkWarehouseRoom || !receiverFull(stock, new ResourceCustody.Container(target.container()), kind, quantity)))
                return loaded ? Optional.of(order(job, fixedTemplate, stock, cargo, kind, target)) : Optional.empty();
            clear(job.actor());
        }
        if (choice.exhausted || choice.preparing != null || choice.waiting || choice.forecastWait != null || level.getGameTime() < choice.nextPlan) return Optional.empty();
        if (choice.plan == null) {
            if (currentOnly) return Optional.empty();
            choice.exhaustedFixedContact = null;
            var origin = anticipated == null ? facts.location().supportingSurface().support() : anticipated.departure().support();
            var stores = resource.sources.values().stream().filter(value -> fixedTemplate.map(order ->
                        value.container().id().equals(order.containerEndpoint().containerId())
                            && (order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                                ? value.container().productionStation().equals(Optional.of(station.spec()))
                                : order.direction() == ActorContainerItemOrder.Direction.TAKE
                                    ? ResourceStorageSelection.permitsWithdrawal(value.container(), resource.owner.subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                                    : ResourceStorageSelection.permits(value.container(), resource.owner.subject(), order.portion().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))))
                    .orElseGet(() -> ResourceStorageSelection.permits(value.container(), resource.owner.subject(), kind,
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                            && Optional.ofNullable(stock.sources().containers().get(value.container().id())).filter(source -> available(source, cold, job.nativeSourceExecution())).isPresent()
                        && unavailable.getOrDefault(value.container().id(), 0L) <= level.getGameTime())
                    .filter(value -> !checkWarehouseRoom || !receiverFull(stock, new ResourceCustody.Container(value.container().id()), kind, quantity))
                    .sorted(Comparator.comparingLong((ResourceStockGenesis.Source value) -> value.surface().position().manhattanDistance(origin))
                                .thenComparing(value -> value.container().id())).toList();
            unavailableContacts.entrySet().removeIf(entry -> !KnownPedestrianRouteKnowledge.sameGeometryInputs(entry.getValue(), environment.geometry()));
            choice.unavailableUntil = unavailable.values().stream().mapToLong(Long::longValue)
                    .filter(until -> until > level.getGameTime()).min().orElse(Long.MAX_VALUE);
            choice.plan = new Plan(environment.geometry(), job, anticipated, kind, facts, person.authorityView().orElseThrow().state().profile(),
                    stores, cold, unavailableContacts.keySet(), fixedTemplate, environment.geographicTravel());
            choice.key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.subject()),
                    new CommandId("executor:cargo-receiving/" + job.id().value().replace(':', '/')));
        }
        var retained = choice.plan;
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(choice.key);
        try (var trace = FrontierV3DelayTrace.operation(owner, job.id(), level.getGameTime(), stock.revision())) {
            environment.prepareAssignedSlices(choice.key.owner(), choice.key.command(), ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(retained::advance), () -> retained.forecastWait != null))
                    .ifPresent(value -> { choice.preparing = value; value.whenComplete((ignored, failure) -> actorReady.accept(job.admission().successor())); });
        }
        return Optional.empty();
    }
    boolean needsDiscovery(SubjectId actor) {
        var choice = choices.get(actor);
        return choice == null || choice.plan == null && choice.selected.isEmpty();
    }
    /** Readiness only: the consumer must still supply its current job to
     * destination. A ready receiver never grants movement or stock authority. */
    boolean preparationReady(ActorExecutionId execution) {
        var choice = choices.get(execution.actorId());
        return choice != null && choice.plan != null
                && choice.plan.job.admission().successor().equals(execution) && choice.preparationReady();
    }

    /** A route may use only an execution mode the requesting adapter actually supports. */
    private static ActorContainerItemOrder order(Job job, Optional<ActorContainerItemOrder> template,
            ResourceStockState stock, CustodyAccount cargo, String kind, Destination target) {
        if (template.isPresent()) {
            var original = template.orElseThrow();
            if (original.direction() == ActorContainerItemOrder.Direction.PLACE) {
                var portion = (ActorContainerItemOrder.Portion.Fungible) original.portion();
                original = original.withPortion(new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(),
                        portion.destinationAccountId(), portion.destinationCustody(), portion.claimId(), portion.itemKind(), cargo.lotQuantities(), portion.delegation()));
            }
            return original.withStation(target.approach());
        }
        var slot = cargo.actorPresentation().orElseGet(() -> {
            if (cargo.custody() instanceof ResourceCustody.Container container) {
                var asset = stock.mobile().get(container.containerId());
                if (asset != null && asset.actorId().equals(job.actor())) return new ActorItemSlot.AttachedStorage(container.containerId());
            }
            throw new IllegalArgumentException("cargo receiving has no declared actor slot or attached compartment");
        });
        var destination = new ResourceCustody.Container(target.container());
        return new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), kind, cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(target.container()), target.approach(), slot,
                job.admission().operation().sequence(), 1);
    }

    static boolean available(ResourceStockSource source, boolean coldActor, boolean nativeSourceExecution) {
        return coldActor ? nativeSourceExecution ? source.available() || source.phase() == ResourceStockSource.Phase.LOADING : source.permitsCold()
                : source.phase() == ResourceStockSource.Phase.HOT;
    }
    private void traceReceiving(ServerLevel level, Job job, boolean cold, Optional<ActorContainerItemOrder> result) {
        var scope = FrontierV3ActivityTrace.scope(level, owner.subject());
        if (!ActivityTrace.enabled(scope)) return;
        var choice = choices.get(job.actor());
        var plan = choice == null ? null : choice.plan;
        var progress = plan == null || plan.approaches == null ? null : plan.approaches.progress();
        String phase = result.isPresent() ? "READY" : choice == null ? "NO_CHOICE"
                : choice.exhausted ? "EXHAUSTED"
                : choice.preparing != null ? choice.preparing.isDone() ? "CPU_RESULT_READY" : "CALCULATING"
                : choice.forecastWait != null ? "WAITING_FORECAST"
                : choice.waiting ? "WAITING_ROUTE"
                : level.getGameTime() < choice.nextPlan ? "RETRY_DELAY" : plan == null ? "NO_PLAN" : "PREPARING";
        var facts = new LinkedHashMap<String, Object>();
        facts.put("stores", plan == null ? 0 : plan.stores.size());
        facts.put("geographicReceiving", plan != null && plan.geography.isPresent());
        if (plan != null && plan.approaches != null) facts.put("discovery", plan.approaches.discovery());
        if (plan != null && !plan.departureObservation.isEmpty()) facts.put("departureObservation", plan.departureObservation);
        var cargo = resource.state().orElseThrow().resources().accounts().get(job.cargoAccount());
        facts.put("cargo", cargo == null ? 0 : cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        facts.put("cargoClaims", cargo == null ? 0 : cargo.claimQuantities().size());
        if (choice != null && choice.key != null) facts.put("routeWait", FrontierV3ResidentNavigation.diagnostic(choice.key, 2));
        if (choice != null && !choice.lastSearch.isEmpty()) facts.put("lastSearch", choice.lastSearch);
        if (progress != null) {
            facts.put("next", progress.next()); facts.put("discovered", progress.discovered()); facts.put("pending", progress.pending());
            facts.put("inspected", progress.inspected()); facts.put("routeStatus", progress.lastStatus()); facts.put("routeReason", progress.lastReason());
        }
        result.ifPresent(order -> facts.put("container", order.containerEndpoint().containerId().value()));
        ActivityTrace.record(scope, job.admission().successor(), "cargo-receiving", ActivityTrace.Kind.DECISION,
                phase, "CURRENT_RECEIVING_CHOICE", job.id().value(), level.getGameTime(), resource.state().orElseThrow().revision(), cold ? "COLD" : "HOT", facts);
    }
    /** Diagnose a refused departure from the exact captured geometry, without
     * reading or loading Minecraft. Kept only for an enabled failed-visit trace. */
    private static Map<String, Object> departureFacts(Plan plan) {
        var facts = new LinkedHashMap<String, Object>(); facts.put("origin", plan.origin.toString());
        try {
            var geometry = plan.knowledge.routeRequest(plan.origin, plan.origin, PedestrianRouteExtent.ACTIVITY_SEGMENT).geometry();
            facts.put("supportAvailable", geometry.supportAvailable(plan.origin));
            facts.put("clearanceKnown", geometry.clearanceKnown(plan.origin));
            facts.put("blocked", geometry.blocked(plan.origin));
            facts.put("clearStation", geometry.clearStation(plan.origin));
            var blocks = new ArrayList<Map<String, Object>>();
            geometry.collisions().ifPresent(view -> {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy <= 2; dy++) {
                    var position = plan.origin.support().offset(dx, dy, dz); var cell = view.cell(position);
                    if (cell.isEmpty() || !cell.orElseThrow().shape().boxes().isEmpty()) {
                        var row = new LinkedHashMap<String, Object>(); row.put("position", position.toString());
                        row.put("state", cell.flatMap(value -> value.observedState()).map(Object::toString).orElse("UNRECORDED"));
                        row.put("boxes", cell.map(value -> value.shape().boxes().stream().limit(4).toList()).orElse(List.of()));
                        row.put("dry", cell.map(value -> value.dry()).orElse(false)); blocks.add(row);
                    }
                }
            });
            facts.put("blocks", List.copyOf(blocks));
        } catch (KnownPedestrianNavigation.RouteUnavailable refusal) {
            facts.put("refused", refusal.getMessage());
        }
        return Map.copyOf(facts);
    }
    private void clear(SubjectId actor) {
        var choice = choices.get(actor); if (choice == null) return;
        if (choice.preparing != null) choice.preparing.cancel(false);
        if (choice.key != null) FrontierV3ResidentNavigation.releaseNative(choice.key);
        choice.key = null; choice.waiting = false; choice.forecastWait = null; choice.localWake.set(false);
        choice.preparing = null; choice.plan = null; choice.selected = Optional.empty(); choice.exhaustedFixedContact = null;
        choice.exhausted = false; choice.exhaustedStock = null;
        choice.unavailableUntil = Long.MAX_VALUE;
    }
    /** An impossible approach rejects only that contact, not an otherwise
     * usable warehouse. Repeating the same observation cannot reset a search. */
    void rejectedContact(ActorContainerItemOrder order, FrontierWorldState geometry) {
        var old = unavailableContacts.put(order.station(), geometry);
        if (old == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(old, geometry)) clear(order.actorId());
    }
    void rejected(ActorContainerItemOrder order, long tick, FrontierRuleset rules) {
        unavailable.put(order.containerEndpoint().containerId(), tick + Math.max(1, rules.cadence().resourceHarvestRetryInterval())); clear(order.actorId());
    }
    void rejectSelectedReceiver(SubjectId actor, long tick, FrontierRuleset rules) {
        var choice = choices.get(actor);
        if (choice == null || choice.selected.isEmpty()) return;
        unavailable.put(choice.selected.orElseThrow().container(), tick + Math.max(1, rules.cadence().resourceHarvestRetryInterval()));
        clear(actor);
    }
    Optional<ActorItemTransferStep> mobileStep(ActorContainerItemOrder order, ActorActuationId recipient, long bodySequence, ResourceStockMobileAccess mobile) {
        List<MaterialSourceSelection.Slice> slices;
        try { slices = MaterialSourceSelection.select(resource.state().orElseThrow().resources(), order); }
        catch (IllegalArgumentException changed) { return Optional.empty(); }
        if (slices.stream().anyMatch(slice -> slice.epoch() != mobile.source().epoch())) return Optional.empty();
        var step = new ActorItemTransferStep(new ActorHotObservation(recipient, bodySequence), slices, recipient.body().physicalEpoch());
        mobile.require(resource.state().orElseThrow().access().get(owner), order, step); return Optional.of(step);
    }
    ResourceStockSourcePreparation sourceTransfer(ServerLevel level, ResourceStockChange.Borrow access, ActorContainerItemOrder order,
            ResourceStockColdChange.Actor actor, java.util.function.BooleanSupplier visitCurrent) {
        return executor.prepareSourceTransfer(level, bindings, resource, access, order, actor, visitCurrent,
                () -> actorReady.accept(access.activity().execution()));
    }
    Optional<ActorItemTransferStep> step(ServerLevel level, ActorContainerItemOrder order, ActorActuationId hot, long bodySequence) { var source = resource.sources.get(order.containerEndpoint().containerId());
        if (source == null) return Optional.empty();
        List<MaterialSourceSelection.Slice> slices;
        try { slices = MaterialSourceSelection.select(resource.state().orElseThrow().resources(), order); }
        catch (IllegalArgumentException changed) {
            var scope = FrontierV3ActivityTrace.scope(level, resource.owner.subject());
            if (ActivityTrace.enabled(scope)) {
                var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                var account = resource.state().orElseThrow().resources().accounts().get(portion.sourceAccountId());
                ActivityTrace.record(scope, hot.execution(), "cargo-placement", ActivityTrace.Kind.DECISION,
                    "SOURCE_EVIDENCE_REFUSED", changed.getMessage(), order.ownerId().value(), level.getGameTime(), resource.state().orElseThrow().revision(), "HOT",
                    Map.of("direction", order.direction().name(), "item", portion.itemKind(), "quantity", portion.quantity(),
                            "sourceQuantity", account == null ? 0 : account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(),
                            "sourceClaims", account == null ? 0 : account.claimQuantities().values().stream().mapToInt(Integer::intValue).sum()));
            }
            return Optional.empty();
        }
        var result = FrontierV3OwnedMaterialPlacement.step(level, order, hot, bodySequence, slices, resource.read().orElseThrow(), source);
        if (result.isEmpty()) {
            var scope = FrontierV3ActivityTrace.scope(level, resource.owner.subject());
            if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, hot.execution(), "cargo-placement", ActivityTrace.Kind.DECISION,
                    "RECEIVER_NOT_READY", "NATIVE_PLACEMENT", source.container().id().value(), level.getGameTime(), resource.state().orElseThrow().revision(), "HOT",
                    Map.of("direction", order.direction().name(), "item", order.portion().itemKind(), "quantity", order.portion().quantity()));
            unavailable.put(source.container().id(), level.getGameTime() + 40);
            clear(order.actorId());
        }
        return result;
    }
}

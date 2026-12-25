package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;

/** One offline mining round. Position and item are read again at each owner review. */
final class QuarryShift implements AutoCloseable {
    private final ResidentAuthorityRules authorityRules = new ResidentAuthorityRules(1);

    @Override public void close() { authorityRules.close(); }
    private final WorkshopMap map;
    private final SettlementEconomyState economy;
    private final KnownPedestrianRouteKnowledge navigation;
    private final EquipmentContainerMove.Storage source;
    private final Map<SubjectId, ResidentAuthorityState> people = new TreeMap<>();
    private final Map<SubjectId, ActorBodyOwnerState> bodies = new TreeMap<>();
    private final Map<SubjectId, ExactEquipmentState> items = new TreeMap<>();
    private ResourceStockState stock;
    final WorkshopHousehold household;
    private ExtractionOwnerState extraction;
    private long tick;
    private SubjectId reviewingMiner;

    QuarryShift(WorkshopMap map, WorkshopReview review) {
        this(map, review, Set.of());
    }

    QuarryShift(WorkshopMap map, WorkshopReview review, Set<SurfaceAnchor> closed) {
        this.map = map;
        this.stock = review.stock();
        this.economy = review.economy();
        this.extraction = map.mine;
        var geometry = FrontierWorldState.initial(map.world);
        navigation = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, map.home, List.of()).withTaskExclusions(closed);
        map.tools.forEach(item -> items.put(item.owner().subject(), item));
        int offset = 0;
        for (var profile : map.living) {
            var id = profile.id();
            var owner = map.owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, id);
            people.put(id, ResidentAuthorityState.vacant(owner, Map.of(extraction.owner(), Set.of(ActorActivityKind.EXTRACTION),
                    map.dispatch, Set.of(ActorActivityKind.COURIER), map.activity.owner(), Set.of(ActorActivityKind.PRODUCTION, ActorActivityKind.MEAL),
                    map.cultivation, Set.of(ActorActivityKind.FIELD_HARVEST),
                    map.owner(CanonicalOwnerId.Kind.FORESTRY, map.home), Set.of(ActorActivityKind.FORESTRY)))
                    .withInitialProfile(profile));
            var physical = map.owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, id);
            var start = map.floor.offset(-8, 0, offset++);
            if (!navigation.clearStation(start)) throw new IllegalArgumentException("blocked start " + start);
            var location = ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
            bodies.put(id, new ActorBodyOwnerState(new ActorBodyState(physical, location, FencedRecoveryState.empty()), Optional.empty()));
        }
        household = new WorkshopHousehold(map, people, bodies);
        var store = map.port(map.stores.getFirst());
        source = new EquipmentContainerMove.Storage(store.container(), store.surface(), store.custody(),
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
        tick = SettlementDailySchedule.from(map.rules.residentLife()).segments().stream()
                .filter(segment -> segment.window() == SettlementDailySchedule.Window.WORK)
                .findFirst().orElseThrow().startInclusive();
    }

    ExtractionOwnerState state() { return extraction; }

    boolean offer() {
        var selection = new MiningProductionRequests.Selection(stock, extraction);
        var cuts = selection.advance().orElseThrow();
        for (var person : people.values()) {
            var id = person.owner().subject();
            var body = bodies.get(id);
            if (!OwnedMiningWork.eligible(map.rules, extraction, economy, household.view(), person, body != null, tick)) continue;
            var from = body.body().location().supportingSurface();
            var knowledge = navigation.forProfile(UnitNavigationProfile.VILLAGER);
            for (var cut : cuts) {
                if (!knowledge.clearStation(cut.cell().workstation())) continue;
                if (cut.source().surface().filter(view -> view.permitsCold(cut.source().deposit())).isEmpty()) continue;
                for (var key : selection.quotedTools(cut)) {
                    var tool = items.get(key);
                    if (tool == null || tool.retired() || tool.nativePending() || tool.reservation().isPresent()) continue;
                    var use = selection.bind(person.profile().orElseThrow(), tool.item(), map.rules,
                            cut.source().deposit().site().id(), cut.cell().id(), cut.targetCell());
                    var endpoint = EquipmentSourceAccess.pickup(source, tool.item(), map.world);
                    if (use.isEmpty() || endpoint.isEmpty()) continue;
                    var destination = source.container().storage().orElseThrow().endpoint();
                    var stations = EquipmentSourceAccess.pickupContacts(source, endpoint.get()).stream().filter(knowledge::clearStation).toList();
                    if (stations.isEmpty()) continue;
                    try {
                        var path = KnownPedestrianNavigation.plannedToAny(knowledge.localPlaceRequest(map.home, from, stations, PedestrianRouteExtent.COMPLETE));
                        var pickup = endpoint.get().withStation(path.getLast());
                        var station = cut.cell().workstation();
                        knowledge.localPlaceBetween(map.home, pickup.station(), station);
                        knowledge.withTaskExclusions(Set.of(new SurfaceAnchor(cut.cell().source())))
                                .localPlaceBetween(map.home, station, destination.station());
                        var slot = (InventoryCustody.ContainerSlot) tool.item().custody();
                        var offer = OwnedMiningWork.proposal(map.rules, extraction, person, tool, cut, use.get(), pickup,
                                destination, slot, from, tick);
                        if (review(offer, person, body, tool)) return true;
                    } catch (KnownPedestrianNavigation.RouteUnavailable blocked) {
                        if (blocked.awaitable()) throw blocked;
                    }
                }
            }
        }
        return false;
    }

    private boolean review(MiningJob offer, ResidentAuthorityState person, ActorBodyOwnerState body, ExactEquipmentState tool) {
        return review(offer, person, body, tool, Optional.empty());
    }

    private boolean review(MiningJob offer, ResidentAuthorityState person, ActorBodyOwnerState body, ExactEquipmentState tool,
            Optional<ExactEquipmentChange> toolAction) {
        var id = person.owner().subject();
        var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var witness = body.travel().isEmpty() ? Optional.of(new OwnedWorkEffect.ColdResult(body, vacancy))
                : Optional.<OwnedWorkEffect.ColdResult>empty();
        var current = extraction.jobs().get(id);
        var effect = Optional.<MiningJob.Execution>empty();
        if (current != null && current.phase() == MiningJob.Phase.WORK && current.work().orElseThrow().progress().complete()
                && current.stock().filter(stock::accepted).isPresent() && witness.isPresent()) {
            effect = OwnedMiningWork.cold(map.rules, extraction, current, grant(), tool, stock, witness.orElseThrow());
        }
        var order = current != null && current.phase() == MiningJob.Phase.DRAIN && current.stock().isEmpty()
                ? destination() : Optional.<ActorContainerItemOrder>empty();
        var deposit = Optional.<ResourceStockColdChange.Transfer>empty();
        if (current != null && current.phase() == MiningJob.Phase.DEPOSIT && witness.isPresent()
                && current.stock().filter(ResourceStockChange.Borrow.class::isInstance).filter(stock::accepted).isPresent()) {
            var delivery = current.delivery().orElseThrow();
            if (body.body().location().supportingSurface().equals(delivery.station()) && warehouse().permitsCold()) {
                var op = OwnerOperationId.Kind.RESOURCE_TRANSFER;
                var key = new ResourceStockState.Requester(extraction.owner(), op);
                deposit = Optional.of(new ResourceStockColdChange.Transfer(stock.owner(),
                        new OwnerOperationId(extraction.owner(), op, stock.operationSequences().getOrDefault(key, 0L) + 1),
                        MiningJob.access(current.stock().orElseThrow()), new ResourceStockColdChange.Actor(body, vacancy),
                        delivery, warehouse(), Optional.of(capacity(image()))));
            }
        }
        var input = new MiningWorkReview.Input(id, Optional.ofNullable(extraction.jobs().get(id)), person, body, economy, tool,
                stock, Optional.empty(), witness, Optional.ofNullable(offer), toolAction, effect,
                order, Optional.empty(), deposit, false,
                OrdinaryWorkReadiness.admission(map.rules, household.view(), person.profile().orElseThrow(), tick).permitted(), tick, Optional.empty());
        var event = MiningWorkReview.review(extraction, map.rules, input);
        event.ifPresent(change -> extraction = change.apply(extraction));
        return event.isPresent();
    }

    MiningJob job() {
        if (reviewingMiner != null) return Objects.requireNonNull(extraction.jobs().get(reviewingMiner));
        if (extraction.jobs().size() != 1) throw new IllegalStateException("expected one active mining job");
        return extraction.jobs().values().iterator().next();
    }
    long now() { return tick; }
    void reportTools(ToolHistory history, long at) { history.observe(items, at); }
    ActorBodyOwnerState body() { return bodies.get(job().actor()); }
    ExactEquipmentState tool() { return items.get(job().toolClaim().target().subject()); }
    ResidentAuthorityState authority() { return people.get(job().actor()); }
    ResidentAuthorityState.Grant grant() { return job().activeGrant(authority()).orElseThrow(); }

    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }

    private void move(ActorBodyOwnerEvent.Change effect) {
        var current = body();
        var operation = new UUID(1, current.sequence() + 1);
        var event = new ActorBodyOwnerEvent(current.body().owner(), operation, current.sequence(), effect);
        bodies.put(job().actor(), current.apply(event, map.world.bounds()));
    }

    private long depart() {
        var from = body().body().location().supportingSurface();
        var order = job().movementOrder().orElseThrow();
        var destination = job().goal().orElseThrow();
        var path = navigation.forProfile(body().body().location().navigationProfile()).localPlaceBetween(map.home, from, destination);
        var pace = ResidentWalkingPace.read(map.rules, authority().profile().orElseThrow(), LocomotionMode.WALK);
        long edge = Math.max(1, (long) Math.ceil(1.0 / pace.blocksPerTick()));
        var clock = new TimedKnownRoute(order, path, tick, edge, grant().execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant(), clock, vacancy())));
        return clock.arrivalTick();
    }

    boolean update() { return update(job().actor()); }

    private boolean update(SubjectId actor) {
        var claim = extraction.jobs().get(actor).toolClaim();
        return review(null, people.get(actor), bodies.get(actor), items.get(claim.target().subject()));
    }

    void admit() { admit(job().actor()); }

    void admit(SubjectId actor) {
        var acquire = extraction.jobs().get(actor).admission();
        var resident = people.get(actor);
        if (!authorityRules.admits(resident, acquire)) throw new IllegalStateException("admission declined");
        var opened = new ResidentAuthorityEvent.Opened(acquire).apply(resident);
        people.put(actor, opened);
        if (authorityRules.completes(opened)) people.put(actor, new ResidentAuthorityEvent.Completed(acquire).apply(opened));
        if (!update(actor)) throw new IllegalStateException("admission is waiting for grant");
        var claim = extraction.jobs().get(actor).toolRequest().orElseThrow();
        var key = claim.target().subject();
        items.put(key, items.get(key).apply(claim));
        if (!update(actor)) throw new IllegalStateException("reservation is awaiting response");
    }

    long startJourney() {
        if (body().travel().isPresent()) throw new IllegalStateException("physical owner already moving");
        return depart();
    }

    void through(long atTick) {
        if (atTick < tick) throw new IllegalArgumentException("time regression");
        tick = atTick;
        if (extraction.jobs().isEmpty()) return;
        body().travel().ifPresent(travel -> {
            var path = (TimedKnownRoute) travel.journey();
            if (path.arrivedBy(tick)) move(new ActorBodyOwnerEvent.TravelCheckpointed(travel, tick, path.indexAt(tick)));
        });
    }

    private ResourceStockSource warehouse() { return stock.sources().containers().get(map.warehouse); }

    private ContainerExactImage image() {
        var entries = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var state : items.values()) {
            if (state.nativePending()) throw new IllegalStateException("equipment owner still holds a native transfer");
            state.currentItem().ifPresent(item -> {
                if (item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(map.warehouse)
                        && entries.putIfAbsent(slot.slot(), new ContainerExactImage.Entry(state.owner(), item)) != null)
                    throw new IllegalStateException("duplicate exact custody");
            });
        }
        return new ContainerExactImage(stock.owner(), map.warehouse, entries);
    }

    private ColdContainerCapacity capacity(ContainerExactImage exact) {
        return new ColdContainerCapacity(map.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, map.home),
                warehouse(), ContainerCompartmentLayout.stock(source.container().slotCount()), exact.slots().keySet());
    }

    ColdEquipmentUse.Prepared requestTool() {
        var snapshot = image();
        var actor = new OwnedWorkEffect.ColdResult(body(), vacancy());
        var message = OwnedMiningWork.coldTool(job(), grant(), tool(), actor, stock, capacity(snapshot), snapshot).orElseThrow();
        if (!review(null, authority(), body(), tool(), Optional.of(message)))
            throw new IllegalStateException("mining owner declined equipment visit");
        return message;
    }

    private void toolChange(ExactEquipmentChange command) {
        items.put(command.target().subject(), tool().apply(command));
    }

    void transferTool(ColdEquipmentUse.Prepared request) {
        if (!job().toolRequest().equals(Optional.of(request))) throw new IllegalStateException("stale tool visit");
        if (tool().coldUse().last().filter(done -> done.request().equals(request)).isPresent()) return;
        var operation = request.source().operation();
        if (!tool().coldUse().accepted(request)) toolChange(request);
        var pending = tool().coldUse().pending().orElseThrow();
        if (!pending.request().equals(request)) throw new IllegalStateException("foreign pending custody");
        if (pending.lease().isEmpty()) {
            var hold = new ResourceStockSourceChange.ColdHeld(request.source().source(), operation, request.source());
            if (!stock.accepted(hold)) stock = household.book.apply(stock, hold, tick);
            toolChange(new ColdEquipmentUse.Applied(request, warehouse().coldLease().orElseThrow()));
        }
        var lease = tool().coldUse().pending().orElseThrow().lease().orElseThrow();
        var release = new OwnerOperationId(operation.producer(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, operation.sequence());
        if (warehouse().coldLease().equals(Optional.of(lease)))
            stock = household.book.apply(stock, new ResourceStockSourceChange.ColdReleased(warehouse(), release, lease), tick);
        if (warehouse().coldLease().isPresent()) throw new IllegalStateException("unreleased storage fence");
        toolChange(new ColdEquipmentUse.Closed(request, true));
    }

    ResourceStockState ledger() { return stock; }

    void respondStock() {
        var request = job().stock().orElseThrow();
        if (!stock.accepted(request)) stock = household.book.apply(stock, request, tick);
    }

    void confirmCut() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        if (result.output().filter(value -> !stock.accepted(value)).isPresent() ||
                !tool().lastWork().equals(Optional.of(result.tool()))) return;
        extraction = new ExtractionOwnerState.ChildApplied(job(), tick).apply(extraction);
    }

    void confirmTool() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        toolChange(result.tool());
    }

    void confirmStock() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        result.output().filter(request -> !stock.accepted(request)).ifPresent(request -> stock = household.book.apply(stock, request, tick));
    }

    void acknowledgeCut() {
        var active = job();
        if (active.phase() != MiningJob.Phase.ACKNOWLEDGE || active.work().orElseThrow().execution().orElseThrow().cold().isEmpty())
            throw new IllegalStateException("expected a completed cold operation");
        var next = OwnedMiningWork.acknowledged(map.rules, extraction, active, tool(), stock, authority().profile(),
                List.copyOf(items.values()), tick);
        extraction = new ExtractionOwnerState.JobChanged(active.actor(), Optional.of(active), Optional.of(next)).apply(extraction);
    }

    private Optional<ActorContainerItemOrder> destination() {
        var cargo = stock.resources().accounts().get(job().cargoAccount());
        if (cargo == null || cargo.lotQuantities().isEmpty() || !warehouse().permitsCold()) return Optional.empty();
        var first = cargo.lotQuantities().keySet().iterator().next();
        var kind = stock.resources().lots().get(first).itemKind();
        var destination = new ResourceCustody.Container(map.warehouse);
        var count = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (!ResourceStorageSelection.permits(source.container(), map.home, kind, Set.of(ResourceStorageRole.WAREHOUSE))
                || capacity(image()).remaining(stock.resources(), destination, kind) < count) return Optional.empty();
        var station = source.container().storage().orElseThrow().endpoint().station();
        var from = body().body().location().supportingSurface();
        navigation.localPlaceBetween(map.home, from, station);
        var order = new ActorContainerItemOrder(job().id(), job().actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination),
                        destination, Optional.empty(), kind, cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(map.warehouse), station,
                cargo.actorPresentation().orElseThrow(), job().admission().operation().sequence(), 1);
        return Optional.of(order);
    }

    void respondTool() {
        toolChange(job().toolRequest().orElseThrow());
    }

    /** A controller can acknowledge only a fully drained job. The physical
     * acknowledgement is supported by the independent body vacancy. */
    private void retire() {
        if (body().travel().isPresent() || tool().reservation().isPresent() || job().stock().isPresent()
                || stock.resources().accounts().containsKey(job().cargoAccount()) || job().toolRequest().isPresent())
            throw new IllegalStateException("worker still has outstanding custody");
        vacancy().require(body().body());
        var close = job().release().orElseThrow();
        var state = authority();
        if (!authorityRules.admits(state, close)) throw new IllegalStateException("release refused");
        state = new ResidentAuthorityEvent.Opened(close).apply(state);
        for (var receipt : List.of(
                new ResidentAuthorityChange.Checkpoint(close, ResidentAuthorityChange.Party.ACTIVITY, extraction.owner()),
                new ResidentAuthorityChange.Checkpoint(close, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
            if (!authorityRules.admits(state, receipt)) throw new IllegalStateException("checkpoint refused");
            state = new ResidentAuthorityEvent.Checkpointed(receipt).apply(state);
        }
        if (!authorityRules.completes(state)) throw new IllegalStateException("grant is still active");
        people.put(job().actor(), new ResidentAuthorityEvent.Completed(close).apply(state));
    }

    record Transition(long tick, String command, long revision, String phase, long wake, String worker,
            long bodySequence, long toolRevision, int wear, String custody, long stockRevision, int cargo, int warehouse) { }

    private int quantity(ResourceCustody custody, String kind) {
        return stock.resources().accounts().values().stream().filter(entry -> entry.custody().equals(custody))
                .flatMap(account -> account.lotQuantities().entrySet().stream())
                .filter(entry -> stock.resources().lots().get(entry.getKey()).itemKind().equals(kind))
                .mapToInt(Map.Entry::getValue).sum();
    }

    int received() { return quantity(new ResourceCustody.Container(map.warehouse), "minecraft:cobblestone"); }

    private Transition outcome(SubjectId worker, SubjectId toolId, String command, long wake) {
        var item = items.get(toolId);
        var next = Optional.ofNullable(extraction.jobs().get(worker)).map(value -> value.phase().name()).orElse("RETIRED");
        return new Transition(tick, command, extraction.revision(), next, wake, worker.value(),
                bodies.get(worker).sequence(), item.revision(), item.item().condition().damage(), item.item().custody().toString(),
                stock.revision(), quantity(new ResourceCustody.Actor(worker), "minecraft:cobblestone"), received());
    }

    /** Validate the quarry's actual owners, including leases and detached
     * effects. Other activities have their own state after this grant retires. */
    Map<String, String> miningDigests() {
        var digests = new TreeMap<String, String>();
        digests.put("extraction", ScenarioRun.sha(ExtractionOwnerCodec.snapshot(extraction)));
        if (!extraction.jobs().isEmpty()) {
            digests.put("body", ScenarioRun.sha(ActorBodyOwnerCodec.snapshot(body())));
            digests.put("authority", ScenarioRun.sha(ResidentAuthorityCodec.snapshot(authority())));
            digests.put("tool", ScenarioRun.sha(ExactEquipmentCodec.snapshot(tool())));
            digests.put("stock", ScenarioRun.sha(ResourceStockCodec.snapshot(stock)));
        }
        return digests;
    }

    void reopenMiningOwners() {
        if (extraction.jobs().isEmpty()) return;
        var worker = job().actor();
        var implement = job().toolClaim().target().subject();
        var recovered = ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(extraction));
        var physical = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(body()));
        var resident = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority()));
        var restoredTool = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool()));
        var resources = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
        if (!recovered.equals(extraction) || !physical.equals(body()) || !resident.equals(authority())
                || !restoredTool.equals(tool()) || !resources.equals(stock))
            throw new IllegalStateException("owner codecs changed an interrupted mining operation at " + tick);
        extraction = recovered;
        bodies.put(worker, physical);
        people.put(worker, resident);
        items.put(implement, restoredTool);
        stock = resources;
    }

    long wake() { return tick; }

    /** Body authority supplies its own mandatory arrival. It can catch a missed
     * timer even if the transport queue otherwise certifies an empty interval. */
    void verifyArrival(TurnQueue queue) {
        if (extraction.jobs().isEmpty()) return;
        var actor = body();
        actor.travel().ifPresent(travel -> {
            var route = (TimedKnownRoute) travel.journey();
            queue.expectWake("mine", route.arrivalTick(),
                    actor.body().owner().subject().value() + "/" + route.order().ownerId().value() + "/" + route.authorityEpoch());
        });
    }

    /** One addressed mailbox turn. All reservations and resulting material
     * changes are still shared by the extraction, custody and stock owners. */
    Transition advance(SubjectId actor, long at) {
        if (reviewingMiner != null || !extraction.jobs().containsKey(actor))
            throw new IllegalStateException("unknown or reentrant mining dispatch");
        reviewingMiner = actor;
        try {
            return advance(at);
        } finally {
            reviewingMiner = null;
        }
    }

    Transition advance(long at) {
        through(at);
        if (extraction.jobs().isEmpty()) {
            if (!offer()) throw new IllegalStateException("no eligible cut, known contact, quoted tool and ready worker");
            return outcome(job().actor(), tool().owner().subject(), "ADMIT_OFFER", tick);
        }
        var actor = job().actor();
        var key = tool().owner().subject();
        var next = job().phase();
        if (next == MiningJob.Phase.ADMITTING) {
            admit();
            return outcome(actor, key, "GRANT_AND_RESERVE", tick);
        }
        if (next == MiningJob.Phase.RELEASING && authority().current().isPresent()) {
            retire();
            return outcome(actor, key, "RELEASE_GRANT", tick);
        }
        if (next == MiningJob.Phase.EFFECT) {
            var change = job().work().orElseThrow().completed().orElseThrow();
            if (change.output().filter(message -> !stock.accepted(message)).isPresent()) {
                confirmStock();
                return outcome(actor, key, "ACCRUE", tick);
            }
            if (!tool().lastWork().equals(Optional.of(change.tool()))) {
                confirmTool();
                return outcome(actor, key, "WEAR", tick);
            }
            confirmCut();
            return outcome(actor, key, "EXTRACT", tick);
        }
        if (next == MiningJob.Phase.ACKNOWLEDGE) {
            acknowledgeCut();
            return outcome(actor, key, "COLD_RECEIPT", tick);
        }
        if (update()) return outcome(actor, key, "REVIEW", tick);
        if (job().stock().filter(message -> !stock.accepted(message)).isPresent()) {
            var kind = job().stock().orElseThrow().operation().kind();
            respondStock();
            return outcome(actor, key, kind.name(), tick);
        }
        if (job().toolRequest().isPresent()) {
            var message = job().toolRequest().orElseThrow();
            if (message instanceof ColdEquipmentUse.Prepared request) transferTool(request);
            else respondTool();
            return outcome(actor, key, message.operation().kind().name(), tick);
        }
        if (job().goal().filter(point -> !body().body().location().supportingSurface().equals(point)).isPresent())
            return outcome(actor, key, "DEPART", startJourney());
        if (next == MiningJob.Phase.TAKE_TOOL || next == MiningJob.Phase.RETURN_TOOL) {
            requestTool();
            return outcome(actor, key, "LEASE_REQUEST", tick);
        }
        var work = job().work().map(MiningJob.Work::progress).filter(WorkProgress::running);
        if (work.isPresent()) return outcome(actor, key, "LABOUR", work.get().activeUntilTick());
        throw new IllegalStateException("blocked " + next + " at " + tick);
    }

    SettlementProductionPlan reconsider() {
        if (!extraction.jobs().isEmpty()) throw new IllegalStateException("one-round capture requires closed delivery");
        return map.review(economy, stock, List.copyOf(items.values()), extraction, tick);
    }

    record StationDispatch(SettlementEconomyState economy, ResourceStockState stock, List<ProductionStationOwnerState> stations,
            List<CargoDeliveryNeed> needs) {
        StationDispatch {
            stations = List.copyOf(stations);
            // Recipe inputs may arrive from immutable maps with a per-JVM iterator order.
            // Match the live requester's stable owner/id order before comparing routes.
            needs = needs.stream().sorted(Comparator.comparing((CargoDeliveryNeed need) -> need.requester().world().value())
                    .thenComparingInt(need -> need.requester().kind().wireTag())
                    .thenComparing(need -> need.requester().subject())
                    .thenComparing(CargoDeliveryNeed::id)).toList();
        }
    }

    StationDispatch resupply() {
        var next = reconsider();
        var decision = new SettlementEconomyEvent.ProductionPlanned(economy.productionAdmitted(), next).apply(economy);
        var change = new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(next.owner(),
                OwnerOperationId.Kind.RESOURCE_ALLOCATE, next.sequence()), next);
        var admitted = household.book.apply(stock, change, tick);
        if (!admitted.accepted(change)) throw new IllegalStateException("no stock acknowledgement for replacement plan");
        var recorded = new SettlementEconomyEvent.ProductionAdmitted(next.sequence()).apply(decision);
        return requests(recorded, admitted, map.stations);
    }

    StationDispatch after(CourierRun run, StationDispatch before, long now) {
        if (!run.settled()) throw new IllegalStateException("delivery receipts still open");
        if (now < tick) throw new IllegalArgumentException("delivery predates dispatch");
        tick = now;
        stock = run.stock();
        return requests(run.economy(), stock, before.stations());
    }

    private StationDispatch requests(SettlementEconomyState recorded, ResourceStockState admitted,
            List<ProductionStationOwnerState> stations) {
        var machines = new ArrayList<ProductionStationOwnerState>();
        var needs = new ArrayList<CargoDeliveryNeed>();
        for (var prior : stations) {
            var installation = prior.withdrawUnbacked(admitted.allocations())
                    .map(change -> change.apply(prior)).orElse(prior);
            var promise = StationSupplyPlanning.promisedOrder(installation, admitted);
            var state = promise.filter(order -> installation.supply().isEmpty())
                    .map(order -> installation.prepared(order).apply(installation)).orElse(installation);
            machines.add(state);
            var speed = state.supply().map(order -> StationSupplyPlanning.provisioningSpeed(map.rules,
                    map.rules.production().require(order.recipe()), map.living)).orElse(1000);
            var approach = state.station().workerStation();
            needs.addAll(StationDeliveryNeeds.read(map.rules, state, admitted, map.stores, items.values(), approach, speed, tick));
        }
        return new StationDispatch(recorded, admitted, List.copyOf(machines), List.copyOf(needs));
    }

    record CourierOffer(LogisticsOwnerState logistics, SettlementEconomyState economy, CargoDeliveryNeed need) { }

    Optional<CourierOffer> proposeDelivery(StationDispatch plan) {
        var roster = LogisticsOwnerState.fresh(map.dispatch, people.keySet());
        var offers = new TreeMap<SubjectId, LogisticsJob>();
        for (var need : plan.needs()) {
            int quantity = need.payload() instanceof CargoDeliveryNeed.Material material ? material.quantity() : 1;
            var effort = new TreeMap<SubjectId, Long>();
            for (var person : people.values()) {
                var id = person.owner().subject();
                var body = bodies.get(id);
                var worker = person.profile().orElseThrow();
                if (!OrdinaryWorkReadiness.admission(map.rules, household.view(), worker, tick).permitted()) continue;
                var candidate = CourierProposal.proposal(map, roster, plan.stock(), need, person, body, navigation, items);
                if (candidate.isEmpty()) continue;
                var proposal = candidate.orElseThrow();
                var geometry = navigation.forProfile(body.body().location().navigationProfile());
                var pickup = geometry.localPlaceBetween(map.home, proposal.returnTo(), proposal.cargo().source());
                var delivery = geometry.localPlaceBetween(map.home, proposal.cargo().source(), proposal.cargo().destination());
                var rate = ResidentWalkingPace.read(map.rules, worker, LocomotionMode.WALK);
                var duration = Math.max(1L, Math.round(Math.ceil((pickup.size() + delivery.size() - 2) / rate.blocksPerTick())));
                offers.put(id, proposal);
                effort.put(id, duration);
            }
            if (effort.isEmpty()) continue;
            var policy = map.rules.labour().entries().get(ResidentWorkKind.LOGISTICS);
            var demand = DeliveryWorkload.requests(need, Collections.min(effort.values()), 1, quantity, tick,
                    map.rules.residentLife().workTicks());
            var target = DeliveryWorkload.target(List.of(), demand, policy.targetWorkers());
            var requirement = new SettlementStaffingPort.Demand(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS,
                    target, target, policy.priority(), Set.of(), Set.of(), Optional.of(effort));
            var available = people.values().stream().map(person -> new SettlementStaffingPolicy.Worker(person.profile().orElseThrow(),
                    person.alive(), true, person.current().isEmpty(), false)).toList();
            var state = plan.economy();
            var permissions = SettlementStaffingPolicy.allocate(map.home, state.permissions(), available, List.of(requirement));
            var staffed = new SettlementEconomyEvent.Staffed(state.permissions(), state.guardTarget(), state.offerSequence(),
                    permissions, state.guardTarget()).apply(state);
            for (var id : permissions.workers(ResidentWorkKind.LOGISTICS).stream().sorted().toList()) {
                var job = offers.get(id);
                if (job == null) continue;
                var body = bodies.get(id);
                var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
                var actor = new ResourceStockColdChange.Actor(body, vacancy);
                var input = new LogisticsReview.Input(people.get(id), body, plan.stock(), staffed,
                        Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.of(job), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), false, need.materialDestination().isPresent() ? Optional.of(need) : Optional.empty(), tick, LogisticsReview.Receiving.READY, Optional.empty(), true);
                var result = LogisticsReview.review(roster, input);
                if (result.change().isPresent()) return Optional.of(new CourierOffer(result.change().get().apply(roster), staffed, need));
            }
        }
        return Optional.empty();
    }

    CourierRun dispatch(StationDispatch capture, CourierOffer proposal) {
        return new CourierRun(map, capture, proposal, people, bodies, items, authorityRules, navigation, household);
    }

    Optional<ForgeRun> readyRun(StationDispatch capture, long start) {
        var ready = capture.stations().stream().filter(machine -> machine.supply().isPresent())
                .filter(machine -> {
                    var order = machine.supply().orElseThrow();
                    int pace = StationSupplyPlanning.provisioningSpeed(map.rules, map.rules.production().require(order.recipe()), map.living);
                    return StationSupplyPlanning.approachReadyAt(map.rules, machine, capture.stock(), items.values(), pace,
                            start, List.of(), List.of()).isPresent();
                }).findFirst();
        return ready.map(port -> new ForgeRun(map, capture, people, bodies, items, authorityRules, navigation, start, household, port));
    }

    ForgeRun repair(StationDispatch capture, long start) {
        return readyRun(capture, start).orElseThrow(() -> new IllegalStateException("no ready workplace"));
    }

    StationDispatch after(ForgeRun repair, StationDispatch before, long now) {
        if (now < tick) throw new IllegalArgumentException("station publication predates its transport");
        tick = now;
        stock = repair.stock();
        var installed = before.stations().stream().map(value -> value.owner().equals(repair.station().owner())
                ? repair.station() : value).toList();
        return requests(repair.economy(), stock, installed);
    }

    TimberVisit scheduleTimber(StationDispatch current, ForestryOwnerState published, long now) {
        if (now < tick || !current.stock().equals(stock)) throw new IllegalArgumentException("stale logging input");
        return new TimberVisit(map, household, current, people, bodies, items, authorityRules, navigation, now, published);
    }

    StationDispatch afterCrops(FieldVisit visit, long now) {
        var publication = visit.dispatch();
        if (now < tick || publication.stock().revision() < stock.revision())
            throw new IllegalStateException("wheat advice predates a field publication");
        tick = now;
        stock = publication.stock();
        return requests(publication.economy(), stock, publication.stations());
    }

    MealVisit readyMeal(StationDispatch arrival, long now) {
        if (now < tick || !stock.equals(arrival.stock())) throw new IllegalStateException("stale food pickup");
        return new MealVisit(map, household, arrival, people, bodies, authorityRules, MealVisit.Access.fixed(navigation), now);
    }

    FieldVisit farm(StationDispatch acquired, long now) {
        if (now < tick || !acquired.stock().equals(stock)) throw new IllegalStateException("arrival publication not current");
        return new FieldVisit(map, household, acquired, people, bodies, items, authorityRules, navigation, now);
    }
}

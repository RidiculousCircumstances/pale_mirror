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
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** Field owner's first independent visit after a service order retires. */
final class FieldVisit {
    private final WorkshopMap map;
    private final WorkshopHousehold household;
    private List<ProductionStationOwnerState> facilities;
    private final Map<SubjectId, ResidentAuthorityState> people;
    private final Map<SubjectId, ActorBodyOwnerState> bodies;
    private final Map<SubjectId, ExactEquipmentState> tools;
    private final ResidentAuthorityRules policy;
    private final KnownPedestrianRouteKnowledge geometry;
    private SettlementEconomyState economy;
    private final ResourceStockGenesis.Source warehouse;
    private final SubjectId site;
    private SubjectId worker;
    private final SubjectId implement;
    private ResourceStockState stock;
    private CultivationOwnerState farm;
    private long tick;
    private boolean harvestDemand;
    private OwnedCropDemand.DeliveryBatch batch;

    static CultivationOwnerState plot(WorkshopMap map, SurfaceAnchor edge) {
        var id = new SubjectId("site:grain");
        var plot = new SubjectId("area:grain");
        var ground = edge.support();
        var envelope = new BlockVolume(ground.offset(-1, -1, -2), ground.offset(1, 2, 2));
        var area = new SiteUseState.Area(plot, SiteUseState.Kind.CULTIVATION, envelope, Set.of(map.home));
        var operation = new SiteUseState.Operation(area.kind(), id);
        var vacant = new LandUseOwnerState(map.owner(CanonicalOwnerId.Kind.LAND_USE, new SubjectId("land:offline")),
                new SiteUseState(0, Map.of(plot, area), Map.of()));
        var acquired = new LandUseOwnerState.Admit(map.home, Map.of(operation, Set.of(plot))).apply(vacant);
        var cells = new ArrayList<ResourceFieldLayout.Cell>();
        var soil = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
        var initial = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.CellState>();
        var conditions = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition>();
        int count = map.fieldCells;
        for (int i = 0; i < count; i++) {
            var idCell = new ResourceFieldLayout.CellId(1 + i);
            var anchor = edge.offset(0, 0, i);
            var cell = new ResourceFieldLayout.Cell(idCell, anchor.support().offset(0, 1, 0), anchor, anchor.offset(-1, 0, 0));
            cells.add(cell);
            soil.put(idCell, ResourceFieldCycle.Soil.DIRT);
            var opening = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
            initial.put(idCell, opening);
            conditions.put(idCell, ResourceFieldPhysicalSurface.Condition.of(opening));
        }
        var layout = new ResourceFieldLayout(1, 1 + count, cells, List.of());
        var declaration = new ResourceSiteDeclaration(id, map.home, new SubjectId("structure:grain"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, soil));
        var cycle = ResourceFieldCycle.restore(id, layout, 1, initial);
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, cycle);
        var columns = new HashMap<ResourceFieldLayout.ChunkColumn, CultivationSurface.Column>();
        for (var cell : cells) columns.put(ResourceFieldPhysicalSurface.chunkOf(cell),
                new CultivationSurface.Column(1, CultivationSurface.Residence.DETACHED));
        var known = new CultivationSurface(1, layout.revision(), conditions,
                Set.of(), columns, soil.keySet().stream().collect(java.util.stream.Collectors.toMap(key -> key, cycle::generation)));
        var blank = CultivationOwnerState.fresh(map.registration, map.home);
        return new CultivationOwnerState(blank.owner(), acquired.rights().revision(), acquired.rights().revision(), fields,
                acquired.rights().operations(), Optional.empty(), 0, 0, Map.of(), Map.of(id, known), 0, Map.of(), Map.of());
    }

    FieldVisit(WorkshopMap map, WorkshopHousehold household, QuarryShift.StationDispatch plan, Map<SubjectId, ResidentAuthorityState> people,
            Map<SubjectId, ActorBodyOwnerState> bodies, Map<SubjectId, ExactEquipmentState> tools,
            ResidentAuthorityRules policy, KnownPedestrianRouteKnowledge geometry, long now) {
        this.map = map;
        this.household = household;
        this.people = people;
        this.bodies = bodies;
        this.tools = tools;
        this.policy = policy;
        this.geometry = geometry;
        tick = now;
        stock = plan.stock();
        facilities = plan.stations();
        farm = plot(map, map.floor.offset(8, 0, 4));
        site = farm.fields().declarations().keySet().iterator().next();
        warehouse = map.port(map.stores.getFirst());
        var expected = FieldEquipment.requirements(farm.fields().declarations().get(site).kind());
        var input = tools.values().stream().filter(item -> item.currentItem().filter(stack -> expected.serviceable(map.rules.tools(), stack))
                .filter(stack -> stack.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(warehouse.container().id())).isPresent()
                && item.reservation().isEmpty() && !item.nativePending())
                .findFirst().orElseThrow(() -> new IllegalStateException("no field tool in accessible custody"));
        implement = input.owner().subject();
        staff(plan.economy());
    }

    private void staff(SettlementEconomyState preceding) {
        var role = ResidentWorkKind.AGRICULTURE;
        var rule = map.rules.labour().entries().get(role);
        var count = CultivationStart.staffable(farm, stock, map.rules, tools.values(), Set.of(), rule.targetWorkers(),
                state -> state.owner().equals(item().owner()));
        var need = new SettlementStaffingPort.Demand(role, HumanCapability.AGRICULTURE, count, count, rule.priority(), Set.of());
        var available = people.values().stream().map(person -> new SettlementStaffingPolicy.Worker(person.profile().orElseThrow(),
                person.alive(), OrdinaryWorkReadiness.admission(map.rules, household.view(), person.profile().orElseThrow(), tick).permitted(), person.current().isEmpty(), false)).toList();
        var permissions = SettlementStaffingPolicy.allocate(map.home, preceding.permissions(), available, List.of(need));
        economy = new SettlementEconomyEvent.Staffed(preceding.permissions(), preceding.guardTarget(), preceding.offerSequence(),
                permissions, preceding.guardTarget()).apply(preceding);
        worker = permissions.workers(role).stream().sorted().filter(value -> OrdinaryWorkReadiness.admission(map.rules, household.view(),
                people.get(value).profile().orElseThrow(), tick).permitted()).findFirst().orElseThrow();
    }

    long nextShift(long now) {
        var calendar = SettlementDailySchedule.from(map.rules.residentLife());
        while (calendar.windowAt(now) != SettlementDailySchedule.Window.WORK)
            now = calendar.nextWindowBoundaryAfter(now);
        return now;
    }

    void revisit(long now) {
        if (now < tick || !farm.jobs().isEmpty()) throw new IllegalStateException("field revisit overlaps a live job");
        tick = now;
        staff(economy);
    }

    private ActorBodyOwnerState body() { return bodies.get(worker); }
    private ResidentAuthorityState person() { return people.get(worker); }
    private ExactEquipmentState item() { return tools.get(implement); }
    private CultivationJob job() { return farm.jobs().get(worker); }
    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }
    private void move(ActorBodyOwnerEvent.Change command) {
        var initial = body();
        var operation = new ActorBodyOwnerEvent(initial.body().owner(), new UUID(4, initial.sequence() + 1), initial.sequence(), command);
        bodies.put(worker, initial.apply(operation, map.world.bounds()));
    }

    private CultivationJob offer() {
        var source = new EquipmentContainerMove.Storage(warehouse.container(), warehouse.surface(), warehouse.custody(),
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
        var arrival = EquipmentSourceAccess.pickup(source, item().item(), map.world).orElseThrow();
        var against = body().body().location();
        var view = geometry.forProfile(against.navigationProfile());
        var contacts = EquipmentSourceAccess.pickupContacts(source, arrival).stream().filter(view::clearStation).toList();
        var path = KnownPedestrianNavigation.plannedToAny(view.localPlaceRequest(map.home, against.supportingSurface(),
                contacts, PedestrianRouteExtent.COMPLETE));
        var owner = farm.owner();
        var request = new ResidentAuthorityChange.Acquire(person().owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                person().acceptedSequences().getOrDefault(owner, 0L) + 1), person().generation(), Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, farm.jobId(farm.workSequence() + 1),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.FIELD_HARVEST).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var ticket = new ResidentAuthorityState.Grant(request, request.successor());
        var claim = OwnedFieldEquipmentVisit.reserve(item(), ticket, arrival.withStation(path.getLast()),
                item().acceptedSequences().getOrDefault(owner, 0L) + 1);
        var slot = (InventoryCustody.ContainerSlot) item().item().custody();
        return new CultivationJob(request, site, CultivationJob.Phase.ADMITTING, claim,
                new CultivationJob.ToolReturn(arrival, slot), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                against.supportingSurface(), Optional.empty(), tick);
    }

    private Optional<ExactEquipmentChange> action() {
        if (job() == null || job().toolRequest().isPresent()
                || job().phase() != CultivationJob.Phase.TAKE_TOOL && job().phase() != CultivationJob.Phase.RETURN_TOOL
                || body().travel().isPresent() || !body().body().location().supportingSurface().equals(job().goal().orElseThrow())) return Optional.empty();
        boolean taking = job().phase() == CultivationJob.Phase.TAKE_TOOL;
        if (!taking && !item().item().custody().equals(new InventoryCustody.Actor(worker))) return Optional.empty();
        var slot = job().toolReturn().slot();
        if (taking && !item().item().custody().equals(slot)) return Optional.empty();
        var image = inventory();
        var store = stock.sources().containers().get(slot.containerId());
        var active = job().activeGrant(person()).orElseThrow();
        var request = OwnedFieldEquipmentVisit.coldTransfer(item(), active, job().toolClaim().operation(),
                new OwnedWorkEffect.ColdResult(body(), vacancy()), store, image, capacity(image), job().toolClaim().source(), slot.slot(),
                taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, item().acceptedSequences().get(farm.owner()) + 1);
        request.source().requireCapacity(stock.resources());
        return Optional.of(request);
    }

    private ContainerExactImage inventory() {
        var entries = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var state : tools.values()) {
            if (state.nativePending()) throw new IllegalStateException("container has an unpublished native effect");
            if (state.currentItem().map(ExactItemStack::custody).orElse(null) instanceof InventoryCustody.ContainerSlot port
                    && port.containerId().equals(map.warehouse) && entries.putIfAbsent(port.slot(), new ContainerExactImage.Entry(state.owner(), state.item())) != null)
                throw new IllegalStateException("duplicate exact custody");
        }
        return new ContainerExactImage(stock.owner(), map.warehouse, entries);
    }

    private ColdContainerCapacity capacity(ContainerExactImage current) {
        return new ColdContainerCapacity(map.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, map.home),
                stock.sources().containers().get(map.warehouse), warehouse.container().compartmentLayout(), current.slots().keySet());
    }

    private Optional<ActorContainerItemOrder> targetStore(CultivationJob task) {
        var cargo = stock.resources().accounts().get(task.cargoAccount());
        var store = stock.sources().containers().get(map.warehouse);
        if (cargo == null || cargo.lotQuantities().isEmpty() || !store.permitsCold()) return Optional.empty();
        var kind = stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind();
        var destination = new ResourceCustody.Container(map.warehouse);
        int quantity = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (!cargo.claimQuantities().isEmpty()
                || !ResourceStorageSelection.permits(warehouse.container(), map.home, kind, Set.of(ResourceStorageRole.WAREHOUSE))
                || capacity(inventory()).remaining(stock.resources(), destination, kind) < quantity) return Optional.empty();
        var station = warehouse.container().storage().orElseThrow().endpoint().station();
        geometry.localPlaceBetween(map.home, body().body().location().supportingSurface(), station);
        return Optional.of(new ActorContainerItemOrder(task.id(), worker, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination),
                        destination, Optional.empty(), kind, cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(map.warehouse), station,
                cargo.actorPresentation().orElseThrow(), task.admission().operation().sequence(), 1));
    }

    private Optional<ResourceStockColdChange.Transfer> handoff(CultivationJob task) {
        if (task.phase() != CultivationJob.Phase.DEPOSIT || body().travel().isPresent()
                || !body().body().location().supportingSurface().equals(task.delivery().orElseThrow().station())
                || !stock.sources().containers().get(map.warehouse).permitsCold()) return Optional.empty();
        var access = task.stock().filter(order -> order.request() instanceof ResourceStockChange.Borrow)
                .map(CultivationJob.Stock::access).filter(stock::accepted);
        if (access.isEmpty()) return Optional.empty();
        var kind = OwnerOperationId.Kind.RESOURCE_TRANSFER;
        var sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(farm.owner(), kind), 0L) + 1;
        return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(farm.owner(), kind, sequence),
                access.orElseThrow(), new ResourceStockColdChange.Actor(body(), vacancy()), task.delivery().orElseThrow(),
                stock.sources().containers().get(map.warehouse), Optional.of(capacity(inventory()))));
    }

    private CultivationWorkReview.Input capture() {
        var current = Optional.ofNullable(job());
        var detached = body().travel().isEmpty() ? Optional.of(new OwnedWorkEffect.ColdResult(body(), vacancy()))
                : Optional.<OwnedWorkEffect.ColdResult>empty();
        boolean permitted = OrdinaryWorkReadiness.admission(map.rules, household.view(), person().profile().orElseThrow(), tick).permitted();
        var field = farm.fields().cycle(site);
        var accepted = harvestDemand ? CultivationProductionRequests.admission(stock, farm, site, person().profile().orElseThrow(),
                item().item(), map.rules, List.copyOf(tools.values())).use().isPresent() : false;
        int quantity = batch == null ? 1 : OwnedCropDemand.dispatch(farm, stock, map.stores, ResourceSiteKind.WHEAT_FIELD, batch, worker).quantity();
        var selection = current.filter(task -> task.phase() == CultivationJob.Phase.SELECT_CELL && task.work().isEmpty()).flatMap(task ->
                field.layout().cells().stream().filter(cell -> FieldWorkDemand.allowed(field, cell.id(), accepted))
                        .filter(cell -> field.cell(cell.id()).crop() != ResourceFieldCycle.Crop.MATURE
                                || CultivationProductionRequests.admission(stock, farm, site, person().profile().orElseThrow(),
                                item().item(), map.rules, List.copyOf(tools.values())).forCell(cell.id()).use().isPresent())
                        .filter(cell -> geometry.forProfile(body().body().location().navigationProfile()).clearStation(cell.workstation()))
                        .map(cell -> field.target(cell.id())).findFirst());
        int yield = selection.filter(value -> field.cell(value.cellId()).crop() == ResourceFieldCycle.Crop.MATURE)
                .map(value -> FieldAgronomy.yield(map.world, farm.fields().declarations().get(site).kind(),
                        field.layout().requireCell(value.cellId()).crop())).orElse(0);
        var effect = Optional.<CultivationJob.Execution>empty();
        if (current.filter(task -> task.phase() == CultivationJob.Phase.WORK).isPresent() && detached.isPresent()) {
            var task = current.get();
            var work = task.work().orElseThrow();
            var accrued = work.progress().pause(tick);
            if (accrued.complete()) {
                var expected = task.transition(task.phase(), task.toolRequest(), Optional.of(work.labour(accrued)), task.stock(),
                        task.delivery(), task.release(), tick);
                var grant = task.activeGrant(person()).orElseThrow();
                effect = OwnedFieldColdWork.prepare(map.world, farm, expected, grant, item(), stock,
                        detached.orElseThrow(), CultivationJob.Source.Access.DETACHED);
            }
        }
        return new CultivationWorkReview.Input(worker, current, person(), body(), economy, Optional.of(item()), stock,
                Optional.empty(), detached, current.isEmpty() ? Optional.of(offer()) : Optional.empty(), selection, action(),
                effect, current.filter(task -> task.phase() == CultivationJob.Phase.SELECT_CELL
                        || task.phase() == CultivationJob.Phase.SELECT_STORE).flatMap(this::targetStore),
                Optional.empty(), current.flatMap(this::handoff), Optional.empty(), false,
                permitted, harvestDemand, quantity, tick, Optional.empty(), Optional.empty(), yield, List.copyOf(tools.values()));
    }

    private long depart() {
        var grant = job().activeGrant(person()).orElseThrow();
        var order = job().movementOrder().orElseThrow();
        var here = body().body().location();
        var path = geometry.forProfile(here.navigationProfile()).localPlaceBetween(map.home, here.supportingSurface(), job().goal().orElseThrow());
        var pace = ResidentWalkingPace.read(map.rules, person().profile().orElseThrow(), LocomotionMode.WALK);
        var motion = new TimedKnownRoute(order, path, tick, Math.max(1L, (long) Math.ceil(1.0 / pace.blocksPerTick())), grant.execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, motion, vacancy())));
        return motion.arrivalTick();
    }

    private void authorize(ResidentAuthorityChange request) {
        if (!policy.admits(person(), request)) throw new IllegalStateException("field controller not admitted");
        var active = new ResidentAuthorityEvent.Opened(request).apply(person());
        if (request instanceof ResidentAuthorityChange.Release) {
            if (job().stock().isPresent() || body().travel().isPresent() || item().reservation().isPresent()
                    || item().item().custody().equals(new InventoryCustody.Actor(worker)))
                throw new IllegalStateException("field release while visit has custody");
            vacancy().require(body().body());
            for (var ack : List.of(
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, farm.owner()),
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                if (!policy.admits(active, ack)) throw new IllegalStateException("foreign field checkpoint");
                active = new ResidentAuthorityEvent.Checkpointed(ack).apply(active);
            }
        }
        if (!policy.completes(active)) throw new IllegalStateException("field claim still waits for its predecessor");
        people.put(worker, new ResidentAuthorityEvent.Completed(request).apply(active));
    }

    private boolean deliver(ExactEquipmentChange action) {
        var state = item();
        if (state.lastAccepted().equals(Optional.of(action)) || state.coldUse().accepted(action)) return false;
        tools.put(implement, state.apply(action));
        if (action instanceof ColdEquipmentUse.Prepared request) {
            var storage = request.source().source();
            var op = request.source().operation();
            stock = stock.apply(new ResourceStockSourceChange.ColdHeld(storage, op, request.source()));
            var current = stock.sources().containers().get(storage.container());
            var loan = current.coldLease().orElseThrow();
            tools.put(implement, item().apply(new ColdEquipmentUse.Applied(request, loan)));
            var release = new OwnerOperationId(request.target(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, op.sequence());
            stock = stock.apply(new ResourceStockSourceChange.ColdReleased(current, release, loan));
            tools.put(implement, item().apply(new ColdEquipmentUse.Closed(request, true)));
        }
        return true;
    }

    record Publication(long tick, long wake, String action, long revision, long stockRevision, String stage, String farmer,
            String toolId, long toolRevision, int damage, boolean held, boolean reserved, boolean readyToSelect, String soil, boolean applied, String crop, long warehouseGrain, long grainInHand) { }

    private Publication event(long at, String action) {
        var carried = item().item().custody().equals(new InventoryCustody.Actor(worker));
        var kind = farm.fields().declarations().get(site).kind().resourceKind();
        var carriedGrain = job() == null ? null : stock.resources().accounts().get(job().cargoAccount());
        long inHand = carriedGrain == null ? 0 : carriedGrain.lotQuantities().entrySet().stream()
                .filter(entry -> stock.resources().lots().get(entry.getKey()).itemKind().equals(kind))
                .mapToLong(Map.Entry::getValue).sum();
        var bin = ContainerResourceAccounts.id(new ResourceCustody.Container(map.warehouse));
        long stored = stock.resources().accounts().containsKey(bin) ? stock.resources().unclaimedQuantity(bin, map.home, kind) : 0;
        return new Publication(tick, at, action, farm.revision(), stock.revision(), job() == null ? "RETIRED" : job().phase().name(), worker.value(),
                implement.value(), item().revision(), item().item().condition().damage(), carried, item().reservation().isPresent(),
                job() != null && job().phase() == CultivationJob.Phase.SELECT_CELL && job().activeGrant(person()).isPresent()
                        && carried && item().reservation().equals(Optional.of(job().toolClaim())) && job().toolRequest().isEmpty(),
                farm.fields().cycle(site).cell(farm.fields().cycle(site).layout().cells().getFirst().id()).soil().toString(),
                job() != null && job().phase() == CultivationJob.Phase.ACKNOWLEDGE,
                farm.fields().cycle(site).cell(farm.fields().cycle(site).layout().cells().getFirst().id()).crop().name(), stored, inHand);
    }

    ResourceStockState stock() { return stock; }

    QuarryShift.StationDispatch dispatch() { return new QuarryShift.StationDispatch(economy, stock, facilities, List.of()); }

    record Forecast(long tick, long missingWheat, long missingBread, int workers, int workSources,
            int claimedSources, boolean harvestAdmitted, List<String> tasks, Map<String, Long> shortages,
            int timberProcesses, long timberAdmitted) { }

    Forecast afterDelivery(QuarryShift.StationDispatch plan, long now) {
        if (tick > now || stock.revision() > plan.stock().revision() || !farm.jobs().isEmpty())
            throw new IllegalStateException("delivery snapshot precedes cultivation");
        stock = plan.stock();
        facilities = plan.stations();
        economy = plan.economy();
        return reviewFood(now);
    }

    Forecast reviewFood(long now) {
        if (!farm.jobs().isEmpty() || tick > now) throw new IllegalStateException("calendar review still has a field visit");
        var activities = household.view();
        var food = HouseholdFoodDemand.calculate(map.rules, map.living, activities, stock, now);
        var requirements = OwnedCropDemand.read(map.rules, food, Map.of());
        var ports = CultivationWorkload.receivingStores(map.rules, map.home, map.stores);
        var daily = SettlementDailySchedule.from(map.rules.residentLife());
        var work = CultivationWorkload.assess(map.world, daily, farm.fields(), map.home, map.living,
                requirements, economy.permissions(), ports, Map.of());
        var period = new SupplyPlanningWindow(Math.multiplyExact(4L, daily.dayTicks()));
        var available = tools.values().stream().filter(t -> !t.nativePending() && t.reservation().isEmpty())
                .flatMap(t -> t.currentItem().stream())
                .filter(t -> EquipmentSourceAccess.workPortAvailable(t, facilities))
                .filter(t -> t.custody() instanceof InventoryCustody.ContainerSlot slot
                        && slot.containerId().equals(warehouse.container().id())
                        && stock.sources().containers().get(slot.containerId()).available()).toList();
        var offer = FieldSupplyCapacity.quote(map.world, map.home, CultivationProductionRequests.forecastFields(farm, stock),
                work.potentialWorkers(), available, ports, Map.of(), period, Map.of(), OptionalLong.of(now));
        var continuing = Math.addExact(food.breadImmediate(), HouseholdFoodDemand.breadConsumption(map.rules, map.living, now).over(period.ticks()));
        long breadTarget = Math.max(food.breadTarget(), Math.addExact(continuing, food.breadSafety()));
        var timber = map.grove.map(forest -> {
            var receivers = new TreeMap<String, List<BlockPosition>>();
            for (var wood : map.rules.forestry().harvests())
                receivers.put(wood.outputItem(), map.stores.stream().filter(depot -> ResourceStorageSelection.permits(depot,
                        map.home, wood.outputItem(), Set.of(ResourceStorageRole.WAREHOUSE)))
                        .map(depot -> depot.storage().orElseThrow().endpoint().station().support()).toList());
            return OwnedForestrySupplyCapacity.planningCapacity(map.rules, forest, map.town.anchor(), map.living,
                    available, receivers, period, now, EquipmentWearValuation.read(map.rules, facilities.stream()
                            .map(ProductionStationOwnerState::station).toList()), Map.of());
        }).orElseGet(() -> new OwnedForestrySupplyCapacity.Capacity(List.of(), Map.of(), Map.of()));
        var processes = new ArrayList<>(offer.processes());
        processes.addAll(timber.processes());
        var proofs = new TreeMap<>(CultivationProductionRequests.witnesses(farm, stock, offer, now));
        proofs.putAll(timber.witnesses());
        var input = new OwnedProductionDemand.Input(map.rules, map.home, stock, map.stores, work.equipmentNeeds(),
                List.copyOf(tools.values()), activities, facilities, map.living, Map.of(FoodCatalog.BREAD, breadTarget), processes, now, period, timber.wearExpenses())
                .withSourceWitnesses(proofs)
                .withExpansions(offer.expansions());
        var assessed = OwnedProductionDemand.calculate(input);
        var plan = SettlementProductionPlanning.choose(map.rules, economy, stock, map.stores, input.equipment(),
                map.living, activities, facilities, List.of(), assessed, now);
        var proposal = new SettlementEconomyEvent.ProductionPlanned(economy.productionAdmitted(), plan).apply(economy);
        var request = new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(plan.owner(),
                OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan);
        var published = stock.apply(request);
        if (!published.accepted(request)) throw new IllegalStateException("unpublished crop allocation");
        economy = new SettlementEconomyEvent.ProductionAdmitted(plan.sequence()).apply(proposal);
        stock = published;
        harvestDemand = requirements.getOrDefault(ResourceSiteKind.WHEAT_FIELD, 0L) > 0;
        batch = OwnedCropDemand.deliveryBatches(map.rules, plan, food).get(ResourceSiteKind.WHEAT_FIELD);
        return new Forecast(now, food.wheatMissing(), food.breadMissing(), work.potentialWorkers().size(),
                offer.processes().size(), CultivationProductionRequests.read(stock, farm).size(),
                CultivationProductionRequests.harvestAvailable(farm, stock, site),
                plan.steps().stream().map(step -> step.recipe().toString()).toList(),
                new TreeMap<>(assessed.rawShortfalls()), timber.processes().size(),
                map.grove.stream().flatMap(forest -> TimberProductionRequests.read(stock, forest).stream())
                        .mapToLong(SourceProductionRequest::quantity).sum());
    }

    Optional<Publication> grow(long now) {
        var advance = CultivationGrowth.advance(map.world, farm, now);
        if (advance.isEmpty()) return Optional.empty();
        var boundary = advance.orElseThrow();
        farm = boundary.apply(farm);
        tick = now;
        if (boundary.cells().isEmpty()) return Optional.empty();
        return Optional.of(event(Math.addExact(now, map.world.ruleset().cadence().resourceGrowthStageInterval()), "CROP_AGE"));
    }

    Publication step(long now) {
        if (now < tick) throw new IllegalArgumentException("field clock regressed");
        tick = now;
        if (body().travel().isPresent()) {
            var expected = body().travel().orElseThrow();
            var route = (TimedKnownRoute) expected.journey();
            if (!route.arrivedBy(tick)) return event(route.arrivalTick(), "IN_TRANSIT");
            move(new ActorBodyOwnerEvent.TravelCheckpointed(expected, tick, route.indexAt(tick)));
            return event(tick, "FIELD_CONTACT");
        }
        if (job() != null && job().phase() == CultivationJob.Phase.ADMITTING && person().current().isEmpty()) {
            authorize(job().admission());
            return event(tick, "FIELD_GRANT");
        }
        if (job() != null && job().phase() == CultivationJob.Phase.EFFECT) {
            var outcome = job().work().orElseThrow().completed().orElseThrow();
            if (outcome.tool().filter(message -> item().lastWork().filter(message::equals).isEmpty()).isPresent()) {
                tools.put(implement, item().apply(outcome.tool().orElseThrow()));
                return event(tick, "FIELD_WEAR");
            }
            if (outcome.output().filter(message -> !stock.accepted(message)).isPresent()) {
                stock = stock.apply(outcome.output().get());
                return event(tick, "FIELD_OUTPUT");
            }
            var growth = CultivationGrowth.advance(map.world, farm, tick);
            if (growth.isPresent()) {
                farm = growth.orElseThrow().apply(farm);
                return event(tick, "PLANT_CLOCK");
            }
            var result = job().work().orElseThrow().outcome();
            farm = new CultivationOwnerState.CellApplied(job(), tick).apply(farm);
            return event(tick, "CELL_" + result.name());
        }
        if (job() != null && job().phase() == CultivationJob.Phase.ACKNOWLEDGE) {
            var job = job();
            var source = job.work().orElseThrow().execution().orElseThrow().source();
            if (source.access() != CultivationJob.Source.Access.DETACHED)
                throw new IllegalStateException("native field action cannot close offline");
            var release = job.stock().map(use -> new CultivationJob.Stock(new ResourceStockChange.Release(use.access().target(),
                    new OwnerOperationId(farm.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, use.access().operation().sequence() + 1), use.access())));
            var next = job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), release,
                    Optional.empty(), Optional.empty(), job.changedAt());
            farm = new CultivationOwnerState.JobChanged(worker, Optional.of(job), Optional.of(next)).apply(farm);
            return event(tick, "DETACHED_ACK");
        }
        if (job() != null && job().release().isPresent() && person().current().isPresent()) {
            authorize(job().release().orElseThrow());
            return event(tick, "FIELD_REVOKED");
        }
        if (job() != null && job().stock().filter(use -> !stock.accepted(use.request())).isPresent()) {
            var command = job().stock().orElseThrow().request();
            stock = stock.apply(command);
            return event(tick, "FIELD_STOCK_" + command.operation().kind().name());
        }
        var input = capture();
        var proposal = CultivationWorkReview.review(farm, map.rules, input);
        if (proposal.isPresent()) {
            farm = proposal.orElseThrow().apply(farm);
            return event(tick, "CULTIVATION_REVIEW");
        }
        if (job() == null) throw new IllegalStateException("field admission " + CultivationWorkReview.admission(farm, map.rules, input));
        if (job().toolRequest().filter(this::deliver).isPresent()) return event(tick, "FIELD_CUSTODY");
        if (job().goal().filter(goal -> !goal.equals(body().body().location().supportingSurface())).isPresent())
            return event(depart(), "FIELD_DEPART");
        var progress = job().work().map(CultivationJob.CellWork::progress).filter(WorkProgress::running);
        if (progress.isPresent() && progress.get().activeUntilTick() > tick)
            return event(progress.orElseThrow().activeUntilTick(), "FIELD_LABOUR");
        throw new IllegalStateException("field stalled " + job().phase());
    }
}

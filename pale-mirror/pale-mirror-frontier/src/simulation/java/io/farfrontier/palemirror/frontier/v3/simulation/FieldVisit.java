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
final class FieldVisit extends DetachedWorkVisit {
    private List<ProductionStationOwnerState> facilities;
    private SettlementEconomyState economy;
    private final SubjectId site;
    private CultivationOwnerState farm;
    private Optional<ForestryOwnerState> forest;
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
        super(map, household, plan, people, bodies, tools, policy, geometry, now);
        facilities = plan.stations();
        forest = map.grove;
        farm = map.openingField.orElseGet(() -> plot(map, map.floor.offset(8, 0, 4)));
        site = farm.fields().declarations().keySet().iterator().next();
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

    private CultivationJob job() { return farm.jobs().get(worker); }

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
        if (job() == null || !OwnedFieldEquipmentVisit.requiresTransfer(job(), item()) || body().travel().isPresent())
            return Optional.empty();
        boolean taking = job().phase() == CultivationJob.Phase.TAKE_TOOL;
        var endpoint = taking ? job().toolClaim().source() : job().toolReturn().endpoint();
        if (!body().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var slot = job().toolReturn().slot();
        if (taking && !item().item().custody().equals(slot)) return Optional.empty();
        var image = inventory();
        var store = stock.sources().containers().get(slot.containerId());
        var active = job().activeGrant(person()).orElseThrow();
        var request = OwnedFieldEquipmentVisit.coldTransfer(item(), active, job().toolClaim().operation(),
                new OwnedWorkEffect.ColdResult(body(), vacancy()), store, image, capacity(image), endpoint, slot.slot(),
                taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, item().acceptedSequences().get(farm.owner()) + 1);
        request.source().requireCapacity(stock.resources());
        return Optional.of(request);
    }

    private Optional<ResourceStockColdChange.Transfer> handoff(CultivationJob task) {
        if (task.phase() != CultivationJob.Phase.DEPOSIT) return Optional.empty();
        var loan = task.stock().filter(use -> use.request() instanceof ResourceStockChange.Borrow)
                .map(CultivationJob.Stock::access).filter(stock::accepted);
        return handoff(farm.owner(), task.delivery().orElseThrow(), loan);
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
                        || task.phase() == CultivationJob.Phase.SELECT_STORE).flatMap(job -> targetStore(job.cargoAccount(), job.id(), job.admission().operation().sequence())),
                Optional.empty(), current.flatMap(this::handoff), Optional.empty(), false,
                permitted, harvestDemand, quantity, tick, Optional.empty(), Optional.empty(), yield, List.copyOf(tools.values()));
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
            int timberProcesses, long timberAdmitted, HarvestGate fieldGate) { }

    /** Admission is the final physical permission to revisit a mature cell.
     * A process quote and a chosen downstream recipe are weaker facts. */
    record HarvestGate(String site, long fieldRevision, long economySequence, long stockRevision, long wheatDemand,
            long eligibleRipeCells, int quotedBatches, int outputPerBatch, int receivingMinimum,
            String tool, int toolDamage, int toolLimit, int serviceReserve, int usableHarvestWear,
            List<FiniteProductionCapacity.Limit> harvestWear, String admission) { }

    ForestryOwnerState knownForest() { return forest.orElseThrow(); }

    Forecast afterMeal(MealVisit visit, QuarryShift.StationDispatch prior, long now) {
        var snapshot = new QuarryShift.StationDispatch(prior.economy(), visit.stock(), prior.stations(), List.of());
        return afterDelivery(snapshot, now);
    }

    Forecast afterTimber(TimberVisit visit, long now) {
        forest = Optional.of(visit.publication());
        return afterDelivery(visit.dispatch(), now);
    }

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
        var work = map.fieldDemand(farm, economy, requirements);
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
        var timber = forest.map(state -> {
            var receivers = new TreeMap<String, List<BlockPosition>>();
            for (var wood : map.rules.forestry().harvests())
                receivers.put(wood.outputItem(), map.stores.stream().filter(depot -> ResourceStorageSelection.permits(depot,
                        map.home, wood.outputItem(), Set.of(ResourceStorageRole.WAREHOUSE)))
                        .map(depot -> depot.storage().orElseThrow().endpoint().station().support()).toList());
            return OwnedForestrySupplyCapacity.planningCapacity(map.rules, state, map.town.anchor(), map.living,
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
        var cycle = farm.fields().cycle(site);
        var qualified = cycle.layout().cells().stream().filter(cell -> cycle.cell(cell.id()).crop() == ResourceFieldCycle.Crop.MATURE
                && cycle.workAvailable(cell.id()) && !farm.fields().hasPendingCellMutation(site, cell.id())).count();
        var quote = offer.quotes().get(ResourceSiteKind.WHEAT_FIELD);
        var gate = CultivationProductionRequests.admission(stock, farm, site, person().profile().orElseThrow(),
                item().item(), map.rules, List.copyOf(tools.values()));
        var tool = item().item();
        var spec = map.rules.tools().require(tool.itemKind());
        var harvest = farm.fields().declarations().get(site).kind().crop().harvestTool();
        var boundary = new HarvestGate(site.value(), farm.revision(), plan.sequence(), stock.revision(),
                requirements.getOrDefault(ResourceSiteKind.WHEAT_FIELD, 0L), qualified,
                quote == null ? 0 : quote.process().maximumBatches(), quote == null ? 0 : quote.process().outputPerBatch(),
                batch == null ? 0 : batch.minimum(), implement.value(), tool.condition().damage(),
                tool.condition().maximumDamage(), spec.maintenanceReserve(), spec.usableWear(tool.condition(), harvest.wear()),
                quote == null ? List.of() : quote.harvestWear(), gate.reason().name());
        return new Forecast(now, food.wheatMissing(), food.breadMissing(), work.potentialWorkers().size(),
                offer.processes().size(), CultivationProductionRequests.read(stock, farm).size(),
                CultivationProductionRequests.harvestAvailable(farm, stock, site),
                plan.steps().stream().map(step -> step.recipe().toString()).toList(),
                new TreeMap<>(assessed.rawShortfalls()), timber.processes().size(),
                forest.stream().flatMap(state -> TimberProductionRequests.read(stock, state).stream())
                        .mapToLong(SourceProductionRequest::quantity).sum(), boundary);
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
            authorize(job().admission(), farm.owner(), false);
            return event(tick, "FIELD_GRANT");
        }
        if (job() != null && job().phase() == CultivationJob.Phase.EFFECT) {
            var outcome = job().work().orElseThrow().completed().orElseThrow();
            if (outcome.tool().filter(message -> item().lastWork().filter(message::equals).isEmpty()).isPresent()) {
                tools.put(implement, item().apply(outcome.tool().orElseThrow()));
                return event(tick, "FIELD_WEAR");
            }
            if (outcome.output().filter(message -> !stock.accepted(message)).isPresent()) {
                stock = household.book.apply(stock, outcome.output().get(), tick);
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
            authorize(job().release().orElseThrow(), farm.owner(), job().stock().isPresent());
            return event(tick, "FIELD_REVOKED");
        }
        if (job() != null && job().stock().filter(use -> !stock.accepted(use.request())).isPresent()) {
            var command = job().stock().orElseThrow().request();
            stock = household.book.apply(stock, command, tick);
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
            return event(depart(job().activeGrant(person()).orElseThrow(), job().movementOrder().orElseThrow(), job().goal().orElseThrow()), "FIELD_DEPART");
        var progress = job().work().map(CultivationJob.CellWork::progress).filter(WorkProgress::running);
        if (progress.isPresent() && progress.get().activeUntilTick() > tick)
            return event(progress.orElseThrow().activeUntilTick(), "FIELD_LABOUR");
        throw new IllegalStateException("field stalled " + job().phase());
    }
}

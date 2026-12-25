package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.MiningToolRenewalTest.*;

class MiningProductionContractTest {
    record MineReceipt(FungibleResourceLedger stores, ExtractionOwnerState confirmed) { }

    static MineReceipt verifyFirstJob(ResourceStockState updated, ExtractionOwnerState site, SourceProductionRequest request,
            ResidentProfile worker, List<ExactItemStack> tools, FrontierRuleset rules) {
        var selection = new MiningProductionRequests.Selection(updated, site);
        var face = selection.advance(PreparationSliceBudget.inline()).orElseThrow().getFirst();
        var admitted = selection.quotedTools(face);
        var pick = tools.stream().filter(tool -> admitted.contains(tool.id())).findFirst().orElseThrow();
        assertTrue(rules.tools().serviceable(pick, face.cell().definition().toolRequirement()));
        var deposit = face.source().deposit().site().id();
        assertEquals(Optional.of(request.use()), selection.bind(worker, pick, rules,
                deposit, face.cell().id(), face.targetCell()));
        var unrelated = tools.stream().filter(tool -> !admitted.contains(tool.id())).findFirst().orElseThrow();
        assertTrue(selection.bind(worker, unrelated, rules, deposit, face.cell().id(), face.targetCell()).isEmpty());

        var controller = site.owner();
        var actor = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, worker.id());
        var acquire = new ResidentAuthorityChange.Acquire(actor, new OwnerOperationId(controller,
                OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(), new ResidentAuthorityChange.Activity(
                        ActorActivityKind.EXTRACTION, site.jobId(site.workSequence() + 1),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var held = ExactEquipmentState.fresh(new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, pick.id()),
                pick, Map.of(controller, Set.of(ActorActivityKind.EXTRACTION)));
        var custody = (InventoryCustody.ContainerSlot) pick.custody();
        var port = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:mine"), custody.containerId(), face.cell().workstation());
        var claim = new ExactEquipmentChange.Reserve(held.owner(), new OwnerOperationId(controller,
                OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), held.revision(), pick, acquire, port);
        var work = MiningJob.prepare(face.source(), face.cell(), face.targetCell(), acquire.successor(),
                acquire.successor().activityOwnerId(), rules, 0).source(request.use());
        var job = new MiningJob(acquire, MiningJob.Phase.ADMITTING, claim, port, custody, Optional.empty(), Optional.of(work),
                Optional.empty(), Optional.empty(), face.cell().workstation(), Optional.empty(), 1, 0);
        var changed = new ExtractionOwnerState.JobChanged(worker.id(), Optional.empty(), Optional.of(job)).apply(site);
        assertTrue(new MiningProductionRequests.Selection(updated, changed).advance(PreparationSliceBudget.inline()).orElseThrow().isEmpty());
        assertEquals(MiningProductionRequests.read(updated, site), MiningProductionRequests.read(updated, changed));
        assertEquals(0, MiningProductionRequests.progress(request, updated, changed).outputItems());
        var reserved = held.apply(claim);
        assertEquals(Optional.of(claim), reserved.reservation());

        // The fixture starts the next boundary at the surveyed face with the loan picked up.
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var access = new ResourceStockChange.Borrow(updated.owner(), new OwnerOperationId(controller,
                OwnerOperationId.Kind.RESOURCE_BORROW, 1), controller, grant);
        var borrowed = updated.apply(access);
        var carried = new ExactEquipmentState(reserved.owner(), pick.withCustody(new InventoryCustody.Actor(worker.id())), 2,
                reserved.permittedUses(), reserved.acceptedSequences(), reserved.reservation(), reserved.lastAccepted(), reserved.transfer(),
                reserved.lastSettled(), reserved.meleeUse(), reserved.death(), reserved.rangedUse(), reserved.groundPickup(),
                reserved.playerToss(), reserved.groundLoss(), reserved.containerMove(), reserved.actorDrop(), reserved.coldUse(), reserved.lastWork());
        var at = work.station();
        var saved = new HashMap<BlockPosition, BlockExtraction.Block>();
        var depositState = face.source().deposit();
        for (var point : MiningSurface.footprint(depositState)) saved.put(point, new BlockExtraction.Block("minecraft:air", Map.of()));
        saved.put(at.support(), face.cell().definition().before());
        depositState.site().layout().cells().forEach(cell -> saved.put(cell.source(), cell.definition().before()));
        var source = new ExtractionOwnerState.Source(depositState, face.source().operation(), face.source().areas(),
                face.source().grants(), Optional.of(new MiningSurface(deposit, 1, saved, Set.of(), Set.of(), true)));
        var paid = work.labour(new WorkProgress(work.progress().requiredMilliWork(), work.progress().requiredMilliWork(), 10, 0, 10));
        var ready = new MiningJob(acquire, MiningJob.Phase.WORK, claim, port, custody, Optional.empty(), Optional.of(paid),
                Optional.of(access), Optional.empty(), at, Optional.empty(), 1, 10);
        var acting = new ExtractionOwnerState(controller, changed.revision(), Map.of(deposit, source),
                changed.pending(), changed.nextReviewTick(), changed.workSequence(), Map.of(worker.id(), ready));
        var physical = new CanonicalOwnerId(controller.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, worker.id());
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(at, ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var cold = new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(physical,
                ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        assertTrue(OwnedMiningWork.cold(rules, acting, ready, grant, carried, updated, cold).isEmpty());
        var execution = OwnedMiningWork.cold(rules, acting, ready, grant, carried, borrowed, cold).orElseThrow();
        var completion = OwnedMiningWork.completion(ready, execution, carried, borrowed, Optional.empty());
        var extracted = borrowed.apply(completion.output().orElseThrow());
        assertTrue(carried.apply(completion.tool()).item().condition().damage() > pick.condition().damage());
        assertEquals(1, extracted.resources().totalQuantity(HOME, request.witness().item()));
        assertEquals(0, MiningProductionRequests.progress(request, extracted, acting).outputItems());
        var effect = ready.transition(MiningJob.Phase.EFFECT, Optional.empty(), Optional.of(paid.prepare(execution).finish(completion)),
                ready.stock(), Optional.empty(), Optional.empty(), 10);
        var posted = new ExtractionOwnerState.JobChanged(worker.id(), Optional.of(ready), Optional.of(effect)).apply(acting);
        var confirmed = new ExtractionOwnerState.ChildApplied(effect, 11).apply(posted);
        for (var stage : List.of(posted, confirmed)) {
            var progress = MiningProductionRequests.progress(request, extracted, stage);
            assertEquals(1, progress.outputItems());
            assertEquals(0, progress.remainingBatches());
            assertEquals(List.of(request), MiningProductionRequests.read(extracted, stage));
            assertTrue(new MiningProductionRequests.Selection(extracted, stage).advance(PreparationSliceBudget.inline()).orElseThrow().isEmpty());
        }
        var cargo = execution.cargo().orElseThrow();
        var lot = cargo.part();
        var warehouse = extracted.resources().accounts().values().stream()
                .filter(account -> account.custody().equals(new ResourceCustody.Container(port.containerId()))).findFirst().orElseThrow();
        var unload = new ActorContainerItemOrder(ready.id(), worker.id(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(ready.cargoAccounts().getFirst(), new ResourceCustody.Actor(worker.id()), warehouse.id(),
                        warehouse.custody(), Optional.empty(), lot.itemKind(), Map.of(lot.id(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(port.containerId()), at, cargo.slot(), 2, 1);
        var stored = extracted.resources().transferActorOrderCold(unload);
        assertEquals(1, stored.accounts().get(warehouse.id()).lotQuantities().get(lot.id()));
        assertEquals(1, stored.totalQuantity(HOME, request.witness().item()));
        assertFalse(stored.accounts().containsKey(ready.cargoAccounts().getFirst()));
        assertThrows(IllegalArgumentException.class, () -> stored.transferActorOrderCold(unload));
        for (var ware : updated.resources().lots().values()) {
            assertEquals(ware, stored.lots().get(ware.id()));
        }
        return new MineReceipt(stored, ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(confirmed)));
    }

    @Test void aLaterLongVisitDoesNotPostponeAnOwnersFirstDatedStoneReceipt() {
        var person = worker();
        var offered = OwnedMiningWork.capacity(RULES, mines(2), Map.of(person.id().value(), 100_000L),
                cell -> cell.source().x() < 16 ? 500 : 30000, tool -> 0, healthyTools(), List.of(person), 0);
        var stone = offered.processes().stream().filter(p -> p.product().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        long first = stone.completionTicks(1);
        assertTrue(stone.operationTicks() > first);
        var planner = new ProductionChainAllocation(List.of(stone), Map.of(stone.product(), 0L), Map.of(), stone.labourCapacity(), Map.of(), Map.of(stone.product(), 1L));
        var timely = planner.allocateAll(List.of(new ProductionChainAllocation.Request(stone.product(), 1, first, Set.of(stone.id()), 0)));
        assertEquals(1L, timely.quantities().get(stone.product()));
        var earlier = planner.allocateAll(List.of(new ProductionChainAllocation.Request(stone.product(), 1, first - 1, Set.of(stone.id()), 0)));
        assertEquals(0L, earlier.quantities().get(stone.product()));
        var next = planner.allocateAll(List.of(new ProductionChainAllocation.Request(stone.product(), 2, first, Set.of(stone.id()), 0)));
        assertEquals(1L, next.quantities().get(stone.product()));
    }

    @Test void oneRetainedTwoSiteOrderClosesOnlyTheFinishedWorkplace() {
        var owner = mines(2, true);
        var crew = LIVING.stream().filter(person -> person.capability(HumanCapability.EXTRACTION) > 0).limit(2).toList();
        var tools = new ArrayList<>(healthyTools());
        tools.add(exactTool("pick-two", "stone_pickaxe", 100));
        tools.add(exactTool("shovel-two", "stone_shovel", 100));
        var capacity = OwnedMiningWork.capacity(RULES, owner, Map.of(crew.getFirst().id().value(), 100000L,
                crew.getLast().id().value(), 100000L), cell -> 0, requirement -> 0, tools, crew, 0);
        var quote = capacity.witnesses().values().stream().filter(value -> value.item().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        var request = SourceProductionRequest.selected(quote, 2);
        var stock = admit(owner, request);
        assertEquals(0, MiningProductionRequests.staffingTarget(OwnedStockFixtures.fresh(stock.owner(), stock.resources(),
                stock.controllers()), owner, 3));
        assertEquals(2, MiningProductionRequests.staffingTarget(stock, owner, 3));
        assertEquals(1, MiningProductionRequests.staffingTarget(stock, owner, 1));
        var first = quote.prefix(2).getFirst().key();
        var second = quote.prefix(2).getLast().key();
        assertNotEquals(first.site(), second.site());
        var partial = replace(owner, owner.sources().get(first.site()).deposit().extracted(first.cell(), 1, "test:paid-first"));
        var selected = new MiningProductionRequests.Selection(stock, partial).advance(PreparationSliceBudget.inline()).orElseThrow();
        assertEquals(List.of(second.site()), selected.stream().map(face -> face.source().deposit().site().id()).distinct().toList());
        assertEquals(1, MiningProductionRequests.staffingTarget(stock, partial, 3));
        var finished = replace(partial, owner.sources().get(second.site()).deposit().extracted(second.cell(), 1, "test:paid-second"));
        assertEquals(0, MiningProductionRequests.staffingTarget(stock, finished, 3));
    }

    @Test void selectedDevelopmentRetainsItsUnfulfilledQuantityWhileNoUndeclaredCutBecomesPhysicalWork() {
        var declared = mines(1, true); var person = worker();
        var quote = coal(OwnedMiningWork.capacity(RULES, declared, Map.of(person.id().value(), 100_000L), cell -> 0,
                requirement -> 0, healthyTools(), List.of(person), 0));
        var future = quote.named("mining-opportunity:pending-source", quote.finite());
        var request = SourceProductionRequest.selected(future, 1); var empty = ExtractionOwnerState.fresh(declared.owner());
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(admit(empty, request)));
        var progress = MiningProductionRequests.progress(request, stock, empty);
        assertEquals(1, progress.awaitingAdmission()); assertEquals(0, progress.availableBatches()); assertEquals(1, progress.remainingBatches());
        assertEquals(1L, MiningProductionRequests.constrain(List.of(request), stock, empty, Map.of(future.process(), 1L)).get(future.process()));
        assertFalse(MiningProductionRequests.needsRenewal(List.of(request), stock, empty, Map.of(future.item(), 1L)));
        assertTrue(new MiningProductionRequests.Selection(stock, empty).advance(PreparationSliceBudget.inline()).orElseThrow().isEmpty(),
                "a retained expected project cannot issue a cut from an undeclared source");
        assertEquals(0, stock.resources().totalQuantity(HOME, future.item()));
    }
    private static ResidentProfile worker() { return LIVING.stream().filter(person -> person.capability(HumanCapability.EXTRACTION) > 0).findFirst().orElseThrow(); }
    private static MiningProductionWitness coal(OwnedMiningWork.Capacity capacity) {
        return capacity.witnesses().values().stream().filter(quote -> quote.item().equals("minecraft:coal")).findFirst().orElseThrow();
    }
    private static ResourceStockState admit(ExtractionOwnerState owner, SourceProductionRequest request) {
        var stockOwner = new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var economic = new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var container = new SubjectId("container:mining-tools");
        var stock = ResourceStockState.fresh(stockOwner, FungibleResourceLedger.empty(), Map.of(owner.owner(), Set.of(ActorActivityKind.EXTRACTION)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, container))));
        var plan = new SettlementProductionPlan(economic, 1, Set.of(container), Set.of(request.witness().item()), List.of(),
                Map.of(request.witness().item(), request.quantity()), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(request));
        return stock.apply(new ResourceAllocationChanged(stockOwner, new OwnerOperationId(economic, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
    }
    private static ExtractionOwnerState replace(ExtractionOwnerState owner, ExtractionDeposit deposit) {
        var sources = new HashMap<>(owner.sources()); var before = sources.get(deposit.site().id());
        sources.put(deposit.site().id(), new ExtractionOwnerState.Source(deposit, before.operation(), before.areas(), before.grants(), Optional.empty()));
        return new ExtractionOwnerState(owner.owner(), owner.revision() + 1, sources, owner.pending(), owner.nextReviewTick(), owner.workSequence(), owner.jobs());
    }
    @Test void acceptedProjectDoesNotSwitchToANewCheaperProjectAndClearanceIsNotOreOutput() {
        var owner = mines(2, true); var person = worker(); var tools = healthyTools();
        var capacity = OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L),
                cell -> cell.source().x() < 16 ? 0 : 1000, requirement -> 0, tools, List.of(person), 0);
        var quote = coal(capacity); var request = SourceProductionRequest.selected(quote, 1); var stock = admit(owner, request);
        var selection = new MiningProductionRequests.Selection(stock, owner);
        var chosen = selection.advance(PreparationSliceBudget.inline()).orElseThrow().getFirst();
        assertEquals(new SubjectId("mine:renewal-0"), chosen.source().deposit().site().id());
        var newlyCheaper = OwnedMiningWork.candidates(RULES, owner, Map.of("minecraft:coal", 1L),
                cell -> cell.source().x() < 16 ? 1000 : 0, tools).getFirst();
        assertNotEquals(chosen.source().deposit().site().id(), newlyCheaper.source().deposit().site().id());
        var pick = tools.stream().filter(tool -> tool.itemKind().endsWith("pickaxe")).findFirst().orElseThrow();
        var shovel = tools.stream().filter(tool -> tool.itemKind().endsWith("shovel")).findFirst().orElseThrow();
        assertEquals(Set.of(pick.id()), selection.quotedTools(chosen),
                "route preparation should consider only the exact tools in the selected project, independently of depot size");
        assertEquals(Optional.of(request.use()), selection.bind(person, pick, RULES, chosen.source().deposit().site().id(), chosen.cell().id(), chosen.targetCell()));
        assertTrue(selection.bind(person, shovel, RULES, chosen.source().deposit().site().id(), chosen.cell().id(), chosen.targetCell()).isEmpty());
        var slowed = person.withCharacteristics(person.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:hungry-miner"), HumanCapability.EXTRACTION, 500))));
        var cut = quote.cuts().get(new MiningProductionWitness.Key(chosen.source().deposit().site().id(), chosen.cell().id()));
        assertTrue(MiningWorkEstimate.rate(RULES, slowed, pick, cut.material()) < cut.minimumRate());
        assertEquals(Optional.of(request.use()), selection.bind(slowed, pick, RULES, chosen.source().deposit().site().id(), chosen.cell().id(), chosen.targetCell()),
                "a slower qualified miner retains the accepted cut, tool and finite quota");
        var capabilities = new EnumMap<HumanCapability, Integer>(HumanCapability.class); capabilities.putAll(person.capabilities());
        capabilities.put(HumanCapability.EXTRACTION, 0);
        var unskilled = new ResidentProfile(person.id(), person.householdId(), person.settlementId(), person.role(), person.name(), person.birthTick(),
                person.skills(), capabilities, person.characteristics(), person.combatStyle(), person.combatProfile());
        assertTrue(selection.bind(unskilled, pick, RULES, chosen.source().deposit().site().id(), chosen.cell().id(), chosen.targetCell()).isEmpty());
        var opened = replace(owner, chosen.source().deposit().extracted(1, 1, "test:stone-cleared"));
        assertEquals(0, MiningProductionRequests.progress(request, stock, opened).outputItems(), "access coproduct is not coal production");
        var next = new MiningProductionRequests.Selection(stock, opened).advance(PreparationSliceBudget.inline()).orElseThrow().getFirst();
        assertEquals(2, next.cell().id()); assertEquals(chosen.targetCell(), next.targetCell());
        assertEquals(Set.of(shovel.id()), new MiningProductionRequests.Selection(stock, opened).quotedTools(next),
                "clearing the next cut changes the quoted tool without opening a new project");
        assertEquals(Optional.of(request.use()), new MiningProductionRequests.Selection(stock, opened)
                .bind(person, shovel, RULES, next.source().deposit().site().id(), next.cell().id(), next.targetCell()), "tool change retains the selected ore project");
    }
    @Test void externalLossIsNotProductionButLaterChangesCannotUndoProducedOre() {
        var owner = mines(1, true); var person = worker();
        var quote = coal(OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0, healthyTools(), List.of(person), 0));
        var request = SourceProductionRequest.selected(quote, 1); var stock = admit(owner, request); var target = quote.prefix(1).getFirst().key();
        var deposit = owner.sources().get(target.site()).deposit();
        var foreign = replace(owner, deposit.observe(target.cell(), 1, new BlockExtraction.Block("minecraft:air", Map.of())));
        assertEquals(1, MiningProductionRequests.progress(request, stock, foreign).remainingBatches());
        assertEquals(Optional.of(MiningProductionRequests.SupportChange.DEPLETED), MiningProductionRequests.supportChange(foreign, stock, RULES, List.of()));
        var produced = deposit.extracted(1, 1, "test:stone").extracted(2, 1, "test:soil").extracted(target.cell(), 1, "test:ore");
        var changed = replace(owner, produced.observe(target.cell(), 2, RULES.extraction().source().before()));
        assertEquals(0, MiningProductionRequests.progress(request, stock, changed).remainingBatches());
        assertEquals(1, MiningProductionRequests.progress(request, stock, changed).outputItems());
    }

    @Test void durableDepletionProtectsItsSupportUntilTheExactGeometryImageIsAdopted() {
        var before = mines(1, true);
        var source = before.sources().values().iterator().next();
        var cell = source.deposit().site().layout().require(1);
        var depleted = replace(before, source.deposit().extracted(1, 1, "test:support-removal"));
        var recovered = io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(depleted));
        assertTrue(recovered.jobs().isEmpty(), "the barrier cannot depend on a completed job remaining after recovery");
        var recoveredDeposit = recovered.sources().get(source.deposit().site().id()).deposit();
        assertEquals(Set.of(cell.source()), MiningSurface.unprojectedSupports(Optional.of(source.deposit()), recoveredDeposit));
        assertTrue(MiningSurface.unprojectedSupports(Optional.of(recoveredDeposit), recoveredDeposit).isEmpty());
        assertFalse(MiningSurface.unprojectedSupports(Optional.of(source.deposit()), recoveredDeposit).contains(cell.workstation().support()),
                "a changed source cannot withdraw an independent neighboring station");
    }
    @Test void multiItemOreCountsProductiveCutsSeparatelyFromItemsAndSurvivesStockSnapshot() {
        var owner = mines(2, true, 3); var person = worker();
        var quote = coal(OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0, healthyTools(), List.of(person), 0));
        var request = SourceProductionRequest.selected(quote, 2); var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(admit(owner, request)));
        assertEquals(request, MiningProductionRequests.read(stock, owner).getFirst());
        var target = quote.prefix(2).getFirst().key(); var deposit = owner.sources().get(target.site()).deposit();
        var one = replace(owner, deposit.extracted(1, 1, "test:stone").extracted(2, 1, "test:soil").extracted(target.cell(), 1, "test:ore"));
        var progress = MiningProductionRequests.progress(request, stock, one);
        assertEquals(1, progress.remainingBatches(), "three items do not complete two selected productive cuts"); assertEquals(3, progress.outputItems());
    }
    @Test void paidCutCannotAcquireTheSpeedOrIdentityOfANewerTool() {
        var owner = mines(1, true); var person = worker(); var source = owner.sources().values().iterator().next();
        var at = source.deposit().site().layout().require(1).workstation();
        var borrowed = exactTool("borrowed", "stone_pickaxe", 5);
        var newer = exactTool("newer", "iron_pickaxe", 100);
        var tools = List.of(borrowed, healthyTools().get(1));
        var quote = coal(OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0, tools, List.of(person), 0));
        var use = SourceProductionRequest.selected(quote, 1).use();
        var authority = new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id());
        var admission = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:retained"),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:mine"), new SubjectId("container:mining-tools"), at);
        var toolOwner = new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, borrowed.id());
        var claim = new ExactEquipmentChange.Reserve(toolOwner, new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1),
                0, borrowed, admission, endpoint);
        var work = MiningJob.prepare(source, source.deposit().site().layout().require(1), 3, admission.successor(), admission.activity().owner(), RULES, 0).source(use);
        int currentRate = MiningWorkEstimate.rate(RULES, person, borrowed, work.extraction().definition());
        assertTrue(MiningWorkEstimate.rate(RULES, person, newer, work.extraction().definition()) > currentRate);
        long half = work.progress().requiredMilliWork() / 2;
        work = work.labour(new WorkProgress(work.progress().requiredMilliWork(), half, 10, currentRate, 20));
        var job = new MiningJob(admission, MiningJob.Phase.WORK, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0),
                Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), at, Optional.empty(), 1, 10);
        var retained = new ExtractionOwnerState(owner.owner(), 1, owner.sources(), owner.pending(), 0, 1, Map.of(person.id(), job));
        var request = SourceProductionRequest.selected(quote, 1); var stock = admit(retained, request);
        var equipment = tools.stream().map(item -> ExactEquipmentState.fresh(
                new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                Map.of(owner.owner(), Set.of(ActorActivityKind.EXTRACTION)))).toList();
        var slowed = person.withCharacteristics(person.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:retained-miner"), HumanCapability.EXTRACTION, 500))));
        var observations = MiningProductionRequests.performance(request, retained, RULES, equipment, List.of(slowed));
        assertEquals(1, observations.size()); assertTrue(observations.getFirst().slower());
        assertEquals(Optional.of(MiningProductionRequests.SupportChange.PRODUCTIVE_RATE_CHANGED),
                MiningProductionRequests.supportChange(retained, stock, RULES, equipment, List.of(slowed)));
        assertTrue(MiningProductionRequests.performance(request, retained, RULES, equipment, List.of()).isEmpty(),
                "missing profile publication cannot invent a nominal actual rate");
        var nextCapacity = OwnedMiningWork.capacity(RULES, retained, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0,
                List.of(borrowed.withCustody(new InventoryCustody.Actor(person.id())), newer, healthyTools().get(1)), List.of(person), 10);
        var next = coal(nextCapacity);
        var renewed = SourceProductionRequest.selected(next, 1);
        assertNotEquals(request.id(), renewed.id());
        assertTrue(MiningProductionRequests.performance(renewed, retained, RULES, equipment, List.of(slowed)).getFirst().slower(),
                "the new exact cut explicitly continues this job's older source use");
        var cut = next.cuts().get(new MiningProductionWitness.Key(source.deposit().site().id(), 1));
        assertEquals(borrowed.id(), cut.tool(), "already admitted work cannot silently change to the fresh faster item");
        assertTrue(cut.minimumRate() <= currentRate); assertTrue(cut.workTicks() >= Math.ceilDiv(work.progress().requiredMilliWork() - half, currentRate));
        assertEquals(Optional.of(use), cut.continuation());
        var continuedStone = nextCapacity.witnesses().values().stream().filter(value -> value.item().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        var renamed = SourceProductionRequest.selected(continuedStone.named("mining-opportunity:continued-cut", continuedStone.finite()), 1);
        assertFalse(ProductionMaterialProgramme.Source.of(renewed).accepts(use), "the unfinished stone cut is not the coal output target");
        var materialSource = ProductionMaterialProgramme.Source.of(renamed);
        assertTrue(materialSource.accepts(use), "admitted capacity can continue the exact work quoted under an earlier project name");
        assertFalse(materialSource.accepts(new SourceProductionRequest.Use(new SubjectId("source-work:unselected"), use.producer(), use.process(), use.capturedAtTick())),
                "a matching process label alone does not identify selected work");
        var otherProducer = new CanonicalOwnerId(use.producer().world(), use.producer().kind(), new SubjectId("settlement:foreign"));
        assertThrows(IllegalArgumentException.class, () -> new ProductionMaterialProgramme.Source(renamed.use(),
                Set.of(new SourceProductionRequest.Use(use.id(), otherProducer, use.process(), use.capturedAtTick()))));
        var paid = work.labour(new WorkProgress(work.progress().requiredMilliWork(), work.progress().requiredMilliWork(), 10, 0, 10));
        var paidJob = job.transition(job.phase(), job.toolRequest(), Optional.of(paid), job.stock(), job.delivery(), job.release(), 10);
        var paidOwner = new ExtractionOwnerState.JobChanged(person.id(), Optional.of(job), Optional.of(paidJob)).apply(retained);
        assertTrue(MiningProductionRequests.performance(request, paidOwner, RULES, equipment, List.of(slowed)).isEmpty(),
                "already paid labour needs no speed review while its effect or cargo waits");
        var paidCapacity = OwnedMiningWork.capacity(RULES, paidOwner, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0,
                List.of(borrowed.withCustody(new InventoryCustody.Actor(person.id())), newer, healthyTools().get(1)), List.of(person), 10);
        var stone = paidCapacity.processes().stream().filter(process -> process.product().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        assertEquals(0, stone.labourTicks(1), "paid work must not be charged again to satisfy a positive-cost guard");
        var planner = new ProductionChainAllocation(List.of(stone), Map.of(stone.product(), 0L), Map.of(), stone.labourCapacity(), Map.of(), Map.of(stone.product(), 1L));
        var plan = planner.allocateAll(List.of(new ProductionChainAllocation.Request(stone.product(), 1, 1, Set.of(stone.id()), 0))).next();
        assertTrue(plan.plannedProcesses().stream().anyMatch(process -> process.process().equals(stone.id()) && process.batches() == 1));
    }
    @Test void equivalentToolSubstitutionCannotSpendAnotherCutsBackingEvenWhenAnotherToolIsLost() {
        var owner = mines(2, true); var person = worker();
        var original = coal(OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L),
                cell -> 0, requirement -> 0, healthyTools(), List.of(person), 0));
        var a = exactTool("a", "stone_pickaxe", 2); var b = exactTool("b", "stone_pickaxe", 0);
        var shovel = healthyTools().get(1);
        var cuts = new HashMap<MiningProductionWitness.Key, MiningProductionWitness.Cut>();
        original.cuts().forEach((key, cut) -> {
            var tool = cut.material().before().kind().equals("minecraft:dirt") ? shovel.id()
                    : key.site().value().endsWith("0") ? a.id() : b.id();
            cuts.put(key, new MiningProductionWitness.Cut(cut.sourceRevision(), cut.material(), tool, cut.minimumRate(),
                    cut.workTicks(), cut.travelTicks(), cut.continuation()));
        });
        var quote = new MiningProductionWitness(original.producer(), original.process(), original.item(), original.outputPerBatch(),
                original.capturedAtTick(), original.labourCapacity(), cuts, original.targets(), original.releases(), original.finite(), original.development());
        var stock = admit(owner, SourceProductionRequest.selected(quote, 2));
        var key = cuts.entrySet().stream().filter(entry -> entry.getValue().tool().equals(b.id())).map(Map.Entry::getKey).findFirst().orElseThrow();
        java.util.function.Function<ExactItemStack, ExactEquipmentState> equipment = item -> ExactEquipmentState.fresh(
                new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                Map.of(owner.owner(), Set.of(ActorActivityKind.EXTRACTION)));
        var support = new MiningToolSupport(owner, stock, RULES, List.of(equipment.apply(a), equipment.apply(b), equipment.apply(shovel)));
        assertTrue(support.impaired(), "B no longer backs its own cuts");
        assertFalse(support.allows(key, cuts.get(key), a), "B's existing deficit must not hide stealing A's promised wear");
        var spare = exactTool("a", "stone_pickaxe", 3);
        assertTrue(new MiningToolSupport(owner, stock, RULES, List.of(equipment.apply(spare), equipment.apply(b), equipment.apply(shovel)))
                .allows(key, cuts.get(key), spare), "genuinely spare A wear can advance a cut without worsening any other promise");
        // A retained substitution is now actual pending wear on A, not the
        // original B assignment. A second cut cannot spend that wear again.
        var current = cuts.keySet().stream().filter(value -> value.site().equals(key.site()) && value.cell() == 1).findFirst().orElseThrow();
        var next = cuts.keySet().stream().filter(value -> value.site().equals(key.site()) && value.cell() == 3).findFirst().orElseThrow();
        var at = owner.sources().get(current.site()).deposit().site().layout().require(current.cell()).workstation();
        var held = spare.withCustody(new InventoryCustody.Actor(person.id()));
        var authority = new CanonicalOwnerId(owner.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id());
        var admission = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:substituted"),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:mine"), new SubjectId("container:mining-tools"), at);
        var actual = equipment.apply(spare);
        var claim = new ExactEquipmentChange.Reserve(actual.owner(), new OwnerOperationId(owner.owner(), OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1),
                0, spare, admission, endpoint);
        var work = MiningJob.prepare(owner.sources().get(current.site()), owner.sources().get(current.site()).deposit().site().layout().require(1),
                3, admission.successor(), admission.activity().owner(), RULES, 0).source(SourceProductionRequest.selected(quote, 2).use());
        var job = new MiningJob(admission, MiningJob.Phase.TO_TOOL, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0),
                Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), at, Optional.empty(), 1, 0);
        var active = new ExtractionOwnerState(owner.owner(), 1, owner.sources(), owner.pending(), 0, 1, Map.of(person.id(), job));
        assertFalse(new MiningToolSupport(active, stock, RULES, List.of(actual.apply(claim), equipment.apply(b), equipment.apply(shovel)))
                .allows(next, cuts.get(next), held), "the previous substituted cut already encumbers A's spare wear");
        var faster = exactTool("a", "iron_pickaxe", 100);
        assertFalse(new MiningToolSupport(owner, stock, RULES, List.of(equipment.apply(faster), equipment.apply(b), equipment.apply(shovel)))
                .allows(key, cuts.get(key), faster), "a different tool kind is a new economic alternative, not an equivalent substitution");
    }
    @Test void forecastProductiveTimeUsesTheCapturedWorkerAndAssignedTool() {
        var owner = mines(1, true); var person = worker(); var tools = healthyTools();
        var quote = coal(OwnedMiningWork.capacity(RULES, owner, Map.of(person.id().value(), 100_000L), cell -> 0, requirement -> 0, tools, List.of(person), 0));
        long expected = 0, nominal = 0;
        for (var cut : quote.cuts().values()) {
            var tool = tools.stream().filter(item -> item.id().equals(cut.tool())).findFirst().orElseThrow();
            var definition = RULES.workCatalog().require(cut.material().before().kind(), WorkOperation.EXTRACT);
            int actualRate = ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(person, definition, RULES.workCatalog()), RULES.tools(), tool, cut.material().toolRequirement());
            var clock = WorkProgress.pending(definition.workUnits(), 0).resume(0, actualRate, 100_000);
            assertEquals(clock.activeUntilTick(), cut.workTicks()); expected += clock.activeUntilTick(); nominal += definition.workUnits();
        }
        assertNotEquals(nominal, expected, "the fixture must expose the former nominal-speed mismatch");
        assertEquals(SettlementDailySchedule.from(RULES.residentLife()).workCompletionTick(0, expected), quote.releases().getFirst().afterTicks());
    }
}

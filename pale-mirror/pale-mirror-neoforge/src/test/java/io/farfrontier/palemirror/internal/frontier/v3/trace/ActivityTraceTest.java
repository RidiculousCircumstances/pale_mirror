package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ActivityTraceTest {
    private static final ActivityTrace.Scope SCOPE = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:activity"), new SubjectId("settlement:1"));
    private static ActorExecutionId execution(ActorActivityKind kind, int id) {
        return new ActorExecutionId(new SubjectId("resident:"+id),kind,new SubjectId("activity:"+id),1);
    }
    private static ActivityTrace.Session start(Path file) throws java.io.IOException {
        return ActivityTrace.start(SCOPE,file,Duration.ofMinutes(1),1024*1024,Map.of("fixture",true));
    }
    @Test void regionalTraceRetains8192KeysAndReportsOverflow(@TempDir Path dir) throws Exception {
        try (var trace = ActivityTrace.start(SCOPE, dir.resolve("regional.jfr"), Duration.ofMinutes(1),
                16 * 1024 * 1024, Map.of())) {
            for (int i = 0; i < 8192; i++) {
                ActivityTrace.record(SCOPE, null, "field", ActivityTrace.Kind.STATE, "READY", "", "site:" + i, 1, 1, "", Map.of());
            }
            assertEquals(0L, trace.status().get("evictedKeys"));
            var events = trace.status().get("events");
            ActivityTrace.record(SCOPE, null, "field", ActivityTrace.Kind.STATE, "READY", "", "site:0", 2, 1, "", Map.of());
            assertEquals(events, trace.status().get("events"));
            ActivityTrace.record(SCOPE, null, "field", ActivityTrace.Kind.STATE, "READY", "", "site:8192", 2, 1, "", Map.of());
            assertEquals(1L, trace.status().get("evictedKeys"));
        }
    }
    @Test void anActiveTownCaptureCannotAffectUnselectedOrMissingScopes(@TempDir Path dir) throws Exception {
        var file = dir.resolve("town-scope.jfr");
        var other = new ActivityTrace.Scope(SCOPE.incarnation(), SCOPE.world(), new SubjectId("settlement:other"));
        try (var trace = start(file)) {
            assertTrue(ActivityTrace.enabled(SCOPE));
            assertFalse(ActivityTrace.enabled(other));
            assertFalse(ActivityTrace.enabled((ActivityTrace.Scope) null));
            ActivityTrace.record(null, null, "unselected", ActivityTrace.Kind.EVENT, "APPLIED", "", "", 1, 1, "", null);
            ActivityTrace.record(other, null, "unselected", ActivityTrace.Kind.EVENT, "APPLIED", "", "", 1, 1, "", null);
            CompletableFuture.runAsync(() -> assertFalse(ActivityTrace.enabled((ActivityTrace.Scope) null))).get(3, TimeUnit.SECONDS);
            ActivityTrace.record(SCOPE, null, "selected", ActivityTrace.Kind.EVENT, "APPLIED", "", "", 1, 1, "", Map.of());
        }
        var report = ActivityTraceReport.write(file);
        assertTrue(report.get("completeCapture").getAsBoolean());
        assertEquals(0, report.get("producerErrors").getAsInt());
        var events = RecordingFile.readAllEvents(file).stream()
                .filter(event -> event.getEventType().getName().equals("pale_mirror.ResidentActivity")).toList();
        assertEquals(1, events.stream().filter(event -> event.getString("component").equals("selected")).count());
        assertFalse(events.stream().anyMatch(event -> event.getString("component").equals("unselected")));
    }
    @Test void admissionReasonsAndTheirClockSurviveTheRealRecordingWithoutSerializingInternalOptionals(@TempDir Path dir) throws Exception {
        var owner = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.CULTIVATION, SCOPE.settlement());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var outside = OrdinaryWorkReadiness.workWindow(rules.residentLife(), owner, 7, 18000);
        var clock = (OwnerReviewDependency) outside.condition().orElseThrow().dependency();
        var file = dir.resolve("admission.jfr");
        try (var trace = start(file)) {
            ActivityTrace.record(SCOPE, null, "worker-admission", ActivityTrace.Kind.STATE, outside.state().name(), outside.reason(),
                    "field", 18000, 7, "", OwnerAdmissionTrace.facts(outside));
        }
        var report = ActivityTraceReport.write(file);
        assertTrue(report.get("completeCapture").getAsBoolean());
        assertEquals(0, report.get("producerErrors").getAsInt());
        var row = Files.readAllLines(Path.of(file + ".events.jsonl")).stream().map(com.google.gson.JsonParser::parseString)
                .map(com.google.gson.JsonElement::getAsJsonObject).filter(value -> value.get("component").getAsString().equals("worker-admission")).findFirst().orElseThrow();
        assertEquals("OUTSIDE_WORK_WINDOW", row.get("reason").getAsString());
        assertEquals(clock.deadline().orElseThrow(), row.getAsJsonObject("facts").get("deadline").getAsLong());
    }
    @Test void repeatedWorkOnOneSubjectCannotEraseAnotherOrderGeneration(@TempDir Path dir) throws Exception {
        var producer = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:forge"));
        var stockOwner = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SCOPE.settlement());
        var stock = ResourceStockState.fresh(stockOwner, FungibleResourceLedger.empty(), Map.of(new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.LOGISTICS, SCOPE.settlement()), Set.of(ActorActivityKind.COURIER)),
            ResourceStockSources.fresh(List.of()));
        var output = new SubjectId("item:same-repaired-axe");
        var first = new StationSupplyOrder(producer, 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), output);
        var next = new StationSupplyOrder(producer, 3, first.recipe(), 1, first.materials(), Optional.empty(), output);
        var file = dir.resolve("repeated-subject.jfr");
        try (var trace = start(file)) {
            for (var order : List.of(first, next, first)) ActivityTraceOwners.stationOrderWithdrawn(SCOPE, order, producer, order.sequence(), stock);
        }
        var report = ActivityTraceReport.write(file);
        assertEquals(2, report.getAsJsonObject("confirmedEvents").get("station-order:WITHDRAWN:STOCK_ALLOCATION_WITHDRAWN").getAsInt());
        assertEquals(1, report.get("duplicateEffects").getAsInt());
        assertEquals(0, report.get("conflictingEffects").getAsInt(), "same subject is not the same order");
    }
    @Test void causalReportFollowsSplitPortionsWithoutCreditingTransfersOrDuplicateEffectsAsFood(@TempDir Path dir) throws Exception {
        var file = dir.resolve("causal.jfr");
        try (var trace = start(file)) {
            ActivityTrace.record(SCOPE, null, "station-order", ActivityTrace.Kind.EVENT, "ADMITTED", "OWNER_COMMITTED", "batch", 1, 1, "COLD",
                    Map.of("intentKey", "intent:batch:7", "batches", 4));
            for (int part : List.of(2, 1))
                ActivityTrace.record(SCOPE, null, "resource", ActivityTrace.Kind.EVENT, "EXTRACTION_ACCRUED", "APPLIED", "harvest:" + part, 1, part, "COLD",
                        Map.of("resultKey", "result:harvest:" + part, "lot", "grain:a", "quantity", 3, "carriedQuantity", part * 3));
            for (int duplicate = 0; duplicate < 2; duplicate++)
                ActivityTrace.record(SCOPE, null, "resource", ActivityTrace.Kind.EVENT, "STATION_RECIPE", "APPLIED", "bake", 2, 2, "COLD",
                        Map.of("intentKey", "intent:batch:7", "resultKey", "result:bake", "inputs", Map.of("grain:a", 6, "grain:b", 6), "output", "bread:batch", "quantity", 4));
            ActivityTrace.record(SCOPE, null, "transfer", ActivityTrace.Kind.EVENT, "OWNER_CLOSED", "APPLIED", "move", 3, 3, "COLD",
                    Map.of("intentKey", "intent:batch:7", "resultKey", "result:move", "direction", "PLACE", "item", FoodCatalog.BREAD,
                            "quantity", 4, "lots", Map.of("bread:batch", 4)));
            for (int actor = 1; actor <= 2; actor++) {
                String consumed = "result:consume:" + actor;
                ActivityTrace.record(SCOPE, execution(ActorActivityKind.MEAL, actor), "resource-consumption", ActivityTrace.Kind.EVENT, "APPLIED", "STOCK_CONFIRMED", consumed, 4, 4, "COLD",
                        Map.of("resultKey", consumed, "lots", Map.of("bread:batch", 2)));
                ActivityTrace.record(SCOPE, execution(ActorActivityKind.MEAL, actor), "meal-consequence", ActivityTrace.Kind.EVENT, "APPLIED", "NUTRITION_APPLIED", "nutrition:" + actor, 5, 5, "COLD",
                        Map.of("resultKey", "result:nutrition:" + actor, "dependsOnResult", consumed, "satietyBefore", 0, "satietyAfter", 8));
            }
            ActivityTrace.record(SCOPE, null, "station-order", ActivityTrace.Kind.EVENT, "WITHDRAWN", "REPLACED", "old", 6, 6, "COLD",
                    Map.of("intentKey", "intent:batch:6"));
        }
        var summary = ActivityTraceReport.write(file);
        var graph = com.google.gson.JsonParser.parseString(Files.readString(Path.of(file + ".causal.json"))).getAsJsonObject();
        var edges = graph.getAsJsonArray("edges").asList().stream().map(com.google.gson.JsonElement::getAsJsonObject).toList();
        assertEquals(4, edges.stream().filter(e -> e.get("relation").getAsString().equals("PRODUCED") && e.get("to").getAsString().equals("lot/bread:batch")).mapToLong(e -> e.get("quantity").getAsLong()).sum());
        assertEquals(6, edges.stream().filter(e -> e.get("relation").getAsString().equals("PRODUCED") && e.get("to").getAsString().equals("lot/grain:a")).mapToLong(e -> e.get("quantity").getAsLong()).sum(),
                "incremental yields cannot credit cumulative carried quantities again");
        assertEquals(4, edges.stream().filter(e -> e.get("relation").getAsString().equals("CONSUMED_PORTION")).mapToLong(e -> e.get("quantity").getAsLong()).sum());
        assertEquals(2, edges.stream().filter(e -> e.get("relation").getAsString().equals("CONFIRMED_PREDECESSOR")).count());
        assertEquals(1, summary.get("duplicateEffects").getAsInt());
        assertEquals("PARTIAL", graph.get("causalCoverage").getAsString(), "initial grain and the replaced order were outside capture");
        assertTrue(graph.getAsJsonArray("missingOrigins").asList().stream().map(com.google.gson.JsonElement::getAsJsonObject)
                .noneMatch(gap -> gap.get("id").getAsString().equals("lot/grain:a")),
                "JFR read order cannot turn a captured first yield into a missing origin");
        assertTrue(graph.getAsJsonArray("missingOrigins").asList().stream().map(com.google.gson.JsonElement::getAsJsonObject)
                .anyMatch(gap -> gap.get("id").getAsString().equals("intent:batch:6")));
        assertFalse(edges.stream().anyMatch(e -> e.get("from").getAsString().equals("intent:batch:6")), "withdrawn generation cannot inherit its successor's execution");
    }
    @Test void overflowRetainsTheNewestBoundedWindowAndItsEndRatherThanLosingTheWholeReport(@TempDir Path dir) throws Exception {
        var file = dir.resolve("overflow.jfr");
        try (var trace = start(file)) {
            for (int index = 0; index < 8; index++) ActivityTrace.record(SCOPE, execution(ActorActivityKind.FIELD_HARVEST, 1),
                    "work", ActivityTrace.Kind.EVENT, "APPLIED", "", "effect:" + index, index, index, "COLD", Map.of());
        }
        var report = ActivityTraceReport.write(file, 4);
        assertEquals(10, report.get("availableEvents").getAsInt());
        assertEquals(4, report.get("events").getAsInt());
        assertTrue(report.get("eventsTruncated").getAsBoolean());
        assertFalse(report.get("containsStart").getAsBoolean());
        assertTrue(report.get("containsEnd").getAsBoolean());
        assertFalse(report.get("completeCapture").getAsBoolean());
        assertEquals(3, report.getAsJsonObject("confirmedEvents").get("work:APPLIED:").getAsInt());
        var lines = Files.readAllLines(Path.of(file + ".events.jsonl"));
        assertEquals(4, lines.size());
        var sequences = lines.stream().map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject().get("sequence").getAsLong()).sorted().toList();
        assertEquals(List.of(7L, 8L, 9L, 10L), sequences);
    }
    @Test void twoStockOwnersAcceptingOneCargoAreDistinctButRedeliveryToOneOwnerIsStillDetected(@TempDir Path dir) throws Exception {
        var buyer = SCOPE.settlement(); var seller = new SubjectId("settlement:2"); var actor = new SubjectId("resident:carrier");
        var trade = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.TRADE, buyer);
        var source = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, seller);
        var destination = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, buyer);
        var id = new SubjectId("trade:one"); var lot = new SubjectId("lot:seller");
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(trade, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, id, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var pickup = new ShipmentEndpoint.Storage(seller, new SubjectId("container:seller"), SurfaceAnchor.at(0, 63, 0), Optional.empty(), SurfaceAnchor.at(0, 63, 0));
        var receiving = new ShipmentEndpoint.Storage(buyer, new SubjectId("container:buyer"), SurfaceAnchor.at(4, 63, 0), Optional.empty(), SurfaceAnchor.at(4, 63, 0));
        var permit = new ResourceCargoPermit(id, source, destination, new ResidentAuthorityState.Grant(acquire, acquire.successor()),
                ContainerResourceAccounts.id((ResourceCustody.Container) pickup.custody()), new SubjectId("custody:carrier"),
                new ClaimAllocation(new SubjectId("claim:cargo"), id, seller, "minecraft:wheat", 3, Map.of(lot, 3), ClaimPurpose.GOODS_TRADE), pickup, receiving, Map.of(lot, new SubjectId("lot:buyer")));
        var operation = new OwnerOperationId(trade, OwnerOperationId.Kind.CARGO_ADMIT, 1);
        var from = new ResourceCargoChange.Admit(source, operation, permit, ResourceCargoChange.Role.SOURCE);
        var to = new ResourceCargoChange.Admit(destination, operation, permit, ResourceCargoChange.Role.DESTINATION);
        var file = dir.resolve("two-stocks.jfr");
        try (var trace = start(file)) { for (var request : List.of(from, to, from)) ActivityTraceOwners.stock(SCOPE, request, 1); }
        var report = ActivityTraceReport.write(file);
        assertEquals(2, report.getAsJsonObject("confirmedEvents").get("cargo-handoff:CARGO_ADMIT:ACCEPTED").getAsInt());
        assertEquals(1, report.get("duplicateEffects").getAsInt()); assertEquals(0, report.get("conflictingEffects").getAsInt());
    }
    @Test void commandConsumesNamespacedHomeBeforeOptionalRetentionArguments() throws Exception {
        var root=io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ActivityTrace.branch().build();
        var argument=(com.mojang.brigadier.tree.ArgumentCommandNode<?,?>)root.getChild("start").getChild("settlement");
        var reader=new com.mojang.brigadier.StringReader("settlement:1 120 64");
        assertEquals("settlement:1",argument.getType().parse(reader).toString());
        reader.skipWhitespace();
        assertEquals("120 64",reader.getRemaining());
        assertNotNull(argument.getCommand());
        assertNotNull(argument.getChild("minutes").getCommand());
        assertNotNull(argument.getChild("minutes").getChild("mib").getCommand());
    }
    @Test void concurrentOwnersAreFilteredByIncarnationAndHomeAndFinishKeepsTheirEffects(@TempDir Path dir) throws Exception {
        var file=dir.resolve("concurrent.jfr");
        try(var trace=start(file);var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var wrong=new ActivityTrace.Scope(UUID.randomUUID(),SCOPE.world(),SCOPE.settlement());
            var otherHome=new ActivityTrace.Scope(SCOPE.incarnation(),SCOPE.world(),new SubjectId("settlement:2"));
            ActivityTrace.record(wrong,null,"wrong",ActivityTrace.Kind.EVENT,"APPLIED","","wrong",0,0,"",Map.of());
            ActivityTrace.record(otherHome,null,"wrong",ActivityTrace.Kind.EVENT,"APPLIED","","wrong",0,0,"",Map.of());
            var a=pool.submit(()->emit(execution(ActorActivityKind.FIELD_HARVEST,1)));
            var b=pool.submit(()->emit(execution(ActorActivityKind.FORESTRY,2)));
            a.get(5,TimeUnit.SECONDS);b.get(5,TimeUnit.SECONDS);
            trace.finish();trace.finish();assertEquals(true,trace.status().get("closed"));
        }
        var report=ActivityTraceReport.write(file);
        assertTrue(report.get("completeCapture").getAsBoolean());
        assertEquals(500,report.getAsJsonObject("confirmedEvents").get("work:APPLIED:").getAsInt());
        assertEquals(502,report.get("events").getAsInt());
        assertTrue(RecordingFile.readAllEvents(file).stream().noneMatch(e->e.getEventType().getName().equals("pale_mirror.ResidentActivity") && e.getString("component").equals("wrong")));
    }
    private static void emit(ActorExecutionId execution) {
        for(int i=0;i<250;i++)ActivityTrace.record(SCOPE,execution,"work",ActivityTrace.Kind.EVENT,"APPLIED","","effect:"+i,i,i,"COLD",Map.of());
    }
    @Test void liveWindowAndRepeatedOrConflictingReceiptsCannotPretendToBeCompleteWork(@TempDir Path dir) throws Exception {
        var file=dir.resolve("effects.jfr");var execution=execution(ActorActivityKind.FIELD_HARVEST,1);
        try(var trace=start(file)) {
            ActivityTrace.record(SCOPE,execution,"job",ActivityTrace.Kind.STATE,"WORK","","job",0,1,"",Map.of());
            ActivityTrace.record(SCOPE,execution,"job",ActivityTrace.Kind.STATE,"WORK","","job",1,1,"",Map.of());
            var snapshot=ActivityTraceReport.write(trace.dump(dir.resolve("live.jfr")));
            assertFalse(snapshot.get("containsEnd").getAsBoolean());assertFalse(snapshot.get("completeCapture").getAsBoolean());
            assertEquals(0,snapshot.getAsJsonObject("confirmedEvents").size());
            for(int quantity:List.of(3,3,4))ActivityTrace.record(SCOPE,execution,"transfer",ActivityTrace.Kind.EVENT,"OWNER_CLOSED","APPLIED","operation:1",2,2,"COLD",
                    Map.of("direction","PLACE","item","minecraft:wheat","quantity",quantity));
        }
        var report=ActivityTraceReport.write(file);
        assertEquals(3,report.getAsJsonObject("confirmedPlacedItems").get("minecraft:wheat").getAsInt());
        assertEquals(2,report.get("duplicateEffects").getAsInt());assertEquals(1,report.get("conflictingEffects").getAsInt());
        assertFalse(report.get("completeCapture").getAsBoolean());
    }
    @Test void separateBurnsAtOneStationStayDistinctWhileRedeliveryOfOneBurnIsStillDetected(@TempDir Path dir) throws Exception {
        var stock = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SCOPE.settlement());
        var spec = new ProductionStationSpec(new SubjectId("station:oven"), new SubjectId("facility:oven"), new SubjectId("container:oven"), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("oven"), SurfaceAnchor.at(0, 64, 0), SurfaceAnchor.at(0, 64, 1), FacilityFacing.NORTH, 0, 1, 2);
        var producer = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, spec.id());
        var source = ResourceStockSource.fresh(stock, spec.containerId());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), spec.custody(ActorContainerItemOrder.StationPort.FUEL),
                Map.of(new SubjectId("lot:coal"), 2), Map.of());
        var first = new StationStockUse.Fuel(producer, spec, fuel, new ProductionStationFuelBurn(spec.id(), spec.containerId(), fuel.id(), 1, 0,
                "minecraft:coal", Map.of(new SubjectId("lot:coal"), 1), 1600, List.of(), 0));
        var second = new StationStockUse.Fuel(producer, spec, fuel, new ProductionStationFuelBurn(spec.id(), spec.containerId(), fuel.id(), 2, 0,
                "minecraft:coal", Map.of(new SubjectId("lot:coal"), 1), 1600, List.of(), 1600));
        var file = dir.resolve("station.jfr");
        try (var trace = start(file)) {
            for (var use : List.of(first, second, first)) {
                var request = new StationStockCold(stock, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_STATION_USE, use.burn().machineRevision()), use, source);
                ActivityTraceOwners.stock(SCOPE, request, use.burn().machineRevision());
            }
        }
        var report = ActivityTraceReport.write(file);
        assertEquals(2, report.getAsJsonObject("confirmedEvents").get("resource:STATION_FUEL:APPLIED").getAsInt());
        assertEquals(1, report.get("duplicateEffects").getAsInt()); assertEquals(0, report.get("conflictingEffects").getAsInt());
    }
    @Test void multiStationAllocationRetainsAllRequirementsWithoutOversizedDiagnosticLoss(@TempDir Path dir) throws Exception {
        var stockOwner = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SCOPE.settlement());
        var economy = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, SCOPE.settlement());
        var needs = Map.of("minecraft:wheat", 3, "minecraft:oak_log", 2, "minecraft:oak_planks", 2, "minecraft:stick", 2, "minecraft:coal", 1);
        var steps = new ArrayList<SettlementProductionPlan.Step>(); var sources = new ArrayList<ResourceStockSource>();
        for (int i = 0; i < 40; i++) {
            var container = new SubjectId("container:allocation-" + i); sources.add(ResourceStockSource.fresh(stockOwner, container));
            var producer = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:allocation-" + i));
            steps.add(new SettlementProductionPlan.Step(new SubjectId("lot:allocation-" + i), producer, new ProductionRecipe.Id("pale_mirror:bread"),
                    SettlementProductionPlan.Phase.SUPPLY, new ResourceCustody.Container(container, ContainerSectionId.INPUT), Optional.empty(),
                    needs, Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of("minecraft:wheat", 30L)));
        }
        var plan = new SettlementProductionPlan(economy, 1, Set.of(), needs.keySet(), steps, Map.of(), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var stock = ResourceStockState.fresh(stockOwner, FungibleResourceLedger.empty(),
                Map.of(new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, SCOPE.settlement()), Set.of(ActorActivityKind.PRODUCTION)), ResourceStockSources.fresh(sources))
                .apply(new ResourceAllocationChanged(stockOwner, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var file = dir.resolve("allocation.jfr");
        try (var trace = start(file)) { ActivityTraceOwners.allocation(SCOPE, stock); }
        var report = ActivityTraceReport.write(file);
        assertEquals(0, report.get("producerErrors").getAsInt()); assertTrue(report.get("completeCapture").getAsBoolean());
        var points = RecordingFile.readAllEvents(file).stream().filter(event -> event.getEventType().getName().equals("pale_mirror.ResidentActivity")
                && event.getString("component").equals("economic-allocation")).toList();
        assertEquals(40, points.stream().filter(event -> event.getString("phase").equals("STEP")).count());
        assertEquals(200, points.stream().filter(event -> event.getString("phase").equals("MATERIAL")).count());
        assertEquals(40, points.stream().filter(event -> event.getString("phase").equals("DEPENDENCY")).count());
    }
    @Test void successiveReservationAmountsAreDistinctMutationsButRedeliveryOfOneRevisionIsStillDetected(@TempDir Path dir) throws Exception {
        var stockOwner = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SCOPE.settlement());
        var economy = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, SCOPE.settlement());
        var consumer = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.TRANSPORT, SCOPE.settlement());
        var box = new SubjectId("container:rations"); var lot = new SubjectId("lot:rations");
        var place = new ResourceCustody.Container(box, ContainerSectionId.OUTPUT); var account = ContainerResourceAccounts.id(place);
        var resources = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, SCOPE.settlement(), FoodCatalog.BREAD, 6, "actual output", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, place, Map.of(lot, 6), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(stockOwner, resources, Map.of(consumer, Set.of(ActorActivityKind.GROUP_MEMBER)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, box))));
        var file = dir.resolve("rations.jfr");
        try (var trace = start(file)) {
            int sequence = 0;
            for (int count : List.of(1, 6, 0)) {
                sequence++;
                var uses = count == 0 ? List.<ResourceConsumptionCommitment>of() : List.of(new ResourceConsumptionCommitment(
                        new SubjectId("transport:one-trip"), new SubjectId("quote:chosen"), consumer, FoodCatalog.BREAD, count,
                        Set.of(place), ClaimPurpose.EXPEDITION_SUPPLY));
                var plan = new SettlementProductionPlan(economy, sequence, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                        new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), uses);
                var next = stock.apply(new ResourceAllocationChanged(stockOwner,
                        new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, sequence), plan));
                ActivityTraceOwners.consumptions(SCOPE, stock, next);
                if (sequence == 1) ActivityTraceOwners.consumptions(SCOPE, stock, next);
                stock = next;
            }
        }
        var report = ActivityTraceReport.write(file);
        assertEquals(3, report.getAsJsonObject("confirmedEvents").entrySet().stream()
                .mapToInt(entry -> entry.getValue().getAsInt()).sum(), "each new reservation amount is a distinct confirmed update");
        assertEquals(1, report.get("duplicateEffects").getAsInt());
        assertEquals(0, report.get("conflictingEffects").getAsInt());
        assertTrue(report.get("completeCapture").getAsBoolean());
    }
    @Test void diagnosticLossAndDamagedFilesAreVisibleInsteadOfAHealthySummary(@TempDir Path dir) throws Exception {
        var file=dir.resolve("loss.jfr");
        try(var trace=start(file)) {
            ActivityTrace.record(SCOPE,null,"job",ActivityTrace.Kind.STATE,"WORK","","",0,0,"",Map.of("tooLarge","x".repeat(5000)));
            ActivityTrace.record(SCOPE,null,"job",ActivityTrace.Kind.STATE,"WORK","","",1,1,"",Map.of("tooLarge","x".repeat(6000)));
            ActivityTrace.record(SCOPE,null,"capture",ActivityTrace.Kind.CAPTURE,"SAMPLE_FAILED","test","",0,0,"",Map.of());
            ActivityTrace.record(SCOPE,null,"broken-serializer",ActivityTrace.Kind.STATE,"READ","","request:bad",1,1,"",null);
            ActivityTrace.record(SCOPE,null,"sound-sibling",ActivityTrace.Kind.EVENT,"APPLIED","","request:sound",2,2,"",Map.of());
        }
        var report=ActivityTraceReport.write(file);
        assertEquals(4,report.get("producerErrors").getAsInt());assertFalse(report.get("completeCapture").getAsBoolean());
        assertEquals(0, report.get("duplicateEffects").getAsInt(), "separate observer failures are not repeated gameplay effects");
        assertEquals(0, report.get("conflictingEffects").getAsInt());
        var rows = Files.readAllLines(Path.of(file + ".events.jsonl")).stream()
                .map(com.google.gson.JsonParser::parseString).map(com.google.gson.JsonElement::getAsJsonObject).toList();
        var rejected = rows.stream().filter(row -> row.get("phase").getAsString().equals("PRODUCER_ERROR")).toList();
        assertEquals(3, rejected.size());
        assertTrue(rejected.stream().anyMatch(row -> row.getAsJsonObject("facts").get("producerComponent").getAsString().equals("job")
                && row.get("reason").getAsString().equals("FACTS_TOO_LARGE") && row.getAsJsonObject("facts").get("factCharacters").getAsInt() > 4096));
        assertTrue(rejected.stream().anyMatch(row -> row.getAsJsonObject("facts").get("producerComponent").getAsString().equals("broken-serializer")
                && row.get("reference").getAsString().equals("request:bad") && row.get("reason").getAsString().equals("SERIALIZATION_FAILED")));
        assertTrue(rows.stream().anyMatch(row -> row.get("component").getAsString().equals("sound-sibling") && row.get("phase").getAsString().equals("APPLIED")),
                "a broken producer cannot prevent the next sound observation");
        var damaged=dir.resolve("damaged.jfr");var bytes=Files.readAllBytes(file);Files.write(damaged,Arrays.copyOf(bytes,50));
        assertThrows(java.io.IOException.class,()->ActivityTraceReport.write(damaged));
        assertFalse(Files.exists(Path.of(damaged+".summary.json")));
    }
}

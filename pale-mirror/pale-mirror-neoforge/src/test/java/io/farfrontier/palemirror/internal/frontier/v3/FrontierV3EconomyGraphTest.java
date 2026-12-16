package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3EconomyGraphTest {
    @Test void aReadyFieldPartRemainsReadyWhenItsParentFailsAndSiblingHasNoOutput(@TempDir Path directory) throws Exception {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var parent = new OwnerCalculationDependency("test:field-parts", 1,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME),
                Optional.of(new CommandId("field:cell-selection")));
        var ready = new OwnerCalculationPartDependency(parent, "ready-worker");
        var failed = new OwnerCalculationPartDependency(parent, "failed-worker");
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident().id(),
                ActorActivityKind.FIELD_HARVEST, new SubjectId("field-work:graph-part"), 1);
        var selections = List.of(
                new FrontierV3OwnedFieldWork.SelectionObservation(resident().id(), execution,
                        new OwnerWait(ready, OwnerWait.ExpectedResult.CALCULATION_PART, "FIELD_CELL_SELECTION", 10), "ADVICE_READY", "FAILED", ""),
                new FrontierV3OwnedFieldWork.SelectionObservation(resident().id(), execution,
                        new OwnerWait(failed, OwnerWait.ExpectedResult.CALCULATION_PART, "FIELD_CELL_SELECTION", 10), "FAILED", "FAILED", "broken sibling"));
        var workerCalculation = new OwnerCalculationDependency(parent.process(), 2, parent.executor(), Optional.empty());
        var wait = new OwnerWait(workerCalculation, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "FIELD_WORKER_PREPARATION", 10);
        var decision = new OwnerAdmissionDecision(OwnerAdmissionDecision.State.FAILED, "PREPARATION_FAILED", Optional.of(wait), 10, Map.of());
        var worker = new FrontierV3OwnedFieldWork.AdmissionObservation("FAILED", Optional.of(wait), "admission input failed",
                decision, 0, 0, List.of(), Optional.empty(), List.of(), Optional.empty(), List.of(), Map.of());
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), input.deliveries(), Map.of(), Map.of(), Map.of(), List.of(),
                FrontierV3EconomyGraphSnapshot.EconomicExecution.EMPTY, new FrontierV3EconomyGraphSnapshot.CultivationPreparations(selections, Optional.of(worker)));
        var graph = FrontierV3EconomyGraph.build(captured);
        assertEquals("ADVICE_READY", node(graph, ready.resultKey()).observation());
        assertEquals("FAILED", node(graph, failed.resultKey()).observation());
        assertEquals("FAILED", node(graph, parent.resultKey()).observation());
        assertEquals("FAILED", node(graph, workerCalculation.resultKey()).observation());
        assertTrue(graph.nodes().stream().anyMatch(node -> node.kind().equals("FIELD_WORKER_PREPARATION")
                && node.facts().get("failure").equals("admission input failed")));
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals(ready.resultKey()) && edge.to().equals(parent.resultKey())
                && edge.relation().equals("COMPUTED_IN")));
        assertEquals(2, graph.nodes().stream().filter(node -> node.kind().equals("FIELD_CELL_SELECTION")).count());
        assertDoesNotThrow(() -> FrontierV3EconomyGraphCommands.write(directory, graph));
    }
    @Test void offWorkAdmissionWithoutJobOrCalculationStillHasItsRealClockInTheGraph(@TempDir Path directory) throws Exception {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var controller = owner(CanonicalOwnerId.Kind.CULTIVATION, HOME);
        long outside = 18000;
        var decision = OrdinaryWorkReadiness.workWindow(input.rules().residentLife(), controller, 7, outside);
        assertFalse(decision.permitted());
        var review = (OwnerReviewDependency) decision.condition().orElseThrow().dependency();
        long opening = review.deadline().orElseThrow();
        assertTrue(opening > outside);
        assertTrue(OrdinaryWorkReadiness.workWindow(input.rules().residentLife(), controller, 7, opening).permitted());
        var observation = new FrontierV3OwnedFieldWork.AdmissionObservation(decision.reason(), decision.condition(), "", decision,
                7, 9, List.of(), Optional.empty(), List.of(), Optional.empty(), List.of(), Map.of());
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), outside, input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), input.deliveries(), Map.of(), Map.of(), Map.of(), List.of(),
                FrontierV3EconomyGraphSnapshot.EconomicExecution.EMPTY, new FrontierV3EconomyGraphSnapshot.CultivationPreparations(List.of(), Optional.of(observation)));
        // No recorder and no preparation are needed to explain actual admission.
        var graph = FrontierV3EconomyGraph.build(captured);
        var gate = node(graph, "field-worker-preparation:" + HOME.value());
        assertEquals("OUTSIDE_WORK_WINDOW", gate.observation());
        assertEquals(decision.reason(), ((Map<?, ?>) gate.facts().get("decision")).get("reason"));
        var exported = JsonParser.parseString(Files.readString(FrontierV3EconomyGraphCommands.write(directory, graph))).getAsJsonObject();
        assertTrue(exported.getAsJsonArray("nodes").asList().stream().map(value -> value.getAsJsonObject())
                .anyMatch(value -> value.get("kind").getAsString().equals("FIELD_WORKER_PREPARATION")
                        && value.getAsJsonObject("facts").getAsJsonObject("decision").get("reason").getAsString().equals("OUTSIDE_WORK_WINDOW")));
        assertTrue(graph.nodes().stream().noneMatch(value -> value.kind().equals("CALCULATION_RESULT")));
        var clock = node(graph, gate.id() + "/wait/clock");
        assertEquals(opening, ((Number) clock.facts().get("atTick")).longValue());
        assertEquals("PENDING", clock.observation());
        assertEquals(OwnerAdmissionDecision.State.NOT_EVALUATED, FrontierV3OwnedFieldWork.AdmissionObservation.notObserved().decision().state());
    }
    @Test void aConsumedOwnerReplyCannotRemainTheAdmissionBlockerOrOverwriteItsIndependentGate() {
        var controller = owner(CanonicalOwnerId.Kind.CULTIVATION, HOME);
        var schedule = OrdinaryWorkReadiness.workWindow(RULES.residentLife(), controller, 7, 18000);
        var reply = new java.util.concurrent.CompletableFuture<Boolean>();
        var wait = new OwnerWait(new OwnerReplyDependency(controller, Optional.empty(), "ReviewWorks", "pekko://test/temp/reply"),
                OwnerWait.ExpectedResult.OWNER_RESPONSE, "CULTIVATION_OWNER_REPLY", 18001);
        assertEquals("OWNER_REPLY_PENDING", FrontierV3OwnedFieldWork.replyAdmission(schedule, reply, wait, 18001).reason());
        reply.complete(false);
        assertEquals("OWNER_REPLY_READY", FrontierV3OwnedFieldWork.replyAdmission(schedule, reply, wait, 18001).reason(), "ready is not pending or accepted");
        assertEquals(schedule, FrontierV3OwnedFieldWork.replyAdmission(schedule, null, wait, 18001),
                "after adoption the old address/completed future cannot remain a gate; normal off-work admission survives");
    }
    @Test void aReplyCannotBorrowTheOriginOfAConcurrentOrReplacementPreparation() {
        var executor = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME);
        var before = new OwnerCalculationDependency("test:lineage", 1, executor, Optional.empty());
        var after = new OwnerCalculationDependency("test:lineage", 2, executor, Optional.empty());
        var submitted = new OwnerPreparationOrigin(before, before);
        var concurrent = new OwnerPreparationOrigin(after, after);
        var reply = Optional.of(new OwnerWait(new OwnerReplyDependency(owner(CanonicalOwnerId.Kind.CULTIVATION, HOME),
                Optional.empty(), "ReviewWorks", "pekko://test/temp/lineage"),
                OwnerWait.ExpectedResult.OWNER_RESPONSE, "CULTIVATION_OWNER_REPLY", 10));
        assertTrue(FrontierV3OwnedFieldWork.admissionOrigin(reply, List.of(), Optional.of(concurrent)).isEmpty(),
                "existing-work commands have no new-worker origin even while another preparation runs");
        assertEquals(Optional.of(submitted), FrontierV3OwnedFieldWork.admissionOrigin(reply, List.of(submitted), Optional.of(concurrent)));
        assertEquals(Optional.of(submitted), FrontierV3OwnedFieldWork.admissionOrigin(reply, List.of(submitted), Optional.empty()),
                "retiring preparation before submission does not erase actual command lineage");
        assertTrue(FrontierV3OwnedFieldWork.admissionOrigin(reply, List.of(submitted, concurrent), Optional.of(concurrent)).isEmpty());
        assertEquals(Optional.of(concurrent), FrontierV3OwnedFieldWork.admissionOrigin(Optional.empty(), List.of(submitted), Optional.of(concurrent)));
    }
    @Test void retainedSegmentClockIsVisibleWithoutInventingDeliveryOrArrivalFromItsEndpoint() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var actor = resident().id(); var logistics = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME);
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(logistics, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:graph-travel"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var start = SurfaceAnchor.at(0, 64, 0); var end = SurfaceAnchor.at(1, 64, 0);
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(grant.execution().activityOwnerId(), actor, 1, 1,
                List.of(end), TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        var travel = new ActorBodyTravel(grant, new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, List.of(start, end), 10, 40, 1),
                new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var body = new ActorBodyState(physical, ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        for (long tick : List.of(20L, 60L)) {
            for (var retained : List.of(Optional.of(travel), Optional.<ActorBodyTravel>empty())) {
                var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), tick, input.rules(), input.bindings(),
                        List.of(new FrontierV3EconomyGraphSnapshot.Publication(physical, 0, "PUBLISHED")), input.stock(), input.stores(), input.household(), input.living(),
                        input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment(), input.deliveries(),
                        Map.of(), Map.of(), Map.of(physical, new ActorBodyOwnerState(body, Optional.empty(), retained)));
                var graph = FrontierV3EconomyGraph.build(captured); var journey = node(graph, "body-journey:" + actor.value());
                assertEquals(retained.isEmpty() ? "NO_RETAINED_JOURNEY" : tick < 50 ? "SEGMENT_CLOCK_PENDING" : "SEGMENT_CLOCK_DUE", journey.observation());
                assertEquals(retained.isPresent(), journey.facts().containsKey("arrivalTick"));
                assertTrue(journey.facts().get("arrivalMeaning").toString().contains("NOT_SERVICE_OR_PHYSICAL_HOT_ARRIVAL"));
                assertFalse(graph.edges().stream().anyMatch(edge -> edge.relation().equals("EXACT_EXECUTION_JOURNEY")), "a body clock cannot create a missing consumer job");
            }
        }
    }
    @Test void everyRetainedRequestPreparationKeepsItsActualAttemptAndFailureInsteadOfOnlyLastSelection() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var station = input.stations().getFirst();
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.INPUT, station.station().workerStation());
        var executor = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME);
        var states = new java.util.ArrayList<FrontierV3OwnedLogisticsPlanning.PreparationState>();
        for (int n = 1; n <= 2; n++) {
            var need = new CargoDeliveryNeed(station.owner(), new SubjectId("delivery:preparation-" + n), new CargoDeliveryNeed.Supply(endpoint),
                    new CargoDeliveryNeed.Material("minecraft:wheat", 3), true);
            var key = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key(executor, new CommandId("executor:preparation-" + n));
            var attempt = new OwnerCalculationDependency("test:preparation", n, executor, Optional.of(key.command()));
            var condition = new OwnerWait(attempt, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "DELIVERY_PREPARATION", 10);
            states.add(new FrontierV3OwnedLogisticsPlanning.PreparationState(need, UnitNavigationProfile.VILLAGER, key, n,
                    n == 1 ? "QUEUED_OR_COMPUTING" : "FAILED", Optional.of(condition), java.util.OptionalLong.empty(), n == 1 ? "" : "invalid captured input"));
        }
        var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.empty(), List.of(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), states);
        var workerAttempt = new OwnerCalculationDependency("test:preparation", 3, executor, Optional.of(new CommandId("executor:worker-preparation")));
        var worker = new FrontierV3OwnedProductionPlanning.PreparationState(resident().id(), workerAttempt.command().orElseThrow(), "RESULT_READY",
                Optional.of(new OwnerWait(workerAttempt, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "PRODUCTION_WORKER_PREPARATION", 11)), "");
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), deliveries,
                Map.of(), Map.of(), Map.of(), List.of(worker), new FrontierV3EconomyGraphSnapshot.EconomicExecution(List.of(economicPreparation("DOMESTIC", 1)), Optional.empty()));
        var graph = FrontierV3EconomyGraph.build(captured);
        assertEquals(2, graph.nodes().stream().filter(node -> node.kind().equals("DELIVERY_PREPARATION")).count());
        assertTrue(input.stock().orElseThrow().allocations().plan().isEmpty());
        assertTrue(graph.nodes().stream().anyMatch(node -> node.kind().equals("PREPARATION") && node.label().equals("DOMESTIC")),
                "initial economic calculation must be visible before the first stock plan is admitted");
        assertEquals("QUEUED_OR_COMPUTING", node(graph, "calculation-result:test:preparation/1").observation());
        assertEquals("FAILED", node(graph, "calculation-result:test:preparation/2").observation());
        var frontiers = (List<?>) graph.metadata().get("executionFrontier");
        assertEquals(Set.of("FAILED", "WAITING_SUPPORTED", "READY_FOR_REVIEW"), frontiers.stream().map(value -> ((Map<?, ?>) value).get("status")).collect(java.util.stream.Collectors.toSet()));
        var workerNode = graph.nodes().stream().filter(node -> node.kind().equals("WORKER_PREPARATION")).findFirst().orElseThrow();
        assertEquals("RESULT_READY", workerNode.observation());
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.to().equals(workerNode.id())
                && edge.from().equals("owner:SETTLEMENT_ACTIVITY/" + HOME.value())), "worker preparation belongs to household activity, not the logistics owner");
        assertTrue(graph.nodes().stream().anyMatch(node -> node.kind().equals("DELIVERY_REQUEST") && node.reasons().contains("NEED_PUBLICATION_NOT_CORRELATED")));
        assertTrue(graph.nodes().stream().noneMatch(node -> node.observation().equals("NO_PATH")), "an exception is not a passability result");
    }
    @Test void courierGraphUsesTheSameExactRequestResponseAndForwardedRefusalAsExecution() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var logistics = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME); var actor = resident().id();
        var acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(logistics, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:graph-courier"),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var request = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(logistics, OwnerOperationId.Kind.RESOURCE_BORROW, 1), logistics, grant);
        var later = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(logistics, OwnerOperationId.Kind.RESOURCE_BORROW, 2), logistics, grant);
        var dependency = new OwnerStockRequestDependency(request, logistics);
        var condition = new OwnerWait(dependency,
                ResourceStockResponses.expectedResult(request), "STOCK_RESPONSE", 0);
        for (var refused : List.of(Optional.<ResourceStockChange>empty(), Optional.<ResourceStockChange>of(later), Optional.<ResourceStockChange>of(request))) {
            var continuations = new FrontierV3ActivityContinuations();
            continuations.await(acquire.successor(), condition, () -> ResourceStockResponses.ready(input.stock().orElseThrow(), request, refused));
            var delivery = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.of(LogisticsOwnerState.fresh(logistics, Set.of(actor))),
                    List.of(), Optional.empty(), Optional.empty(), continuations.observations(), refused);
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 10, input.rules(), input.bindings(), input.publications(),
                    input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                    input.clinical(), input.security(), input.equipment(), delivery);
            var graph = FrontierV3EconomyGraph.build(captured); var result = node(graph, dependency.resultKey());
            assertEquals(refused.equals(Optional.of(request)) ? "REFUSED" : "WAITING_FOR_OWNER", result.observation());
            assertEquals(refused.equals(Optional.of(request)), continuations.hasReady());
            assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals(dependency.resultKey()) && edge.relation().equals("REFUSAL_FORWARDED_BY")));
        }
    }
    @Test void demandCalculationIsVisibleBeforeAnyDeliveryRequestExistsAndKeepsItsFailureIdentity() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var calculation = new OwnerCalculationDependency("process:demands", 4,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.empty());
        var future = new FrontierV3CalculationFuture<Integer>(calculation);
        var continuation = new FrontierV3PreparationContinuation();
        continuation.submitted(future, "DELIVERY_DEMANDS", 10, () -> {});
        for (boolean failed : List.of(false, true)) {
            String failure = "";
            if (failed) {
                future.completeExceptionally(new IllegalStateException("source catalogue failed"));
                failure = assertInstanceOf(FrontierV3PreparationContinuation.Result.Failed.class, continuation.read(future)).failure().description();
            }
            var actual = continuation.observation().orElseThrow();
            var preparation = new FrontierV3OwnedLogistics.DemandPreparationState(12, 10, actual.state(), Optional.of(actual.condition()), failure);
            var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.empty(), List.of(), Optional.empty(), Optional.empty(), List.of(),
                    Optional.empty(), List.of(), List.of(), Optional.of(preparation));
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(), input.bindings(), input.publications(),
                    input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                    input.clinical(), input.security(), input.equipment(), deliveries);
            var graph = FrontierV3EconomyGraph.build(captured);
            var node = graph.nodes().stream().filter(value -> value.kind().equals("DELIVERY_DEMAND_PREPARATION")).findFirst().orElseThrow();
            assertEquals(failed ? "FAILED" : "QUEUED", node.observation());
            assertEquals(12L, node.facts().get("capturedAllocationSequence"));
            assertEquals(failed ? "FAILED" : "QUEUED", node(graph, calculation.resultKey()).observation());
            assertTrue(graph.nodes().stream().noneMatch(value -> value.kind().equals("DELIVERY_REQUEST")),
                    "an uncompleted demand calculation cannot invent a request list");
            assertEquals(actual.condition(), continuation.observation().orElseThrow().condition());
        }
    }
    @Test void failedReceivingPreparationKeepsItsExactExecutionAndIsNotReportedAsUnreachable() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident().id(), ActorActivityKind.COURIER,
                new SubjectId("work:receiving-approach"), 3);
        var calculation = new OwnerCalculationDependency("process:receiving", 7,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.of(new CommandId("following:actual")));
        var future = new FrontierV3CalculationFuture<Integer>(calculation);
        var continuation = new FrontierV3PreparationContinuation();
        continuation.submitted(future, "RECEIVING_APPROACH", 10, () -> {});
        future.completeExceptionally(new IllegalStateException("input provider failed"));
        var failed = assertInstanceOf(FrontierV3PreparationContinuation.Result.Failed.class, continuation.read(future)).failure();
        var actual = new FrontierV3FollowingApproach.Observation(execution, failed.condition(), failed.state(), failed.description());
        var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.empty(), List.of(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), List.of(), List.of(actual));
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), deliveries);
        var graph = FrontierV3EconomyGraph.build(captured);
        var preparation = graph.nodes().stream().filter(value -> value.kind().equals("RECEIVING_APPROACH_PREPARATION")).findFirst().orElseThrow();
        assertEquals("FAILED", preparation.observation());
        assertTrue(preparation.facts().get("failure").toString().contains("input provider failed"));
        assertEquals(execution.toString(), preparation.facts().get("execution"));
        assertEquals("FAILED", node(graph, calculation.resultKey()).observation());
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.to().equals(preparation.id()) && edge.relation().equals("RETAINED_RECEIVING_APPROACH")));
        assertEquals(failed.condition(), continuation.observation().orElseThrow().condition(), "export does not consume the actual failed attempt");
    }
    @Test void graphProjectsActualWaitAndQueuedReviewWithoutInventingACompletedEffect(@TempDir Path directory) {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var logistics = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME);
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident().id(), ActorActivityKind.COURIER,
                new SubjectId("work:await-stock"), 1);
        var dependency = new OwnerOperationDependency(STOCK, new OwnerOperationId(logistics, OwnerOperationId.Kind.RESOURCE_TRANSFER, 3));
        var calculation = new OwnerCalculationDependency("process:test", 7,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.of(new CommandId("following:actual")));
        var ground = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 10, 10); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { throw new AssertionError("graph must not query geometry"); }
        };
        var route = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.of(ground, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(2, 63, 1));
        var inputs = new OwnerNavigationDependency(calculation,
                new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key(calculation.executor(), calculation.command().orElseThrow()), List.of(route));
        for (var condition : List.of(new OwnerWait(dependency, OwnerWait.ExpectedResult.EFFECT_TERMINAL, "STOCK_RESPONSE", 10),
                new OwnerWait(calculation, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "RECEIVING_APPROACH", 10),
                new OwnerWait(inputs, OwnerWait.ExpectedResult.PREPARATION_INPUT, "RECEIVING_APPROACH", 10),
                new OwnerWait(new OwnerResultDependency(dependency, new OwnerVersionDependency(Map.of(logistics, 0L))),
                        OwnerWait.ExpectedResult.EFFECT_TERMINAL, "STATION_EFFECT_RESULT", 10))) {
            var continuations = new FrontierV3ActivityContinuations();
            continuations.await(execution, condition, () -> false);
            for (boolean queued : List.of(false, true)) {
                if (queued) continuations.signal(execution);
                var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.empty(), List.of(), Optional.empty(), Optional.empty(), continuations.observations());
                var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(), input.bindings(), input.publications(),
                        input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                        input.clinical(), input.security(), input.equipment(), deliveries);
                var graph = FrontierV3EconomyGraph.build(captured);
                var frontier = (Map<?, ?>) ((List<?>) graph.metadata().get("executionFrontier")).getFirst();
                assertEquals(queued ? "READY_FOR_REVIEW" : "UNKNOWN", frontier.get("status"), "missing exact receipt/read is not an active-search proof");
                var waiting = graph.nodes().stream().filter(value -> value.kind().equals("CONTINUATION_WAIT")).findFirst().orElseThrow();
                assertEquals(queued ? "QUEUED_FOR_REVIEW" : "WAITING", waiting.observation());
                assertEquals(10L, waiting.facts().get("sinceTick")); assertEquals(20L, waiting.facts().get("ageTicks"));
                assertEquals(condition.expectedResult().name(), waiting.facts().get("expectedResult"));
                var expected = condition.dependency() instanceof OwnerResultDependency response ? response.result() : condition.dependency();
                var result = graph.nodes().stream().filter(value -> value.kind().equals(expected instanceof OwnerOperationDependency ? "OWNER_RESULT" : "CALCULATION_RESULT")).findFirst().orElseThrow();
                if (expected instanceof OwnerOperationDependency) {
                    assertEquals("RECEIPT_NOT_CAPTURED", result.observation(), "a queued signal is not a successful stock effect");
                    assertTrue(result.facts().get("request").toString().contains("sequence=3"));
                } else {
                    assertEquals("RESULT_NOT_CAPTURED", result.observation());
                    assertEquals(7L, result.facts().get("sequence"));
                    assertEquals("process:test", result.facts().get("process"));
                    if (condition.dependency() instanceof OwnerNavigationDependency) {
                        var read = graph.nodes().stream().filter(value -> value.kind().equals("NAVIGATION_READ")).findFirst().orElseThrow();
                        assertEquals(route.start().toString(), read.facts().get("start"));
                        assertEquals("READ_NOT_CAPTURED", read.observation());
                        assertTrue(graph.edges().stream().anyMatch(edge -> edge.to().equals(read.id()) && edge.relation().equals("AWAITS_NAVIGATION_READ")));
                    }
                }
                for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
                assertDoesNotThrow(() -> FrontierV3EconomyGraphCommands.write(directory, graph));
            }
            assertTrue(continuations.hasReady(), "export must not consume execution's pending continuation");
        }
    }
    @Test void stationGraphProjectsTheSameAlternativeFactAndClockCondition() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var station = input.stations().getFirst();
        for (long tick : List.of(11L, 12L)) for (long observedStock : List.of(-1L, 0L, 1L)) {
        var facts = new OwnerVersionDependency(Map.of(STOCK, observedStock, station.owner(), station.revision()));
        var condition = new OwnerWait(new OwnerReviewDependency(facts, OptionalLong.of(12)),
                OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE, "STATION_NATIVE_CONTACT_RECHECK", 4);
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), tick, input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), input.deliveries(), Map.of(), Map.of(station.owner(), condition));
        var graph = FrontierV3EconomyGraph.build(captured);
        var wait = node(graph, "station:" + station.owner().subject().value() + "/wait");
        assertEquals("ANY_CHANGED_PUBLICATION_OR_DEADLINE", wait.facts().get("wakeMode"));
        assertEquals("RETAINED_FOR_REVIEW", wait.observation());
        assertEquals(tick >= 12 ? "DUE" : "PENDING", node(graph, wait.id() + "/clock").observation());
        var frontier = (Map<?, ?>) ((List<?>) graph.metadata().get("executionFrontier")).getFirst();
        assertEquals(observedStock < 0 || tick >= 12 ? "READY_FOR_REVIEW" : "UNKNOWN", frontier.get("status"),
                "a proven alternative wins; otherwise a missing station publication stays unknown");
        assertFalse(((List<?>) frontier.get("missing")).isEmpty(), "missing alternative evidence stays visible even when another trigger is ready");
        if (observedStock > 0) assertTrue(((List<?>) frontier.get("missing")).contains(STOCK.toString()),
                "a captured publication older than the wait cannot confirm unchanged inputs");
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals(wait.id()) && edge.relation().equals("ALTERNATIVE_PUBLICATION")));
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals(wait.id()) && edge.relation().equals("ALTERNATIVE_CLOCK")));
        for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
        }
    }
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:economy-graph"), 140);
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final UUID INCARNATION = UUID.randomUUID();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(BOOTSTRAP.worldId(), kind, id); }
    private static final CanonicalOwnerId HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId ECONOMY = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    private static ResidentProfile resident() { return HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0); }
    private static ProductionStationOwnerState station(String name, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name),
                ProductionEquipment.BENCH, capability, new ProductionStationSpec.WorkplaceId(name), new SurfaceAnchor(new BlockPosition(0, 64, 0)), new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:graph")), INCARNATION, 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private static FrontierV3EconomyGraphSnapshot snapshot(boolean published, ResourceCustody custody, List<ContainerRecord> stores) {
        var person = resident(); var wheat = new SubjectId("lot:grain"); var coal = new SubjectId("lot:coal"); var account = new SubjectId("custody:inputs");
        var resources = new FungibleResourceLedger(Map.of(wheat, new ResourceLot(wheat, HOME, "minecraft:wheat", 3, "finite-input", List.of()),
                coal, new ResourceLot(coal, HOME, "minecraft:coal", 64, "finite-input", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, custody, Map.of(wheat, 3, coal, 64), Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, resources, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var bakery = station("bakery", ProductionStationSpec.Capability.BAKING);
        var smelter = station("smelter", ProductionStationSpec.Capability.SMELTING);
        return new FrontierV3EconomyGraphSnapshot(INCARNATION, BOOTSTRAP.worldId(), HOME, 0, RULES,
                List.of(new FrontierV3ResidentEconomy.Binding(HOUSE, Set.of(BakeryRecipes.BREAD)), new FrontierV3ResidentEconomy.Binding(bakery.owner(), Set.of()),
                        new FrontierV3ResidentEconomy.Binding(smelter.owner(), Set.of())),
                List.of(new FrontierV3EconomyGraphSnapshot.Publication(STOCK, published ? 0 : -1, published ? "PUBLISHED" : "PENDING")),
                published ? Optional.of(stock) : Optional.empty(), stores,
                published ? Optional.of(SettlementActivityState.fresh(HOUSE, List.of(person.id()), RULES.residentLife())) : Optional.empty(), List.of(person),
                published ? Optional.of(new SettlementEconomyState(ECONOMY, 0, new ResidentWorkPermissions(
                    Map.of(ResidentWorkKind.PRODUCTION, Set.of(person.id()), ResidentWorkKind.GUARD, Set.of(person.id()))),
                    1, 0, Optional.empty(), Optional.empty())) : Optional.empty(),
                List.of(bakery, smelter), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                published ? Optional.of(GuardRecruitmentState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), RULES)) : Optional.empty(), List.of());
    }
    private static FrontierV3EconomyGraph.Node node(FrontierV3EconomyGraph.Graph graph, String id) {
        return graph.nodes().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
    }
    private static FrontierV3OwnedProductionAllocation.PreparationState economicPreparation(String scope, long sequence) {
        var future = new FrontierV3CalculationFuture<Integer>(new OwnerCalculationDependency("test:economic-preparation", sequence,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.empty()));
        var continuation = new FrontierV3PreparationContinuation(); continuation.submitted(future, "ECONOMIC_" + scope, 20, () -> {});
        var observed = continuation.observation().orElseThrow();
        return new FrontierV3OwnedProductionAllocation.PreparationState(scope, 0, 20, observed.condition(), observed.state(), "", true, "");
    }
    private static ContainerRecord store(SubjectId id) {
        var at = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        return ContainerRecord.storage(id, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, id, at, Optional.empty(), at), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
    }
    @Test void admittedPreparationIsJoinedWithoutInventingStationProgressOrCallingAQueuedHandoffBroken() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var bakery = input.stations().getFirst();
        var order = new StationSupplyOrder(bakery.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:graph-bread"));
        var step = new SettlementProductionPlan.Step(order.output(), bakery.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                bakery.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(bakery.station().custody(ActorContainerItemOrder.StationPort.FUEL)),
                order.materials(), Optional.of(order), Map.of("minecraft:coal", 1L), Optional.of("minecraft:coal"), 1, 0, Map.of());
        var plan = new SettlementProductionPlan(ECONOMY, 1, Set.of(), Set.of("minecraft:wheat", "minecraft:coal", FoodCatalog.BREAD), List.of(step), Map.of(),
                List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(FoodCatalog.BREAD, 1L),
                List.of(new SettlementProductionPlan.Allocation(order.output(), true, Map.of(), Map.of())));
        var stock = input.stock().orElseThrow().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        String commitment = "production-plan:1/" + bakery.owner().subject().value() + "/" + order.output().value();
        for (int publication = 0; publication < 3; publication++) {
            var stations = publication == 2 ? List.<ProductionStationOwnerState>of()
                    : List.of(publication == 1 ? bakery.prepared(order).apply(bakery) : bakery);
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(),
                    input.bindings(), input.publications(), Optional.of(stock), input.stores(), input.household(), input.living(), input.staffing(), stations,
                    input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment());
            var graph = FrontierV3EconomyGraph.build(captured); var observed = node(graph, commitment);
            assertEquals(publication == 2 ? "UNKNOWN" : publication == 1 ? "PREPARATION_PUBLISHED" : "PREPARATION_AUTHORIZED_AWAITING_PUBLICATION", observed.observation());
            assertEquals(false, observed.facts().get("historicalProgressProven"));
            assertEquals(true, observed.facts().get("admittedPreparation"));
            assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals("item:minecraft:wheat") && edge.to().equals(commitment) && edge.quantity() == 3));
            assertEquals(stock, captured.stock().orElseThrow(), "inspection cannot change the accepted resource state");
        }
    }

    @Test void exhaustedSourceWaitFollowsTheAdmittedRequestThenMovesToStockAndDisappearsAfterRenewal(@TempDir Path directory) {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var source = owner(CanonicalOwnerId.Kind.CULTIVATION, HOME);
        var fields = new CultivationOwnerState(source, 1, 0, new ResourceSiteState(Map.of(), Map.of(), Map.of()), Map.of(),
                Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(ResourceSiteKind.WHEAT_FIELD, 3L), Map.of(ResourceSiteKind.WHEAT_FIELD, 3L));
        var capacity = new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity(Map.of("tool:test", 6L),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(6, 6)));
        java.util.function.LongFunction<SourceProductionRequest> request = before -> SourceProductionRequest.selected(new CultivationProductionWitness(
                source, ResourceSiteKind.WHEAT_FIELD, before + 1, before, before, Map.of(new SubjectId("site:previous-field"), 0L), 1000,
                Map.of(resident().id().value(), 1000L), List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(1, 6)),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(6, 6)), capacity,
                capacity.requirements().getFirst().cumulative(), List.of()), before == 0 ? 3 : 6);
        var exhausted = request.apply(0); var renewed = request.apply(3);
        java.util.function.BiFunction<Long, SourceProductionRequest, SettlementProductionPlan> plan = (sequence, selected) -> new SettlementProductionPlan(
                ECONOMY, sequence, Set.of(), Set.of("minecraft:wheat"), List.of(), Map.of("minecraft:wheat", 3L), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of("minecraft:wheat", 3L),
                List.of(), List.of(), List.of(), List.of(selected));
        var first = plan.apply(1L, exhausted); var next = plan.apply(2L, renewed);
        var firstStock = input.stock().orElseThrow().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), first));
        var nextStock = firstStock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), next));
        var preparation = new FrontierV3EconomyGraphSnapshot.EconomicExecution(
                List.of(economicPreparation("DOMESTIC", 1), economicPreparation("PORTFOLIO", 2)), Optional.empty());
        var imports = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(
                Map.of("minecraft:wheat", new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Demand(1000, 0, 0, 0, 24000, Set.of(), Optional.empty())),
                Map.of(), Map.of("minecraft:wheat", 1000L),
                Map.of("minecraft:wheat", 1000L), Map.of(), Optional.empty());
        var imported = new SettlementProductionPlan(ECONOMY, 1, Set.of(), Set.of("minecraft:wheat"), List.of(), Map.of(), List.of(), imports,
                Map.of("minecraft:wheat", 3L), List.of(), List.of(), List.of(), List.of(exhausted));
        var staleEconomicStock = firstStock.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), plan.apply(2L, exhausted)));
        for (int stage = 0; stage < 6; stage++) {
            final int observedStage = stage;
            var stock = stage == 5 ? staleEconomicStock : stage == 2 ? nextStock : stage == 4 ? input.stock().orElseThrow().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), imported)) : firstStock;
            var economicPlan = stage == 4 ? imported : stage == 0 || stage == 3 || stage == 5 ? first : next;
            var living = stage == 4 ? BOOTSTRAP.settlements().getFirst().residents().stream().map(person -> HumanPopulation.initialProfile(BOOTSTRAP, person, 0)).toList() : input.living();
            var household = stage == 4 ? Optional.of(new SettlementActivityState(HOUSE, 0, living.stream().collect(java.util.stream.Collectors.toMap(
                    ResidentProfile::id, person -> new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(30, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty()))), Optional.empty()))
                        : input.household();
            if (stage == 4) {
                var need = HouseholdFoodDemand.calculate(RULES, living, household.orElseThrow(), stock, 30);
                assertTrue(need.wheatMissing() > 0); assertEquals(0, need.wheatSafety(), "reserve import does not replace an immediate food safety need");
            }
            var economy = new SettlementEconomyState(ECONOMY, 1, input.staffing().orElseThrow().permissions(), 0, 0,
                    Optional.empty(), Optional.empty(), Optional.of(economicPlan), economicPlan.sequence());
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), 30, input.rules(),
                    input.bindings(), input.publications(), Optional.of(stock), input.stores(), household, living, Optional.of(economy), input.stations(),
                    stage == 3 ? Optional.empty() : Optional.of(fields), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment(), input.deliveries(),
                    Map.of(), Map.of(), Map.of(), List.of(), preparation);
            var graph = FrontierV3EconomyGraph.build(captured);
            assertEquals(1, graph.nodes().stream().filter(value -> value.kind().equals("SOURCE_COMMITMENT")).count(),
                    "one accepted crop request must have one identity, including when the execution publication is missing");
            assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals("source-request:" + (observedStage == 2 ? renewed : exhausted).id().value())
                    && edge.relation().equals("EXECUTION_SOURCE") && edge.to().equals("source:field:WHEAT_FIELD")));
            var waits = graph.nodes().stream().filter(value -> value.kind().equals("DEPENDENCY_WAIT")).toList();
            if (stage == 5) {
                assertEquals(1, waits.size()); assertEquals("UNKNOWN", waits.getFirst().observation());
                assertFalse(waits.getFirst().facts().containsKey("awaitedOwner"), "an older economic image cannot identify the next responsible boundary");
            } else if (stage >= 2) assertTrue(waits.isEmpty(), "new quota or unknown source facts cannot inherit the old exhausted-quota explanation");
            else {
                assertEquals(1, waits.size()); var waiting = waits.getFirst();
                assertEquals(stage == 0 ? "WAITING_ECONOMIC_DECISION" : "WAITING_STOCK_ADMISSION", waiting.observation());
                assertEquals(false, waiting.facts().get("waitAgeKnown"));
                assertEquals(List.of(exhausted.id().value()), waiting.facts().get("requestIds"));
                assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals(waiting.id()) && edge.relation().equals("AWAITED_OWNER")
                        && edge.to().contains(observedStage == 0 ? "SETTLEMENT_ECONOMY" : "RESOURCE_CUSTODY")));
                assertEquals(stage == 0, graph.edges().stream().anyMatch(edge -> edge.from().equals(waiting.id()) && edge.relation().equals("PENDING_DECISION_PREPARATION")));
            }
            assertFalse(graph.edges().stream().anyMatch(edge -> edge.relation().equals("PENDING_DECISION_PREPARATION") && node(graph, edge.to()).label().equals("PORTFOLIO")));
            for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
            assertDoesNotThrow(() -> FrontierV3EconomyGraphCommands.write(directory, graph));
        }
    }

    @Test void deliveryIdentityDoesNotCreditAnObsoleteOrAbandonedManifestAndRetainsCargoAfterNeedDisappears(@TempDir Path directory) {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var bakery = input.stations().getFirst(); var station = bakery.station();
        var port = new ShipmentEndpoint.ProductionPort(HOME, station, ActorContainerItemOrder.StationPort.INPUT, station.workerStation());
        var need = new CargoDeliveryNeed(bakery.owner(), new SubjectId("delivery:bakery-grain-0"), new CargoDeliveryNeed.Supply(port),
                new CargoDeliveryNeed.Material("minecraft:wheat", 3), true);
        var logistics = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME); var actor = resident().id();
        var admission = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(logistics, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:graph-courier"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var source = new ResourceCustody.Container(new SubjectId("container:source")); var carried = new ResourceCustody.Actor(actor);
        var carryingAccount = new SubjectId("custody:graph-courier");
        var take = new ActorContainerItemOrder(admission.successor().activityOwnerId(), actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(source), source, carryingAccount, carried,
                        Optional.empty(), "minecraft:wheat", Map.of(new SubjectId("lot:grain"), 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(source.containerId()), station.workerStation(), new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(admission.successor().activityOwnerId(), actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carryingAccount, carried, ContainerResourceAccounts.id(port.custody()), port.custody(),
                        Optional.empty(), "minecraft:wheat", Map.of(new SubjectId("lot:grain"), 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.INPUT), station.workerStation(), new ActorItemSlot.Pocket(0), 4, 1);
        var firstOutput = new SubjectId("lot:bread-first"); var nextOutput = new SubjectId("lot:bread-next");
        var purpose = new EconomicResourceUse(firstOutput, bakery.owner(), port.custody(), "minecraft:wheat");
        var job = new LogisticsJob(admission, bakery.owner(), need.id(), new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_DESTINATION, station.workerStation(), Optional.empty(), 1).allocated(purpose);
        for (int stage = 0; stage < 6; stage++) {
            var currentNeed = stage == 5 ? new CargoDeliveryNeed(need.requester(), new SubjectId("delivery:new-grain-request"), need.route(), need.payload(), need.priority()) : need;
            var output = stage == 1 ? nextOutput : firstOutput;
            var order = new StationSupplyOrder(bakery.owner(), stage == 1 ? 2 : 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), output);
            var step = new SettlementProductionPlan.Step(output, bakery.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                    port.custody(), Optional.of(station.custody(ActorContainerItemOrder.StationPort.FUEL)), order.materials(), Optional.of(order),
                    Map.of("minecraft:coal", 1L), Optional.of("minecraft:coal"), 1, 0, Map.of());
            var plan = new SettlementProductionPlan(ECONOMY, stage + 1, Set.of(), Set.of("minecraft:wheat", "minecraft:coal", FoodCatalog.BREAD), List.of(step), Map.of(),
                    List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(FoodCatalog.BREAD, 1L),
                    List.of(new SettlementProductionPlan.Allocation(output, true, Map.of(), Map.of())));
            var stock = input.stock().orElseThrow().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, stage + 1), plan));
            var retained = stage == 2 ? job.advance(LogisticsJob.Phase.TO_SOURCE).abandonedAt(station.workerStation()) : job;
            var state = new LogisticsOwnerState(logistics, 1, Set.of(actor), Map.of(actor, retained), Optional.empty(), 1);
            var continuations = new FrontierV3ActivityContinuations();
            var condition = new OwnerWait(new OwnerVersionDependency(Map.of(STOCK, stock.revision())),
                    OwnerWait.ExpectedResult.PUBLICATION_CHANGE, "CURRENT_TRANSFER_PUBLICATION", input.tick());
            boolean queued = stage == 0;
            if (stage == 3) continuations.signal(admission.successor());
            else continuations.await(admission.successor(), condition, () -> queued);
            var preparations = new ArrayList<FrontierV3OwnedLogisticsPlanning.PreparationState>();
            if (stage == 0 || stage == 5) {
                var selected = stage == 0 ? currentNeed : currentNeed.remainingAfter(List.of(retained), stock.allocations()).orElseThrow();
                var executor = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME);
                var key = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key(executor, new CommandId("preparation:root-grain"));
                preparations.add(new FrontierV3OwnedLogisticsPlanning.PreparationState(selected, UnitNavigationProfile.VILLAGER, key, 1,
                        "AWAITING_SOURCE_PUBLICATION", Optional.of(condition), OptionalLong.empty(), ""));
            }
            var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(stage == 4 ? Optional.empty() : Optional.of(state),
                    stage == 3 ? List.of() : List.of(currentNeed), Optional.empty(), Optional.empty(), continuations.observations(), Optional.empty(), preparations);
            var publications = input.publications().stream().map(value -> value.owner().equals(STOCK)
                    ? new FrontierV3EconomyGraphSnapshot.Publication(STOCK, stock.revision(), "PUBLISHED") : value).toList();
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(), input.bindings(), publications,
                    Optional.of(stock), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                    input.clinical(), input.security(), input.equipment(), deliveries);
            var graph = FrontierV3EconomyGraph.build(captured);
            var root = (Map<?, ?>) ((List<?>) graph.metadata().get("commitmentFrontier")).getFirst();
            assertEquals(output.value(), root.get("output"));
            var dependencies = (List<?>) root.get("dependencies");
            assertEquals(stage == 5 ? 2 : stage == 0 || stage == 3 ? 1 : 0, dependencies.size(),
                    "an old request ID or abandoned/obsolete manifest cannot attribute a different commitment");
            if (!dependencies.isEmpty()) {
                var dependency = (Map<?, ?>) dependencies.getFirst();
                assertEquals(stage == 0 || stage == 3 ? "READY_FOR_REVIEW" : "WAITING_SUPPORTED", dependency.get("status"));
                if (stage == 3) {
                    assertEquals("ACTUAL_CONTINUATION_QUEUE", dependency.get("statusSource"));
                    assertFalse((Boolean) dependency.get("prerequisiteCaptured"));
                    assertTrue(((List<?>) dependency.get("producers")).isEmpty(), "queued review has no invented upstream prerequisite");
                } else assertTrue(((List<?>) dependency.get("producers")).contains(STOCK.toString()));
                var path = (List<?>) dependency.get("commitmentPath");
                assertEquals(root.get("commitment"), path.getFirst());
                assertTrue(path.getLast().toString().endsWith(stage == 3 ? "/service-ready" : "/wait"));
            }
            if (stage != 3 && stage != 5) assertFalse(((List<?>) root.get("missingJoins")).isEmpty(),
                    "a ready partial delivery or old preparation payload cannot hide unassigned remaining input");
            if (stage == 5) {
                var gaps = ((List<?>) root.get("missingJoins")).stream().map(value -> (Map<?, ?>) value).toList();
                assertTrue(gaps.stream().noneMatch(gap -> "UNCOMMITTED_REQUEST_REMAINDER".equals(gap.get("reason"))),
                        "exact remaining preparation has a separate retained continuation");
                assertTrue(gaps.stream().anyMatch(gap -> gap.get("reference").toString().startsWith("owner-intent:")),
                        "a stock-authorized order without its actual station publication is still an unknown branch");
            }
            if (!preparations.isEmpty()) assertEquals(stage == 5,
                    graph.nodes().stream().filter(node -> node.kind().equals("DELIVERY_PREPARATION")).findFirst().orElseThrow().facts().get("matchesCurrentRemainder"));
            var requests = graph.nodes().stream().filter(value -> value.kind().equals("DELIVERY_REQUEST")).toList();
            var executions = graph.nodes().stream().filter(value -> value.kind().equals("DELIVERY_EXECUTION")).toList();
            if (stage == 3) assertTrue(requests.isEmpty(), "a retired request must not be invented for cargo still in custody");
            else {
                var request = requests.getFirst();
                assertEquals(stage == 4 ? "UNKNOWN" : stage == 0 || stage == 5 ? "PARTIALLY_COMMITTED" : "AWAITING_ADMISSION", request.observation());
                assertEquals(stage != 4, request.facts().containsKey("remainingPayload"));
                if (stage < 3) assertTrue(request.facts().get("remainingPayload").toString().contains("quantity=" + (stage == 0 ? 1 : 3)));
                assertEquals(stage == 4 || stage == 5 ? 0 : 1, graph.edges().stream().filter(edge -> edge.from().equals(request.id()) && edge.relation().equals("SAME_REQUEST_IDENTITY")).count());
                assertEquals(stage == 0 || stage == 5 ? 1 : 0, graph.edges().stream().filter(edge -> edge.to().equals(request.id()) && edge.relation().equals("CONTRIBUTES_TO_CURRENT_REQUEST")).count(),
                        "same identity and actual coverage must remain distinct, including useful cargo from an older request ID");
                var current = graph.edges().stream().filter(edge -> edge.from().equals(request.id()) && edge.relation().equals("CURRENT_PORT_ALLOCATION")).findFirst().orElseThrow();
                assertTrue(current.to().endsWith(output.value()), "current port assignment is distinct from the manifest's original step");
            }
            if (stage == 4) assertTrue(executions.isEmpty());
            else {
                var execution = executions.getFirst();
                assertEquals(stage == 2 ? "CLEANUP" : "RETAINED_WORK", execution.observation());
                assertEquals(stage != 1, execution.facts().get("retainedByCurrentAllocation"));
                assertEquals(false, execution.facts().get("deliveryReceiptKnown"));
                assertEquals(stage == 1 ? 0 : 1, graph.edges().stream().filter(edge -> edge.from().equals(execution.id()) && edge.relation().equals("RETAINED_ECONOMIC_PURPOSE")).count());
            }
            for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
            assertEquals(state, deliveries.state().orElse(state));
            assertDoesNotThrow(() -> FrontierV3EconomyGraphCommands.write(directory, graph));
        }
        // The current pickup is two units, but another unit was gathered at the
        // preceding stop. The manifest must agree with the actual PLACE order.
        var previousLot = new SubjectId("lot:previous-stop");
        var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var combinedPlace = place.withPortion(new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(),
                portion.destinationAccountId(), portion.destinationCustody(), portion.claimId(), portion.itemKind(),
                Map.of(new SubjectId("lot:grain"), 2, previousLot, 1)));
        var combined = job.cargo(new LogisticsJob.Materials(new CargoTrip(take, combinedPlace, Optional.empty(), Map.of(previousLot, 1))), LogisticsJob.Phase.TO_SOURCE);
        var deliveries = new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.of(new LogisticsOwnerState(logistics, 1, Set.of(actor),
                Map.of(actor, combined), Optional.empty(), 1)), List.of(need), Optional.empty(), Optional.empty());
        var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), input.living(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(),
                input.clinical(), input.security(), input.equipment(), deliveries);
        var execution = FrontierV3EconomyGraph.build(captured).nodes().stream().filter(value -> value.kind().equals("DELIVERY_EXECUTION")).findFirst().orElseThrow();
        var cargo = (Map<?, ?>) execution.facts().get("cargo");
        assertEquals(3, cargo.get("quantity")); assertEquals(2, cargo.get("currentPickupQuantity"));
        assertEquals(List.of(Map.of("id", previousLot.value(), "quantity", 1)), cargo.get("gatheredLots"));
        assertTrue(cargo.get("lots").toString().contains(previousLot.value()), "delivery lots cannot lose an already gathered stop");
        assertEquals("DECLARED_DELIVERY_MANIFEST_NOT_CURRENT_CUSTODY", cargo.get("quantityScope"));
    }

    @Test void exhaustedDisplayedToolsDoNotHideServiceableItemsOutsideTheSample() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var items = new ArrayList<ExactEquipmentState>();
        for (int i = 0; i < 33; i++) {
            var id = new SubjectId(i == 32 ? "item:zz-healthy" : "item:old-" + String.format("%02d", i));
            var tool = new ExactItemStack(id, HOME, "minecraft:wooden_hoe", 1,
                    new InventoryCustody.Actor(resident().id()), new ItemCondition(59, i == 32 ? 0 : 58));
            items.add(ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, id), tool,
                    Map.of(owner(CanonicalOwnerId.Kind.CULTIVATION, HOME), Set.of(ActorActivityKind.FIELD_HARVEST))));
        }
        var complete = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(),
                input.bindings(), input.publications(), input.stock(), input.stores(), input.household(), input.living(), input.staffing(),
                input.stations(), input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), items);
        var facts = node(FrontierV3EconomyGraph.build(complete), "source:field:WHEAT_FIELD/tool").facts();
        assertEquals(true, facts.get("observedToolsTruncated"));
        assertEquals(33, facts.get("observedToolCount"));
        assertEquals(1L, facts.get("serviceableObservedToolCount"));
        assertEquals(58L, facts.get("observedUsableWear"));
        assertFalse(facts.get("observedTools").toString().contains("zz-healthy"), "the complete count must not depend on the displayed prefix");
    }
    @Test void installedMachineDoesNotInventRecipePlannerAndMissingPublicationsStayUnknown() {
        var graph = FrontierV3EconomyGraph.build(snapshot(false, new ResourceCustody.Actor(resident().id()), List.of()));
        var smelting = RULES.production().recipes().stream().filter(recipe -> recipe.capability() == ProductionStationSpec.Capability.SMELTING).findFirst().orElseThrow();
        var recipe = node(graph, "recipe:" + smelting.id().value());
        assertEquals("NOT_CONNECTED", recipe.connection());
        assertTrue(recipe.reasons().contains("NO_REGISTERED_RECIPE_PLANNER"));
        assertEquals("UNKNOWN", node(graph, "need:ammunition").observation());
        assertFalse(node(graph, "need:ammunition").facts().containsKey("target"), "missing security publication is not a zero military need");
        assertEquals("UNKNOWN", recipe.observation());
        assertEquals("UNKNOWN", node(graph, "need:nutrition").observation());
        assertFalse((boolean) node(graph, "need:nutrition").facts().get("demandKnown"));
    }
    @Test void carriedInputsDoNotPretendToBeStoredAndOneFuelAlternativeIsEnough() {
        var carried = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var graph = FrontierV3EconomyGraph.build(carried);
        var bread = node(graph, "recipe:" + BakeryRecipes.BREAD.value());
        assertEquals("CONNECTED", bread.connection());
        assertEquals("WAITING", bread.observation());
        assertTrue(bread.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
        assertEquals(3, node(graph, "item:minecraft:wheat").facts().get("totalOwned"));
        assertEquals(0, node(graph, "item:minecraft:wheat").facts().get("storedUnclaimed"));
        var depot = new SubjectId("container:depot");
        var stored = FrontierV3EconomyGraph.build(snapshot(true, new ResourceCustody.Container(depot), List.of(store(depot))));
        var supplied = node(stored, bread.id());
        assertFalse(supplied.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
        assertFalse(supplied.reasons().contains("NO_STORED_FUEL_OR_REMAINING_BURN"), "Coal alone must suffice even though logs are also admitted fuels");
        var fuelEdges = stored.edges().stream().filter(edge -> edge.to().equals(bread.id() + "/fuel")).toList();
        assertTrue(fuelEdges.size() > 1);
        assertTrue(fuelEdges.stream().allMatch(edge -> edge.relation().equals("FUEL_ALTERNATIVE")));
        assertEquals(3L, carried.stock().orElseThrow().resources().totalQuantity(HOME, "minecraft:wheat"), "Projection must not consume or relocate inputs");
        assertEquals(0, node(FrontierV3EconomyGraph.build(carried), "item:minecraft:wheat").facts().get("storedUnclaimed"), "An older snapshot remains stable after a newer export");
    }
    @Test void noLivingConsumersDoNotAppearBlockedByMissingProductionInputs() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var emptyHome = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), List.of(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment());
        var bread = node(FrontierV3EconomyGraph.build(emptyHome), "recipe:" + BakeryRecipes.BREAD.value());
        assertEquals("SATISFIED", bread.observation());
        assertFalse(bread.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
    }
    @Test void cyclicWearDependenciesExportWithoutRecursionAndReportsRetireTogether(@TempDir Path directory) throws Exception {
        var graph = FrontierV3EconomyGraph.build(snapshot(true, new ResourceCustody.Actor(resident().id()), List.of()));
        assertFalse(((List<?>) node(graph, "need:guard-weapons").facts().get("demands")).isEmpty(),
                "the actual JSON writer must handle a published funded weapon need, not only empty or missing publications");
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.relation().equals("WEAR_REQUIRES_RENEWAL")));
        for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
        var files = new ArrayList<Path>();
        for (int i = 0; i < 10; i++) {
            var file = FrontierV3EconomyGraphCommands.write(directory, graph); files.add(file);
            Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(100 + i));
        }
        try (var stream = Files.list(directory)) { assertEquals(24, stream.count()); }
        for (var retired : files.subList(0, 2)) for (var suffix : List.of("", ".mmd", ".txt")) assertFalse(Files.exists(Path.of(retired + suffix)));
        var file = files.getLast();
        assertTrue(Files.readString(Path.of(file + ".mmd")).startsWith("flowchart LR\n"));
        assertEquals(1, JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("metadata").get("schema").getAsInt());
    }
}

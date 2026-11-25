package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.EventId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.TransactionId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ResidentActivityProcessTest {
    @Test void idleDinerLeavesTheSharedRoomWithoutRetainingThePantryTurnOrChangingNutrition() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:dining-turnover"), 139));
        var home = state.bootstrap().settlements().get(1); var actor = home.residents().getFirst().id();
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), home.id());
        var place = ResidentDiningPlaces.in(state, home.id()).getFirst();
        var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state, home.id(),
                ResidentDiningPlaces.passages(state, home.id(), place)).forActor(state, actor);
        var boundary = ServiceAccessCoordinator.boundary(state, pantry);
        var station = ResidentDiningPlaces.stations(state, home.id(), place, knowledge).stream()
                .filter(s -> boundary.cleared(s.standingBody())).findFirst().orElseThrow();
        state = state.withActorBody(actor, station.standingBody());
        assertTrue(ServiceAccessCoordinator.boundary(state, pantry).cleared(state.actorLocations().get(actor).body()),
                "room occupancy must never retain the food acquisition turn");
        assertTrue(ResidentServiceTurnover.mayPlan(state, actor, 100));
        var nutrition = state.humanPopulation().nutrition(actor);
        var movement = ResidentServiceTurnover.select(state, actor, 100).orElseThrow();
        assertFalse(FacilityPedestrianContacts.of(state.bootstrap()).noParking()
                .contains(movement.order().legalStations().getFirst().support()));
        assertEquals(nutrition, state.humanPopulation().nutrition(actor));
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        assertTrue(ResidentServiceTurnover.mayPlan(codec.decode(codec.encode(state)), actor, 100));
    }

    @Test void independentServiceExitRevalidatesCurrentOccupancyGeometryAndExecutionBeforeFreshPublication() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:owned-dining-turnover"),421));
        var home = state.bootstrap().settlements().getFirst(); var actor = home.residents().getFirst().id();
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(),home.id());
        var station = state.inventory().containers().get(pantry).storage().orElseThrow().endpoint().station();
        state = state.withActorBody(actor,station.standingBody());
        assertTrue(ResidentMealOpportunity.foodStockAbsent(state,actor),"the declared consumer is resource-free turnover");
        assertTrue(ServiceAccessCoordinator.turnoverPoint(state,actor).isPresent());
        var planner = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory.create(
                state.bootstrap(),io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()).scheduledPlanner();
        var action = ResidentActivityProcess.review(actor,100);
        var advice = planner.advice(state,action,new SimInstant(100)).orElseThrow();
        var completion = advice.prepare();var inventory = state.inventory();var body = state.actorLocations().get(actor);
        var other = state.bootstrap().settlements().getLast().residents().getFirst().id();
        var fresh = state.withHumanPopulation(state.humanPopulation().accrueHunger(other,101));
        var publication = completion.revalidate(fresh,new SimInstant(101)).orElseThrow();
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready.class,publication);
        var started = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted.class,
                publication.prepare().get().getFirst().payload());
        assertEquals(101,started.movement().issuedAtTick());assertEquals(102,started.movement().order().goalRevision());
        var goal = started.movement().order().legalStations().getFirst();
        assertTrue(completion.revalidate(fresh.withActorBody(other,goal.standingBody()),new SimInstant(101)).isEmpty(),"a changed actual occupant invalidates the selected vacancy");
        var blocked = fresh.recordPhysicalDelta(new PhysicalDelta(goal.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(),java.util.Optional.empty(),"test:changed-turnover"));
        assertTrue(completion.revalidate(blocked,new SimInstant(101)).isEmpty(),"unknown or changed geometry grants no path");
        var unknownOrigin = fresh.recordPhysicalDelta(new PhysicalDelta(station.support(),PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(),java.util.Optional.empty(),"test:lost-turnover-origin"));
        assertTrue(completion.revalidate(unknownOrigin,new SimInstant(101)).isEmpty(),"a changed origin is ordinary stale evidence");
        var moving = ActorMovementProcess.reduceStarted(fresh,actor,started);
        assertTrue(completion.revalidate(moving,new SimInstant(102)).isEmpty(),"a repeated result cannot replace an admitted movement");
        assertEquals(body,moving.actorLocations().get(actor));assertSame(inventory,moving.inventory());
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        assertEquals(started.movement(),codec.decode(codec.encode(moving)).actorMovements().get(actor));
    }

    @Test void foodRefusalSurvivesAnotherResidentsNeedButNotItsOwnOrStockChanges() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:admission-dependencies"), 421L));
        var home = state.bootstrap().settlements().getFirst();
        var actor = home.residents().getFirst().id(); var other = home.residents().get(1).id();
        var action = ResidentActivityProcess.review(actor, 24_000L);
        var refusal = assertInstanceOf(ResidentActivityAdmission.Waiting.class,
                ResidentActivityProcess.admission(state, action));
        assertEquals(ResidentActivityAdmission.Reason.FOOD_STOCK, refusal.reason());
        var proof = ResidentActivityProcess.holdProof(state, action).orElseThrow();
        var unrelated = state.withHumanPopulation(state.humanPopulation().accrueHunger(other, 24_000L));
        assertTrue(proof.stillHeld().test(unrelated));
        assertSame(refusal, ResidentActivityProcess.admission(unrelated, action));
        var changed = state.withHumanPopulation(state.humanPopulation().accrueHunger(actor, 24_000L));
        assertFalse(proof.stillHeld().test(changed));
        var materials = state.inventory().fungibleResources().transformCold(
                ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(home.id())),
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 1), Map.of(),
                new ResourceLot(new SubjectId("lot:admission-dependencies-material"), home.id(), "minecraft:cobblestone",
                        1, "test", List.of()));
        var nonFoodChanged = state.withInventory(state.inventory().withFungibleResources(materials));
        assertTrue(proof.stillHeld().test(nonFoodChanged), "moving non-food stock cannot create food for this idle resident");
        var foreignSite = new SubjectId("site:2-wheat-field");
        var preparation = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(foreignSite, 4_000L));
        var remote = ResourceSiteProcess.reducePreparationStarted(state, foreignSite, (ResourceSitePreparationStarted) preparation.getFirst().payload());
        remote = ResourceSiteProcess.reducePrepared(remote, foreignSite, (ResourceSitePrepared) preparation.get(1).payload());
        assertTrue(proof.stillHeld().test(remote), "remote field geometry and progress cannot create food or local service turnover");
        var storageId = new SubjectId("container:idle-local-clearance");
        var station = state.actorLocations().get(actor).supportingSurface();
        var endpoint = new ShipmentEndpoint.Storage(home.id(), storageId, station, java.util.Optional.empty(), station);
        var record = ContainerRecord.storage(storageId, home.id(), 27, io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.CHEST, new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var localService = new ResourceStorageDeclared(record, station.support().offset(1, 1, 0)).apply(state, home.id());
        assertFalse(proof.stillHeld().test(localService), "a new service point under this resident must release the idle refusal even without food");
        var personalLot = new SubjectId("lot:admission-personal-food");
        var personal = state.inventory().fungibleResources().issue(new ResourceLot(personalLot, home.id(), ResidentMeal.BREAD_KIND,
                1, "test", List.of()), new CustodyAccount(new SubjectId("custody:admission-personal-food"),
                new ResourceCustody.Actor(actor), Map.of(personalLot, 1), Map.of(), java.util.Optional.of(new ActorItemSlot.Pocket(0))));
        assertFalse(proof.stillHeld().test(state.withInventory(state.inventory().withFungibleResources(personal))),
                "personal food must release an idle food-stock refusal too");
        var ledger = state.inventory().fungibleResources().transformCold(
                ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(home.id())),
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 1), Map.of(),
                new ResourceLot(new SubjectId("lot:admission-dependencies-bread"), home.id(), ResidentMeal.BREAD_KIND,
                        1, "test", List.of()));
        var stocked = KitchenFoodFixture.relocateDepotFood(state.withInventory(state.inventory().withFungibleResources(ledger)), new SubjectId("settlement:1"));
        assertFalse(proof.stillHeld().test(stocked));
        assertInstanceOf(ResidentActivityAdmission.Ready.class, ResidentActivityProcess.admission(stocked, action));
    }
    @Test void hungryWorkEligibilityIsRouteFreeAndOwnedReviewUsesReadyProofOrParksUntilItsResult() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-work-eligibility-planning"), 421L));
        var home = initial.bootstrap().settlements().getFirst(); var actor = home.residents().getFirst().id();
        var account = ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(home.id()));
        var resources = initial.inventory().fungibleResources().transformCold(account,
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 1), Map.of(),
                new ResourceLot(new SubjectId("lot:eligibility-planning-bread"), home.id(),
                        ResidentMeal.BREAD_KIND, 1, "test", List.of()));
        var state = KitchenFoodFixture.relocateDepotFood(initial.withInventory(initial.inventory().withFungibleResources(resources)), new SubjectId("settlement:1"));
        var index = new PedestrianPlanningWakeIndex();
        try (var planner = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
                var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(planner);
                var continuations = PedestrianPlanningContinuations.bind(index)) {
            assertFalse(ResidentActivityCoordinator.mayStartOrdinaryWork(state, actor, 24_000));
            assertTrue(ResidentActivityCoordinator.requestsYield(state, actor, 24_000));
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "eligibility and yield intent may not initiate food searches");
            var action = ResidentActivityProcess.review(actor, 24_000);
            var preparation = FrontierWorldProcessCatalog.prepareScheduled(
                    FrontierWorldRuntimeDefinition.processRegistry(), state, action, action.dueAt()).orElseThrow();
            java.util.function.Supplier<List<io.farfrontier.palemirror.frontier.v3.api.ProposedEvent>> completion;
            try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                completion = worker.submit(preparation::prepare).get();
            }
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "detached activity advice cannot acquire native routing");
            assertEquals(0, index.waitingCount(), "the owning thread publishes the continuation");
            var proposed = completion.get();
            if (proposed.stream().anyMatch(event -> event.payload() instanceof ResidentMealStarted)) {
                assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "a positive local proof does not need a queued calculation");
                assertEquals(0, index.waitingCount());
                return;
            }
            var successor = proposed.stream().map(event -> event.payload()).filter(ScheduleEffect.Rescheduled.class::isInstance)
                    .map(ScheduleEffect.Rescheduled.class::cast).findFirst().orElseThrow().replacement();
            assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(state, successor));
            assertEquals(java.util.Set.of(actor), FrontierWorldRuntimeDefinition.holdWakeKeys(state, successor));
            assertEquals(1, (planner.pendingCount() + planner.deferredCount()), "only the actual selected activity starts its clearance calculation");
            while ((planner.pendingCount() + planner.deferredCount()) > 0) planner.advance(
                    io.farfrontier.palemirror.frontier.v3.model.navigation.HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            index.changed(planner.drainChanges());
            assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(state, successor));
            var next = successor;
            boolean mealStarted = false;
            // Each owned route leg may park separately. Wake the retained action
            // from its actual result rather than assuming one search admits a meal.
            for (int round = 0; round < 64 && !mealStarted; round++) {
                var current = next;
                var events = PedestrianPlanningContinuations.plan(current, () -> ResidentActivityProcess.plan(state, current));
                mealStarted = events.stream().anyMatch(event -> event.payload() instanceof ResidentMealStarted);
                if (mealStarted) break;
                next = events.stream().map(event -> event.payload()).filter(ScheduleEffect.Rescheduled.class::isInstance)
                        .map(ScheduleEffect.Rescheduled.class::cast).findFirst().orElseThrow().replacement();
                while ((planner.pendingCount() + planner.deferredCount()) > 0) planner.advance(
                        io.farfrontier.palemirror.frontier.v3.model.navigation.HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
                index.changed(planner.drainChanges());
            }
            assertTrue(mealStarted, "all retained route results must eventually admit the same due meal");
            assertEquals(0, index.waitingCount());
        }
    }
    @Test void ordinaryReviewAdmitsPresenceOnceWithoutMaterializingMovingOrInventingWork() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:passive-execution-admission"), 421L));
        var actor = state.humanPopulation().residents().keySet().stream().sorted().findFirst().orElseThrow();
        var action = ResidentActivityProcess.review(actor, 1L);
        var events = ResidentActivityProcess.plan(state, action);
        var presence = events.stream().map(proposed -> proposed.payload())
                .filter(io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted.class::cast)
                .findFirst().orElseThrow();
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(presence, codecs.decode(presence.type(), codecs.encode(presence)));
        assertEquals("actor-execution", FrontierWorldRuntimeDefinition.processRegistry().requireReducedEventOwner(presence.type()));
        var event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:presence-admission"),
                new TransactionId("transaction:presence-admission"), state.bootstrap().worldId(), new Revision(1L),
                new SimInstant(1L), actor, CauseChain.root(new CommandId("command:presence-admission")), presence);
        var admitted = FrontierWorldProcessCatalog.reduce("actor-execution", state, event);
        assertEquals(presence.execution(), admitted.actorExecutions().actors().get(actor).current().orElseThrow());
        assertSame(state.actorLocations(), admitted.actorLocations());
        assertSame(state.inventory(), admitted.inventory());
        assertSame(state.fencedRecovery(), admitted.fencedRecovery());
        assertSame(state.ambientLeases(), admitted.ambientLeases());
        assertSame(state.sceneLeases(), admitted.sceneLeases());
        var snapshotCodec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var snapshot = snapshotCodec.encode(admitted);
        assertEquals(admitted.actorExecutions(), snapshotCodec.decode(snapshot).actorExecutions());
        snapshot[4] = (byte) 226;
        assertThrows(IllegalArgumentException.class, () -> snapshotCodec.decode(snapshot),
                "old disposable worlds cannot recover with incomplete resume authority");
        assertThrows(IllegalArgumentException.class, () -> FrontierWorldProcessCatalog.reduce("actor-execution", admitted, event));
        assertTrue(ResidentActivityProcess.plan(admitted, action).stream().noneMatch(proposed ->
                proposed.payload() instanceof io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted));
    }
    @Test void unavailableClearanceParksWithoutTransactionsAndBodyChangeStartsSameDueMeal() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-eligibility-without-geometry"), 421L));
        var settlement = initial.bootstrap().settlements().getFirst();
        var resident = settlement.residents().getFirst().id();
        var account = ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(settlement.id()));
        var resources = initial.inventory().fungibleResources().transformCold(account,
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 1), Map.of(),
                new ResourceLot(new SubjectId("lot:eligibility-bread"), settlement.id(),
                        ResidentMeal.BREAD_KIND, 1, "test", List.of()));
        var available = KitchenFoodFixture.relocateDepotFood(initial.withInventory(initial.inventory().withFungibleResources(resources)), new SubjectId("settlement:1"));
        var state = available;
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        var surfaces = ServiceBoundaryComposition.geometry(state,
                ServiceBoundaryComposition.declaration(state, pantry).identity()).waitingSurfaces();
        var blockers = java.util.stream.Stream.concat(settlement.residents().stream(),
                initial.bootstrap().settlements().stream().filter(value -> !value.id().equals(settlement.id()))
                        .flatMap(value -> value.residents().stream()))
                .filter(value -> !value.id().equals(resident)).toList();
        assertTrue(blockers.size() >= surfaces.size());
        for (int index = 0; index < surfaces.size(); index++)
            state = state.withActorBody(blockers.get(index).id(), surfaces.get(index).standingBody());
        assertTrue(ResidentMealOpportunity.candidate(state, resident, 24_000L).isPresent());
        assertTrue(ResidentMealOpportunity.find(state, resident, 24_000L).isEmpty());
        var action = ResidentActivityProcess.review(resident, 24_000L);
        var wait = assertInstanceOf(ResidentActivityAdmission.Waiting.class,
                ResidentActivityProcess.admission(state, action));
        assertEquals(ResidentActivityAdmission.Reason.MEAL_CLEARANCE, wait.reason());
        assertTrue(wait.dependencies().contains(settlement.id()));
        var blocked = state;
        var queue = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledActionQueue();
        queue.schedule(action);
        var checks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Predicate<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction> eligible = due -> {
            checks.incrementAndGet();
            return !FrontierWorldRuntimeDefinition.scheduledHeld(blocked, due);
        };
        for (long tick = 24_000L; tick < 25_000L; tick++)
            assertTrue(queue.selectDue(new SimInstant(tick),
                    new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(1, 1), eligible,
                    due -> FrontierWorldRuntimeDefinition.holdWakeKeys(blocked, due)).admitted().isEmpty());
        assertEquals(1, checks.get(), "unchanged geometry is not searched or committed every tick");
        assertEquals(List.of(action), queue.snapshot(), "waiting retains the original durable action");

        var departing = blockers.getFirst().id();
        var admitted = ModeledActorBodyFacts.present(blocked, departing);
        // Candidates describe geometry, not isolated slots. Restore the crowded
        // buffer's observed bodies so a full standing envelope is free again.
        var observed = admitted;
        for (var blocker : blockers) {
            if (blocker.id().equals(departing)) continue;
            observed = ModeledActorBodyFacts.present(observed, blocker.id());
            observed = ModeledActorBodyFacts.inspected(observed, blocker.id(), available.actorLocations().get(blocker.id()).body());
        }
        var restored = ModeledActorBodyFacts.inspected(observed, departing, available.actorLocations().get(departing).body());
        FrontierEvent event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                new EventId("event:clearance-restored"), new TransactionId("transaction:clearance-restored"),
                initial.bootstrap().worldId(), new Revision(1L), new SimInstant(25_000L),
                departing,
                CauseChain.root(new CommandId("command:clearance-restored")),
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(
                        ActorBodyAuthority.current(admitted, departing),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.INDEXED_LIVING,
                        admitted.actorLocations().get(departing).body(), admitted.actorLocations().get(departing).condition().health(),
                        restored.actorLocations().get(departing).body(), restored.actorLocations().get(departing).condition().health(),
                        java.util.Optional.ofNullable(admitted.actorExecutions().actors().get(departing))
                                .flatMap(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution::current), java.util.Optional.empty(), java.util.Optional.empty()));
        queue.wake(FrontierWorldRuntimeDefinition.wakeKeys(blocked, restored, event));
        assertEquals(List.of(action), queue.selectDue(new SimInstant(25_000L),
                new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(1, 1),
                due -> !FrontierWorldRuntimeDefinition.scheduledHeld(restored, due),
                due -> FrontierWorldRuntimeDefinition.holdWakeKeys(restored, due)).admitted());
        assertTrue(ResidentActivityProcess.plan(restored, action, 25_000L).stream()
                .anyMatch(planned -> planned.payload() instanceof ResidentMealStarted),
                "restoring clearance admits the same retained resident without reconnect or replay");
        var recovered = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledActionQueue();
        queue.snapshot().forEach(recovered::schedule);
        assertEquals(List.of(action), recovered.selectDue(new SimInstant(25_000L),
                new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(1, 1),
                due -> !FrontierWorldRuntimeDefinition.scheduledHeld(restored, due),
                due -> FrontierWorldRuntimeDefinition.holdWakeKeys(restored, due)).admitted(),
                "the derived wait index needs no persisted compatibility state");
        var delta = new PhysicalDelta(surfaces.getFirst().support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(), java.util.Optional.empty(), "test:changed-clearance");
        var changedGeometry = restored.recordPhysicalDelta(delta);
        var geometryEvent = new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                new EventId("event:geometry-wake"), new TransactionId("transaction:geometry-wake"),
                initial.bootstrap().worldId(), new Revision(2L), new SimInstant(25_001L),
                FrontierExecutionSubjects.PHYSICAL_EXECUTOR,
                CauseChain.root(new CommandId("command:geometry-wake")), new PhysicalDeltaObserved(delta));
        assertTrue(FrontierWorldRuntimeDefinition.wakeKeys(restored, changedGeometry, geometryEvent)
                .contains(settlement.id()), "geometry observation needs no resident event subject to wake admission");
    }
    @Test void depotStockChangeWakesOnlyItsSettlementWaiters() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-depot-addressed-wake"), 421L));
        Settlement first = initial.bootstrap().settlements().getFirst();
        Settlement second = initial.bootstrap().settlements().get(1);
        SubjectId depot = FrontierWorldState.depotId(first.id());
        SubjectId account = ReferenceContainerCustody.scopeId(depot);
        ResourceLot contribution = new ResourceLot(new SubjectId("lot:addressed-wake-bread"), first.id(),
                ResidentMeal.BREAD_KIND, 1, "player-gift", List.of());
        FrontierWorldState restocked = initial.withInventory(initial.inventory().withFungibleResources(
                initial.inventory().fungibleResources().transformCold(account,
                        Map.of(new SubjectId("lot:bootstrap-1-wheat"), 1), Map.of(), contribution)));
        java.util.UUID player = new java.util.UUID(0L, 1L);
        var observed = new FungibleStockContributionObserved(account, depot, 1L, player,
                new java.util.UUID(0L, 2L), contribution,
                List.of(new FungiblePhysicalObservation.Stack(
                        new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, 0)),
                        ResidentMeal.BREAD_KIND, 1)));
        FrontierEvent event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                new EventId("event:addressed-wake"), new TransactionId("transaction:addressed-wake"),
                initial.bootstrap().worldId(), new Revision(1L), new SimInstant(24_000L),
                FrontierExecutionSubjects.PHYSICAL_EXECUTOR,
                CauseChain.root(new CommandId("command:addressed-wake")), observed);
        var keys = FrontierWorldRuntimeDefinition.wakeKeys(initial, restocked, event);
        assertTrue(keys.contains(depot));
        assertFalse(keys.contains(FrontierWorldState.depotId(second.id())));
        var dependencies = FrontierWorldRuntimeDefinition.holdWakeKeys(initial,
                ResidentActivityProcess.review(first.residents().getFirst().id(), 24_000L));
        assertTrue(dependencies.containsAll(java.util.Set.of(first.residents().getFirst().id(), depot, first.id(),
                CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), first.id()))));
        assertTrue(ResourceStorageSelection.declaredContainers(initial.inventory(), second.id(),
                java.util.Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)).stream()
                .noneMatch(dependencies::contains), "foreign warehouses must not wake this resident's activity");
    }
    @Test void exactHungryResidentStartsOneMealAndOneProgressActionAtDayBoundary() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-activity-clock"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId resident = settlement.residents().getFirst().id();
        SubjectId account = ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(settlement.id()));
        SubjectId bread = new SubjectId("lot:resident-activity-clock-bread");
        FungibleResourceLedger resources = initial.inventory().fungibleResources().transformCold(account,
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), Map.of(),
                new ResourceLot(bread, settlement.id(), "minecraft:bread", 64, "test", List.of()));
        FrontierWorldState state = KitchenFoodFixture.relocateDepotFood(initial.withInventory(initial.inventory().withFungibleResources(resources)), new SubjectId("settlement:1"));
        var action = ResidentActivityProcess.review(resident, 24_000L);
        var planned = FrontierWorldRuntimeDefinition.planScheduled(state, action);
        assertEquals(3, planned.size());
        ResidentMealStarted started = assertInstanceOf(ResidentMealStarted.class, planned.getFirst().payload());
        var progress = assertInstanceOf(ScheduleEffect.Created.class, planned.get(1).payload()).action();
        assertEquals(ResidentMealProcess.PROGRESS, progress.kind());
        assertEquals(24_001L, progress.dueAt().ticks());
        var next = assertInstanceOf(ScheduleEffect.Rescheduled.class, planned.getLast().payload()).replacement();
        assertEquals(action.id(), next.id());
        assertEquals(36_000L, next.dueAt().ticks());
        FrontierWorldState eating = ResidentMealProcess.reduceStarted(state, resident, started);
        assertEquals(started.meal(), eating.humanPopulation().meals().get(resident));
        FrontierEvent startEvent = new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                new EventId("event:meal-start-wake"), new TransactionId("transaction:meal-start-wake"),
                state.bootstrap().worldId(), new Revision(1L), new SimInstant(24_000L), resident,
                CauseChain.root(new CommandId("command:meal-start-wake")), started);
        assertTrue(FrontierWorldRuntimeDefinition.wakeKeys(state, eating, startEvent)
                .contains(FrontierWorldState.depotId(settlement.id())),
                "meal occupancy change must recheck the next resident waiting for this depot");
        assertEquals(2, FrontierWorldRuntimeDefinition.planScheduled(eating, progress).size());
    }

    @Test void unavailableBreadRetriesOnlyThatResidentWithoutInventingFood() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-activity-no-bread"), 421L));
        SubjectId resident = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var action = ResidentActivityProcess.review(resident, 24_000L);
        assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(state, action),
                "an unchanged empty depot must not emit another resident retry transaction");
        assertEquals(ResidentActivityAdmission.Reason.FOOD_STOCK,
                assertInstanceOf(ResidentActivityAdmission.Waiting.class,
                        ResidentActivityProcess.admission(state, action)).reason());
        var planned = FrontierWorldRuntimeDefinition.planScheduled(state, action);
        assertEquals(3, planned.size());
        assertTrue(planned.stream().noneMatch(proposed -> proposed.payload() instanceof ResidentMealStarted));
        assertEquals(1L, planned.stream().filter(proposed -> proposed.payload()
                instanceof io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted).count());
        var availability = planned.stream().map(proposed -> proposed.payload()).filter(ScheduleEffect.ReconsiderationRequested.class::isInstance)
                .map(ScheduleEffect.ReconsiderationRequested.class::cast).findFirst().orElseThrow().action();
        assertEquals("frontier.objective.stock_reconsider", availability.kind());
        var next = assertInstanceOf(ScheduleEffect.Rescheduled.class, planned.getLast().payload()).replacement();
        assertEquals(action.id(), next.id());
        assertEquals(24_001L, next.dueAt().ticks(),
                "a held waiter must not inherit an avoidable 200-tick delay after stock arrives");
    }

    @Test void retainedHungryWakeUsesCurrentInstantWhenBreadAppearsAfterItsOriginalDueTime() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-activity-late-bread"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId resident = settlement.residents().getFirst().id();
        var action = ResidentActivityProcess.review(resident, 24_000L);
        assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(initial, action));
        assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(initial, action), "repeat exact no-stock admission");
        assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(initial, ResidentActivityProcess.review(resident, 1L)),
                "a different exact need deadline cannot inherit the hungry refusal");

        SubjectId account = ReferenceContainerCustody.scopeId(FrontierWorldState.depotId(settlement.id()));
        FungibleResourceLedger resources = initial.inventory().fungibleResources().transformCold(account,
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), Map.of(),
                new ResourceLot(new SubjectId("lot:late-bread"), settlement.id(),
                        ResidentMeal.BREAD_KIND, 64, "test", List.of()));
        FrontierWorldState restocked = KitchenFoodFixture.relocateDepotFood(initial.withInventory(initial.inventory().withFungibleResources(resources)), new SubjectId("settlement:1"));
        assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(restocked, action),
                "stock change makes the same retained exact due action runnable");
        assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(initial, action),
                "revisiting an immutable older image must not inherit a newer image's stock");
        assertFalse(FrontierWorldRuntimeDefinition.scheduledHeld(restocked, action),
                "a missed derived wake cannot preserve a refusal across an actual source change");

        var planned = FrontierWorldRuntimeDefinition.planScheduled(restocked, action, new SimInstant(50_000L));
        ResidentMealStarted started = assertInstanceOf(ResidentMealStarted.class, planned.getFirst().payload());
        assertEquals(50_000L, started.meal().startedAtTick(),
                "a held wake must not create a meal before the bread actually existed");
        var progress = assertInstanceOf(ScheduleEffect.Created.class, planned.get(1).payload()).action();
        assertEquals(50_001L, progress.dueAt().ticks());
        var eating = ResidentMealProcess.reduceStarted(restocked, resident, started);
        assertTrue(FrontierWorldRuntimeDefinition.scheduledHeld(eating, action),
                "the activity review waits for its retained meal instead of generating retry WAL");
        var waiting = assertInstanceOf(ResidentActivityAdmission.Waiting.class, ResidentActivityProcess.admission(eating, action));
        assertEquals(java.util.Set.of(resident, started.meal().claimId()), waiting.dependencies(),
                "retained eating has no warehouse, market or other worker dependencies");
        var proof = ResidentActivityProcess.holdProof(eating, action).orElseThrow();
        var moved = eating.withActorBody(resident, eating.actorLocations().get(resident).body().offset(1, 0, 0));
        assertTrue(proof.stillHeld().test(moved), "walking during the same meal cannot start another activity assessment");
        assertFalse(proof.stillHeld().test(restocked), "absence of that exact meal must release the refusal");
        var scheduler = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory.create(
                eating.bootstrap(), io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()).scheduledPlanner();
        assertTrue(scheduler.admissionInPreparation(action), "composition must preserve worker admission through its decorators");
        var completed = scheduler.advice(eating, action, new SimInstant(50_000)).orElseThrow().prepare();
        var parked = completed.hold(eating, new SimInstant(50_000)).orElseThrow();
        assertEquals(action, parked.proof().action());
        assertEquals(waiting.dependencies(), parked.proof().wakeKeys());
        assertTrue(parked.proof().stillHeld().test(moved));
        assertFalse(parked.proof().stillHeld().test(restocked));
        parked.activate().run();
    }

    @Test void staleActivityReviewDoesNotEvaluateBeforeConfirmedNeedClock() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-activity-after-hot-bread"), 421L));
        SubjectId resident = initial.bootstrap().settlements().getFirst().residents().getFirst().id();
        var action = ResidentActivityProcess.review(resident, 24_000L);
        FrontierWorldState state = initial.withHumanPopulation(initial.humanPopulation()
                .accrueHunger(resident, 24_000L).consumeResidentBread(resident, 24_050L));

        assertEquals(ResidentActivityCoordinator.assess(state, resident, 24_050L),
                ResidentActivityCoordinator.assess(state, resident, 24_000L),
                "the shared arbiter cannot run this resident's need clock backwards");

        var planned = FrontierWorldRuntimeDefinition.planScheduled(state, action);

        assertEquals(3, planned.size());
        var presence = planned.stream().map(proposed -> proposed.payload())
                .filter(io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted.class::cast).findFirst().orElseThrow();
        assertEquals(24_050L, presence.atTick());
        var availability = planned.stream().map(proposed -> proposed.payload()).filter(ScheduleEffect.ReconsiderationRequested.class::isInstance)
                .map(ScheduleEffect.ReconsiderationRequested.class::cast).findFirst().orElseThrow().action();
        assertEquals("frontier.objective.stock_reconsider", availability.kind());
        var next = assertInstanceOf(ScheduleEffect.Rescheduled.class, planned.getLast().payload()).replacement();
        assertEquals(action.id(), next.id());
        assertTrue(next.dueAt().ticks() > 24_050L);
    }
}

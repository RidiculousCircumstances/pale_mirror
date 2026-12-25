package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;
import java.util.Optional;

/** Read-only feasible meal source; hunger alone does not make a meal an executable activity. */
public final class ResidentMealOpportunity {
    private ResidentMealOpportunity() { }
    /** A conservative absence fact for a resource-free idle refusal. It does not
     * rank sources, inspect service access or start any navigation calculation. */
    public static boolean foodStockAbsent(FrontierWorldState state, SubjectId resident) {
        return ResidentFoodStock.absent(state, resident);
    }
    /** Independent owners use the same absence policy over their current stock,
     * never a cloned world or another activity owner's admission machinery. */
    public static boolean foodStockAbsent(FungibleResourceLedger ledger, SubjectId home, SubjectId actor,
            FoodCatalog foods, java.util.Collection<ContainerRecord> sources) {
        return ResidentFoodStock.absent(ledger, home, actor, foods, sources);
    }
    static final java.util.Set<ResourceStorageRole> FOOD_STORAGE =
            java.util.Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);

    public record Source(ResidentFoodSource foodSource, SurfaceAnchor clearingSurface, MealDestination destination,
                         FungibleResourceCustodySupport.LotSelection selection, FoodPortion portion,
                         Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt> clearingAccess) {
        public Source {
            Objects.requireNonNull(foodSource, "meal food source");
            Objects.requireNonNull(clearingSurface, "meal clearing surface");
            Objects.requireNonNull(destination, "meal destination");
            Objects.requireNonNull(selection, "meal resource selection");
            Objects.requireNonNull(portion, "meal food portion");
            Objects.requireNonNull(clearingAccess, "meal clearance proof");
            if ((foodSource instanceof ResidentFoodSource.Storage) != clearingAccess.isPresent())
                throw new IllegalArgumentException("meal clearance proof differs from its declared source");
            if (!selection.lotQuantities().equals(portion.lotQuantities()))
                throw new IllegalArgumentException("meal opportunity differs from its exact portion");
        }
    }

    /** Cheap economic eligibility; geometry is planned only for an actual meal admission. */
    public record Candidate(ResidentFoodSource foodSource, FungibleResourceCustodySupport.LotSelection selection,
                            FoodPortion portion) {
        public Candidate {
            Objects.requireNonNull(foodSource, "meal candidate food source");
            Objects.requireNonNull(selection, "meal candidate selection");
            Objects.requireNonNull(portion, "meal candidate portion");
            if (!selection.lotQuantities().equals(portion.lotQuantities()))
                throw new IllegalArgumentException("meal candidate differs from its exact portion");
        }
    }

    public enum Wait { RESIDENT_STATE, CONTAINER_CUSTODY, SERVICE_ACCESS, FOOD_STOCK, MISSION_SUPPLY, INVENTORY_CAPACITY }

    /** The food owner explains source refusal; the scheduler never inspects resource semantics. */
    public record CandidateAdmission(Optional<Candidate> candidate, Optional<Wait> pending) {
        public CandidateAdmission {
            Objects.requireNonNull(candidate, "candidate admission");
            Objects.requireNonNull(pending, "candidate wait");
            if (candidate.isPresent() == pending.isPresent())
                throw new IllegalArgumentException("candidate admission needs exactly one result");
        }
        private static CandidateAdmission waiting(Wait reason) {
            return new CandidateAdmission(Optional.empty(), Optional.of(reason));
        }
    }

    public static Optional<Source> find(FrontierWorldState state, SubjectId residentId) {
        return find(state, residentId, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
    }

    /** Eligibility reads stock and retained clearance evidence; it never starts a route calculation.
     * Missing/pending evidence permits the activity owner to try planning, not to claim food. */
    public static boolean mayPlan(FrontierWorldState state, SubjectId residentId, long atTick) {
        return candidates(state, residentId, atTick, Optional.empty()).stream().anyMatch(candidate ->
                destination(state, residentId, candidate.foodSource()).isPresent()
                && (candidate.foodSource() instanceof ResidentFoodSource.Personal
                    || ServiceAccessCoordinator.mayPlanMealClearance(state, residentId,
                        ((ResidentFoodSource.Storage) candidate.foodSource()).containerId())));
    }

    /** The food family alone certifies complete positive and negative eligibility.
     * Publication checks its local inputs, never another source/portion search. */
    public static final class PlanningRead {
        private final FrontierBootstrap bootstrap;
        private final ResidentProfile resident;
        private final long at;
        private final boolean available;
        private final ResidentMealPlanningInputs inputs;
        private PlanningRead(FrontierWorldState state, SubjectId actor, long at) {
            bootstrap = state.bootstrap(); resident = Objects.requireNonNull(state.humanPopulation().resident(actor)); this.at = at;
            available = mayPlan(state, actor, at); inputs = ResidentMealPlanningInputs.capture(state, actor, at);
        }
        public boolean available() { return available; }
        public java.util.Set<SubjectId> wakeKeys() {
            var keys = new java.util.HashSet<SubjectId>(); keys.add(resident.id()); keys.add(resident.settlementId());
            keys.addAll(inputs.pantries().keySet()); keys.addAll(inputs.personal().keySet()); return java.util.Set.copyOf(keys);
        }
        public boolean current(FrontierWorldState state, long now) {
            return state.bootstrap() == bootstrap && now >= at && resident.equals(state.humanPopulation().resident(resident.id()))
                    && inputs.equals(ResidentMealPlanningInputs.capture(state, resident.id(), Math.max(now, state.humanPopulation().nutrition(resident.id()).lastEvaluatedTick())));
        }
    }
    public static PlanningRead readMayPlan(FrontierWorldState state, SubjectId actor, long at) {
        return new PlanningRead(state, actor, at);
    }

    /** Address facts used by food eligibility even when the event subject is a
     * shipment, account or another resident's seat. These wake keys grant no use. */
    public static java.util.Set<SubjectId> planningWakeKeys(FrontierWorldState before, FrontierWorldState after) {
        var keys = new java.util.HashSet<SubjectId>();
        ImmutableMapChanges.forEach(before.humanPopulation().seats().uses(), after.humanPopulation().seats().uses(), change -> {
            var left = change.before(); var right = change.after();
            if (left != null && right != null && left.place().id().equals(right.place().id())) return;
            if (left != null) keys.add(left.place().home());
            if (right != null) keys.add(right.place().home());
        });
        var old = before.inventory().fungibleResources(); var current = after.inventory().fungibleResources();
        ImmutableMapChanges.forEach(old.accounts(), current.accounts(), change -> {
            wakeAccount(change.before(), keys); wakeAccount(change.after(), keys);
        });
        ImmutableMapChanges.forEach(old.lots(), current.lots(), change -> {
            if (change.before() != null) keys.add(change.before().economicOwnerId());
            if (change.after() != null) keys.add(change.after().economicOwnerId());
            FungibleAccountReferences.lotHolders(old.accounts(), change.key()).forEach(account -> wakeAccount(account, keys));
            FungibleAccountReferences.lotHolders(current.accounts(), change.key()).forEach(account -> wakeAccount(account, keys));
        });
        ImmutableMapChanges.forEach(old.bindings(), current.bindings(), change -> {
            if (change.before() != null) wakeAccount(old.accounts().get(change.before().accountId()), keys);
            if (change.after() != null) wakeAccount(current.accounts().get(change.after().accountId()), keys);
        });
        return java.util.Set.copyOf(keys);
    }
    private static void wakeAccount(CustodyAccount account, java.util.Set<SubjectId> keys) {
        if (account == null) return;
        keys.add(account.id());
        if (account.custody() instanceof ResourceCustody.Actor actor) keys.add(actor.actorId());
        if (account.custody() instanceof ResourceCustody.Container container) keys.add(container.containerId());
    }

    public static Optional<Source> find(FrontierWorldState state, SubjectId residentId, long atTick) {
        for (var candidate : candidates(state, residentId, atTick, Optional.empty())) {
            var destination = destination(state, residentId, candidate.foodSource());
            if (destination.isEmpty()) continue;
            if (candidate.foodSource() instanceof ResidentFoodSource.Personal)
                return Optional.of(new Source(candidate.foodSource(), state.actorLocations().get(residentId).supportingSurface(), destination.orElseThrow(),
                        candidate.selection(), candidate.portion(), Optional.empty()));
            try {
                var clearing = ServiceAccessCoordinator.mealClearingSelection(state, residentId,
                        ((ResidentFoodSource.Storage) candidate.foodSource()).containerId());
                if (clearing.isPresent()) return Optional.of(new Source(candidate.foodSource(), clearing.orElseThrow().surface(), destination.orElseThrow(),
                        candidate.selection(), candidate.portion(), Optional.of(clearing.orElseThrow().access())));
            } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)
                    throw unavailable;
                // A proved inaccessible source is not a settlement-wide refusal of food.
            }
        }
        return Optional.empty();
    }

    private static Optional<MealDestination> destination(FrontierWorldState state, SubjectId actor, ResidentFoodSource source) {
        var assignment = HumanAssignmentProjection.compile(state).assignment(actor);
        if (!ActivityExecutionCapabilities.permitsHomeFood(state, assignment))
            return Optional.of(new MealDestination.Here(state.actorLocations().get(actor).supportingSurface()));
        var home = state.humanPopulation().resident(actor).settlementId();
        var areas = ResidentDiningPlaces.in(state, home);
        if (source instanceof ResidentFoodSource.Storage storage) {
            var endpoint = state.inventory().containers().get(storage.containerId()).storage().orElseThrow().endpoint();
            if (!(endpoint instanceof ShipmentEndpoint.Storage declared)) return Optional.empty();
            return areas.stream().filter(place -> declared.facilityId().filter(place.facilityId()::equals).isPresent())
                    .flatMap(place -> ResidentDiningPlaces.available(state, actor, home, place).stream()).findFirst();
        }
        var origin = state.actorLocations().get(actor).supportingSurface();
        return areas.stream().sorted(java.util.Comparator.comparingLong(place -> {
            var p = ResidentDiningPlaces.facility(state, home, place).anchor();
            return Math.abs((long) p.x() - origin.x()) + Math.abs((long) p.z() - origin.z());
        })).flatMap(place -> ResidentDiningPlaces.available(state, actor, home, place).stream()).findFirst();
    }

    /** Validate the producer's exact stock/slot, not whichever source wins a new ranking. */
    public static void requireSelected(FrontierWorldState state, ResidentMeal meal) {
        selectedRefusal(state, meal).ifPresent(reason -> { throw new IllegalArgumentException(reason); });
    }

    /** Current admission of one prepared source, not a new ranking or route search. */
    public static boolean selectedAvailable(FrontierWorldState state, ResidentMeal meal) {
        return selectedRefusal(state, meal).isEmpty();
    }

    private static Optional<String> selectedRefusal(FrontierWorldState state, ResidentMeal meal) {
        var resident = state.humanPopulation().resident(meal.residentId());
        var resources = state.inventory().fungibleResources();
        var account = resources.accounts().get(meal.sourceAccountId());
        if (resident == null || account == null)
            return Optional.of("meal lost its exact resident or source account");
        if (!ResidentDiningPlaces.validSelection(state, meal))
            return Optional.of("meal has a foreign or unavailable declared destination");
        var rules = state.bootstrap().ruleset().residentLife();
        int wanted = state.humanPopulation().nutrition(meal.residentId()).accrueThrough(meal.startedAtTick(), rules,
                resident.characteristics().effectiveMetabolismPermille(meal.startedAtTick())).nutritionWanted(rules);
        int expected = rules.foods().require(meal.portion().itemKind()).portionFor(wanted,
                resources.unclaimedQuantity(account.id(), resident.settlementId(), meal.portion().itemKind()));
        if (expected == 0 || expected != meal.portion().quantity())
            return Optional.of("meal portion differs from current nutritional demand and stock");
        for (var id : meal.portion().lotQuantities().keySet()) {
            var lot = resources.lots().get(id);
            if (lot == null || !lot.economicOwnerId().equals(resident.settlementId()) || !lot.itemKind().equals(meal.portion().itemKind()))
                return Optional.of("meal portion has foreign or missing resource lots");
        }
        if(!sourceCustodyAvailable(state,meal.source()))return Optional.of("meal source has no current physical custody");
        switch (meal.source()) {
            case ResidentFoodSource.Personal personal -> {
                var presentation = UnitInventoryPresentation.inventory(state, meal.residentId()).get(account.id());
                if (!personal.actorId().equals(meal.residentId()) || !account.claimQuantities().isEmpty()
                        || UnitInventory.personalAccounts(state, meal.residentId()).stream().noneMatch(a -> a.id().equals(account.id()))
                        || presentation == null || !presentation.slot().equals(personal.slot()))
                    return Optional.of("meal lost its selected personal food presentation");
            }
            case ResidentFoodSource.Storage storage -> {
                if (!storage.settlementId().equals(resident.settlementId())
                        || !account.custody().equals(new ResourceCustody.Container(storage.containerId()))
                        || !ResourceStorageSelection.permits(state.inventory(), storage.containerId(), resident.settlementId(),
                            meal.portion().itemKind(), FOOD_STORAGE)
                        || ReferenceContainerCustody.blocksCanonicalUse(state, storage.containerId())
                        || !ActivityExecutionCapabilities.permitsHomeFood(state,
                            HumanAssignmentProjection.compile(state).assignment(meal.residentId()))
                        || !UnitInventoryPresentation.availableSlot(state, meal.residentId(), storage.portionSlot()))
                    return Optional.of("meal lost its selected warehouse or carrying slot");
            }
        }
        return Optional.empty();
    }

    static boolean sourceCustodyAvailable(FrontierWorldState state,ResidentFoodSource source) {
        var bindings=state.inventory().fungibleResources().bindingsAtAccount(source.accountId());
        if(bindings.isEmpty())return true; // Unbound COLD stock has no outstanding physical fence.
        long epoch=bindings.getFirst().authorityEpoch();
        if(bindings.stream().anyMatch(binding->binding.authorityEpoch()!=epoch))return false;
        return switch(source) {
            case ResidentFoodSource.Personal personal -> ActorBodyAuthority.retainsPhysicalCustody(state,personal.actorId());
            case ResidentFoodSource.Storage storage -> ReferenceContainerCustody.hasOperationalCustody(state,storage.containerId());
        };
    }
    public static Optional<Candidate> candidate(FrontierWorldState state, SubjectId residentId, long atTick) {
        return candidateAdmission(state, residentId, atTick).candidate();
    }

    public static CandidateAdmission candidateAdmission(FrontierWorldState state, SubjectId residentId, long atTick) {
        return candidateAdmission(state, residentId, atTick, Optional.empty());
    }

    /** Read-only economic hint for an exact retained movement. Actual meal admission still forbids movement. */
    public static Optional<Candidate> candidateForMovementInterruption(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementInterrupted checkpoint) {
        var movement = state.actorMovements().get(checkpoint.actorId());
        if (movement == null || !movement.executionId().equals(checkpoint.executionId())
                || movement.order().goalRevision() != checkpoint.goalRevision()
                || checkpoint.atTick() < movement.issuedAtTick())
            throw new IllegalArgumentException("meal interruption hint has no exact current movement");
        state.actorExecutions().requireCurrent(checkpoint.executionId());
        return candidateAdmission(state, checkpoint.actorId(), checkpoint.atTick(),
                Optional.of(checkpoint.retainedBody())).candidate();
    }

    private static CandidateAdmission candidateAdmission(FrontierWorldState state, SubjectId residentId, long atTick,
            Optional<BodyPosition> interruptionBody) {
        var search = searchCandidates(state, residentId, atTick, interruptionBody);
        return search.candidates().isEmpty() ? CandidateAdmission.waiting(search.waiting())
                : new CandidateAdmission(Optional.of(search.candidates().getFirst()), Optional.empty());
    }

    private record Search(java.util.List<Candidate> candidates, Wait waiting) {
        static Search waiting(Wait wait) { return new Search(java.util.List.of(), wait); }
    }
    private static java.util.List<Candidate> candidates(FrontierWorldState state, SubjectId residentId, long atTick,
            Optional<BodyPosition> interruptionBody) {
        return searchCandidates(state, residentId, atTick, interruptionBody).candidates();
    }

    private static Search searchCandidates(FrontierWorldState state, SubjectId residentId, long atTick,
            Optional<BodyPosition> interruptionBody) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null || state.humanPopulation().meals().containsKey(residentId)
                || interruptionBody.isEmpty() && state.actorMovements().containsKey(residentId)
                || state.humanPopulation().migration(residentId) != null)
            return Search.waiting(Wait.RESIDENT_STATE);
        ActorLocation body = state.actorLocations().get(residentId);
        if (body == null || body.condition().status() != ActorLifeStatus.ALIVE)
            return Search.waiting(Wait.RESIDENT_STATE);
        BodyPosition assessedBody = interruptionBody.orElse(body.body());
        var rules = state.bootstrap().ruleset().residentLife();
        int wanted = state.humanPopulation().nutrition(residentId).accrueThrough(atTick, rules,
                resident.characteristics().effectiveMetabolismPermille(atTick)).nutritionWanted(rules);
        var resources = state.inventory().fungibleResources();
        var inventoryView = UnitInventoryPresentation.view(state, residentId);
        var presentation = inventoryView.inventory();
        boolean blockedStock=false;
        for (var account : UnitInventory.personalAccounts(state, residentId)) {
            if (!account.claimQuantities().isEmpty()) continue;
            var carry = presentation.get(account.id());
            if(!sourceCustodyAvailable(state,new ResidentFoodSource.Personal(residentId,account.id(),carry.slot()))) {
                blockedStock=true;continue;
            }
            for (var food : new java.util.TreeMap<>(rules.foods().foods()).values()) {
                int quantity = food.portionFor(wanted, resources.unclaimedQuantity(carry.accountId(), resident.settlementId(), food.itemKind()));
                if (quantity == 0) continue;
                var selection = FungibleResourceCustodySupport.selectAtAccount(resources, carry.accountId(),
                        resident.settlementId(), food.itemKind(), quantity).orElseThrow();
                return new Search(java.util.List.of(new Candidate(
                        new ResidentFoodSource.Personal(residentId, carry.accountId(), carry.slot()), selection,
                        new FoodPortion(food.itemKind(), food.nutritionPerItem(), selection.lotQuantities()))), Wait.FOOD_STOCK);
            }
        }
        if (!ActivityExecutionCapabilities.permitsHomeFood(state, HumanAssignmentProjection.compile(state).assignment(residentId)))
            return Search.waiting(Wait.MISSION_SUPPLY);
        var portionSlot = inventoryView.freeSlot();
        if (portionSlot.isEmpty()) return Search.waiting(Wait.INVENTORY_CAPACITY);
        var alternatives = new java.util.ArrayList<Candidate>();
        boolean serviceUnavailable = false;
        // Stable item-kind ordering is selection policy, never implicit resource identity.
        for (var food : new java.util.TreeMap<>(rules.foods().foods()).values()) {
          for (var endpoint : ResourceStorageSelection.declaredCandidates(state, resident.settlementId(), food.itemKind(),
                  assessedBody.supportingSurface(), FOOD_STORAGE)) {
            SubjectId depot = endpoint.containerId();
            if (!ResidentDiningPlaces.pantry(state, resident.settlementId(), depot)) continue;
            var account = FungibleResourceCustodySupport.accountAtContainer(state, depot).orElse(null);
            if (account == null) continue;
            int available = state.inventory().fungibleResources().unclaimedQuantity(account.id(),
                    resident.settlementId(), food.itemKind());
            int quantity = food.portionFor(wanted, available);
            if (quantity == 0) continue;
            var source=new ResidentFoodSource.Storage(resident.settlementId(),depot,account.id(),portionSlot.orElseThrow());
            if (ReferenceContainerCustody.blocksCanonicalUse(state, depot) || !sourceCustodyAvailable(state,source)) { blockedStock = true; continue; }
            if (!ResidentMealServiceAccess.mayStart(state, depot, residentId, assessedBody)) { serviceUnavailable = true; continue; }
            var selection = FungibleResourceCustodySupport.selectAtContainer(state, depot,
                    resident.settlementId(), food.itemKind(), quantity).orElseThrow();
            alternatives.add(new Candidate(new ResidentFoodSource.Storage(resident.settlementId(),
                    depot, account.id(), portionSlot.orElseThrow()), selection,
                    new FoodPortion(food.itemKind(), food.nutritionPerItem(), selection.lotQuantities())));
          }
        }
        return new Search(java.util.List.copyOf(alternatives), serviceUnavailable ? Wait.SERVICE_ACCESS : blockedStock ? Wait.CONTAINER_CUSTODY : Wait.FOOD_STOCK);
    }
}

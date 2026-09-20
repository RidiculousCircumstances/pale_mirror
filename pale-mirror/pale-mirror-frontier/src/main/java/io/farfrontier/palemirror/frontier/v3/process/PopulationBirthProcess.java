package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Bounded demographic growth: one physical, exact-food permit at a time per settlement.
 * A birth exists only after the owned stack is durably observed consumed.
 */
public final class PopulationBirthProcess {
    public static final String BREAD = "minecraft:bread";

    private PopulationBirthProcess() { }

    public static ScheduledAction review(SubjectId settlementId, int ordinal, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resident-birth-review-" + suffix(settlementId) + "-" + ordinal), new SimInstant(dueAt), 0,
                settlementId, "frontier.population.birth.review", 1);
    }

    public static List<ProposedEvent> planReview(FrontierWorldState state, ScheduledAction action) {
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), action.subject());
        List<ProposedEvent> events = new java.util.ArrayList<>();
        events.add(schedule(review(settlement.id(), nextOrdinal(action), action.dueAt().ticks() + state.bootstrap().ruleset().cadence().populationBirthReviewInterval())));
        if (hasActiveJob(state, settlement.id()) || !hasHousing(state, settlement.id())) return List.copyOf(events);
        // A retained replica is evidence, not a spending authority.  The one
        // exceptional boundary is an actually live physical custodian: do not
        // create a second exact-item consumer while that owner is responsible
        // for the chest.  Once it is safely released, COLD planning remains
        // eligible even if its presentation surface is UNMATERIALIZED.
        SubjectId depot = FrontierWorldState.depotId(settlement.id());
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot)) return List.copyOf(events);
        if (ReferenceContainerCustody.isReferenceContainer(state, depot)
                && ReferenceContainerCustody.hasLiveCustody(state, depot)) return List.copyOf(events);
        Optional<ExactItemStack> food = food(state, settlement.id());
        if (food.isEmpty()) return List.copyOf(events);
        Household household = household(state, settlement.id());
        if (household == null) return List.copyOf(events);
        List<SubjectId> participants = participants(state, household);
        if (participants.isEmpty()) return List.copyOf(events);
        int ordinal = nextOrdinal(action);
        int placementOrdinal = Math.toIntExact(state.humanPopulation().residents().values().stream()
                .filter(resident -> resident.settlementId().equals(settlement.id())).count());
        ResidentBirthJob job = job(state.bootstrap().bounds(), state.bootstrap().terrain(), settlement,
                Math.toIntExact(SettlementFacilityCapability.housingCapacity(state, settlement.id())), household, food.orElseThrow(), ordinal, placementOrdinal,
                action.dueAt().ticks() + state.bootstrap().ruleset().cadence().populationBirthCompletionDelay(), participants, homeFacility(settlement));
        events.add(new ProposedEvent(settlement.id(), new ResidentBirthStarted(job)));
        if (coldFoodCustody(state, job)) {
            events.add(new ProposedEvent(settlement.id(), new ResidentBirthFoodConsumed(job.id(), job.foodItemId())));
            events.add(schedule(complete(job, action.dueAt().ticks() + state.bootstrap().ruleset().cadence().populationBirthCompletionDelay())));
            return List.copyOf(events);
        }
        PhysicalIntent intent = new PhysicalIntent(job.consumptionIntentId(), PhysicalIntentKind.EXACT_ITEM_CONSUMPTION,
                PhysicalIntentStatus.PREPARED, job.id(), PhysicalIntentRoleBinding.populationBirthConsumption(job.id(), job.foodItemId()), fixed(job.position()), 0,
                PhysicalPostcondition.EXACT_ITEM_CONSUMED_OBSERVED, io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.POPULATION_BIRTH);
        events.add(new ProposedEvent(settlement.id(), new PhysicalIntentPrepared(intent)));
        return List.copyOf(events);
    }

    public static List<ProposedEvent> planTransition(FrontierWorldState state, PhysicalIntent intent, PhysicalIntentTransition transition, long now) {
        ResidentBirthJob job = jobForIntent(state, intent);
        ProposedEvent physical = new ProposedEvent(job.settlementId(), transition);
        return List.of(physical);
    }

    public static List<ProposedEvent> planCompletion(FrontierWorldState state, ScheduledAction action) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(action.subject());
        if (job == null) throw new IllegalStateException("resident birth completion has no active permit: " + action.subject().value());
        if (job.stage() != HouseholdBirthStage.DUE) throw new IllegalStateException("resident birth completion is not due: " + action.subject().value());
        if (!hasCompletedFoodReceipt(state, job)) throw new IllegalStateException("resident birth completion has no completed food receipt");
        // A HOT permit's resident is admitted by the exact native household observation, never
        // by an elapsed COLD schedule.  The schedule remains the COLD completion driver only.
        if (state.physicalIntents().containsKey(job.consumptionIntentId())) return List.of();
        return List.of(new ProposedEvent(job.settlementId(), new ResidentBorn(job.resident(), job.position())));
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, ResidentBirthStarted started) {
        ResidentBirthJob job = started.job();
        if (!subject.equals(job.settlementId()) || !hasHousing(state, job.settlementId()) || !food(state, job.settlementId()).map(item -> item.id().equals(job.foodItemId())).orElse(false)) {
            throw new IllegalArgumentException("resident birth start lacks owned active food and housing");
        }
        if (state.structureConditions().get(job.homeFacilityId()) != StructureCondition.INTACT
                || job.participantIds().stream().anyMatch(participant -> state.actorLocations().get(participant).condition().status() != ActorLifeStatus.ALIVE)) {
            throw new IllegalArgumentException("resident birth start lacks an intact home and living retained participants");
        }
        return state.startResidentBirth(job);
    }

    public static FrontierWorldState reduceColdFoodConsumed(FrontierWorldState state, SubjectId subject, ResidentBirthFoodConsumed consumed) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(consumed.jobId());
        if (job == null || !subject.equals(job.settlementId()) || job.stage() != HouseholdBirthStage.PREPARING || !job.foodItemId().equals(consumed.itemId())
                || !coldFoodCustody(state, job)) {
            throw new IllegalArgumentException("cold birth food receipt lacks its exact COLD permit");
        }
        ExactItemStack item = state.inventory().items().get(consumed.itemId()); SubjectId depot = FrontierWorldState.depotId(job.settlementId());
        if (item == null || !BREAD.equals(item.itemKind()) || item.count() < 1 || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !slot.containerId().equals(depot)) throw new IllegalArgumentException("cold birth food receipt lacks its exact depot stack");
        HumanPopulation population = state.humanPopulation().transitionBirth(job.id(), HouseholdBirthStage.CARE)
                .transitionBirth(job.id(), HouseholdBirthStage.DUE);
        return state.withInventory(state.inventory().consume(item.id(), 1)).withHumanPopulation(population);
    }

    public static FrontierWorldState reduceCancelled(FrontierWorldState state, SubjectId subject, ResidentBirthCancelled cancelled) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(cancelled.jobId());
        if (job == null || !subject.equals(job.settlementId())) throw new IllegalArgumentException("resident birth cancellation lacks its settlement permit");
        PhysicalIntent intent = state.physicalIntents().get(job.consumptionIntentId());
        if (intent == null || intent.status() != PhysicalIntentStatus.UNKNOWN_AFTER_RESTART) {
            throw new IllegalArgumentException("resident birth cancellation requires unknown physical food result");
        }
        return state.cancelResidentBirth(job.id());
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, PhysicalIntent intent) {
        ResidentBirthJob job = jobForIntent(state, intent);
        if (!subject.equals(job.settlementId())
                || !intent.roles().equals(PhysicalIntentRoleBinding.populationBirthConsumption(job.id(), job.foodItemId()))
                || !food(state, job.settlementId())
                .map(item -> item.id().equals(job.foodItemId())).orElse(false)) {
            throw new IllegalArgumentException("resident birth food intent does not bind an active owned stack");
        }
        FrontierWorldState prepared = state.preparePhysicalIntent(intent);
        return prepared.withHumanPopulation(prepared.humanPopulation().transitionBirth(job.id(), HouseholdBirthStage.CARE));
    }

    /** Advances the retained household permit only after its exact physical food receipt is durable. */
    public static FrontierWorldState reduceConfirmedFoodReceipt(FrontierWorldState state, SubjectId subject, PhysicalIntentId intentId) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().values().stream()
                .filter(candidate -> candidate.consumptionIntentId().equals(intentId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("resident birth food receipt has no active permit"));
        PhysicalIntent intent = state.physicalIntents().get(intentId);
        if (!subject.equals(job.settlementId()) || (job.stage() != HouseholdBirthStage.CARE && job.stage() != HouseholdBirthStage.UNKNOWN_AFTER_RESTART) || intent == null
                || intent.status() != PhysicalIntentStatus.CONFIRMED
                || !intent.roles().equals(PhysicalIntentRoleBinding.populationBirthConsumption(job.id(), job.foodItemId()))
                || !(state.physicalObservations().get(intent.postconditionObservationId().orElse(null)) instanceof ExactItemConsumedObservation consumed)
                || !consumed.itemId().equals(job.foodItemId()) || consumed.consumedCount() != 1
                || state.inventory().items().get(job.foodItemId()) == null
                || state.inventory().items().get(job.foodItemId()).count() != consumed.countBefore()) {
            throw new IllegalArgumentException("resident birth food receipt does not confirm its exact CARE permit");
        }
        return state.withInventory(state.inventory().consume(job.foodItemId(), consumed.consumedCount()))
                .withHumanPopulation(state.humanPopulation().transitionBirth(job.id(), HouseholdBirthStage.DUE));
    }

    /** Records the population-owned ambiguity stage without inventing a resident or food outcome. */
    public static FrontierWorldState reduceRecoveryUnknown(FrontierWorldState state, SubjectId subject, PhysicalIntentId intentId) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().values().stream()
                .filter(candidate -> candidate.consumptionIntentId().equals(intentId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("resident birth recovery has no active permit"));
        PhysicalIntent intent = state.physicalIntents().get(intentId);
        if (!subject.equals(job.settlementId()) || intent == null || intent.status() != PhysicalIntentStatus.UNKNOWN_AFTER_RESTART
                || !intent.roles().equals(PhysicalIntentRoleBinding.populationBirthConsumption(job.id(), job.foodItemId()))) {
            throw new IllegalArgumentException("resident birth recovery does not retain its exact CARE permit");
        }
        return state.withHumanPopulation(state.humanPopulation().transitionBirth(job.id(), HouseholdBirthStage.UNKNOWN_AFTER_RESTART));
    }

    public static FrontierWorldState reduceBorn(FrontierWorldState state, SubjectId subject, ResidentBorn birth) {
        if (!subject.equals(birth.resident().settlementId())) throw new IllegalArgumentException("resident birth lacks its settlement owner");
        ResidentBirthJob job = state.humanPopulation().birthJobs().values().stream()
                .filter(value -> value.resident().equals(birth.resident()) && value.position().equals(birth.position())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("resident birth has no active exact permit"));
        if (job.stage() != HouseholdBirthStage.DUE) throw new IllegalArgumentException("resident birth is not due");
        if (!hasCompletedFoodReceipt(state, job)) throw new IllegalArgumentException("resident birth food has no completed retained receipt");
        FrontierWorldState transitioning = state.withHumanPopulation(state.humanPopulation()
                .transitionBirth(job.id(), HouseholdBirthStage.BIRTH_TRANSITION));
        return transitioning.completeResidentBirth(transitioning.humanPopulation().birthJobs().get(job.id()));
    }

    /** Completes only the materialized branch after its retained household scene observed the newborn body. */
    public static FrontierWorldState reduceObservedBirth(FrontierWorldState state, SubjectId subject, HouseholdBirthObserved observed) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(observed.jobId());
        if (job == null || !subject.equals(job.settlementId()) || job.stage() != HouseholdBirthStage.DUE
                || !hasCompletedFoodReceipt(state, job)) {
            throw new IllegalArgumentException("household birth observation has no due exact permit");
        }
        PhysicalIntent intent = state.physicalIntents().get(job.consumptionIntentId());
        if (intent == null || intent.status() != PhysicalIntentStatus.CONFIRMED) {
            throw new IllegalArgumentException("household birth observation may not complete a COLD permit");
        }
        SceneLease lease = state.sceneLeases().get(observed.leaseId());
        if (lease == null || lease.status() != SceneLeaseStatus.HOT || !FrontierSceneBehaviors.isHouseholdBirth(lease)
                || !FrontierSceneBehaviors.householdBirth(lease).jobId().equals(job.id())
                || !lease.handoffPosition().equals(job.position())
                || !lease.members().stream().map(SceneMember::actorId).collect(java.util.stream.Collectors.toSet())
                        .equals(new java.util.LinkedHashSet<>(job.participantIds()))
                || !observed.newbornEntityId().equals(SceneLease.deterministicEntityId(lease.worldId(), job.resident().id()))) {
            throw new IllegalArgumentException("household birth observation does not match its retained HOT family and newborn body");
        }
        FrontierWorldState transitioning = state.withHumanPopulation(state.humanPopulation()
                .transitionBirth(job.id(), HouseholdBirthStage.BIRTH_TRANSITION));
        return transitioning.completeResidentBirth(transitioning.humanPopulation().birthJobs().get(job.id()));
    }

    public static ResidentBirthJob jobForIntent(FrontierWorldState state, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.EXACT_ITEM_CONSUMPTION) throw new IllegalArgumentException("resident birth has invalid physical intent kind");
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(intent.causeSubjectId());
        if (job == null || HumanPopulation.terminalBirth(job) || !job.consumptionIntentId().equals(intent.id())) {
            throw new IllegalArgumentException("resident birth food intent has no active permit");
        }
        return job;
    }

    private static boolean hasActiveJob(FrontierWorldState state, SubjectId settlementId) {
        return state.humanPopulation().birthJobs().values().stream().anyMatch(job -> job.settlementId().equals(settlementId) && !HumanPopulation.terminalBirth(job));
    }

    private static boolean hasHousing(FrontierWorldState state, SubjectId settlementId) {
        return SettlementFacilityCapability.livingResidents(state, settlementId) < SettlementFacilityCapability.housingCapacity(state, settlementId);
    }

    private static Optional<ExactItemStack> food(FrontierWorldState state, SubjectId settlementId) {
        SubjectId depot = FrontierWorldState.depotId(settlementId);
        boolean referenceDepot = ReferenceContainerCustody.isReferenceContainer(state, depot);
        if (referenceDepot && ReferenceContainerCustody.blocksCanonicalUse(state, depot)) return Optional.empty();
        return state.inventory().items().values().stream().sorted(Comparator.comparing(ExactItemStack::id)).filter(item -> BREAD.equals(item.itemKind())
                && item.count() >= 1 && item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(depot)
                // A supply contract owns its exact export obligation.  Birth must wait for a
                // different owned bread stack rather than shaving the contract below its
                // retained count and silently starving its already admitted cargo lifecycle.
                && !reservedForSupplyContract(state, settlementId, item)
                && !reservedForPendingBreadCargo(state, settlementId, item)
                && (referenceDepot || state.inventory().surfaces().get(depot).status() == ContainerSurfaceStatus.ACTIVE)).findFirst();
    }

    private static boolean reservedForSupplyContract(FrontierWorldState state, SubjectId settlementId, ExactItemStack item) {
        return state.contracts().values().stream().anyMatch(contract -> contract.settlementId().equals(settlementId)
                && contract.itemKind().equals(item.itemKind()) && contract.status() != ContractStatus.DELIVERED
                && contract.status() != ContractStatus.INTERRUPTED && item.count() == contract.itemCount());
    }

    /**
     * A pending cargo task has not emitted its contract yet, but it has already retained one
     * indivisible 64-bread export unit by task identity.  A different 64-stack is eligible only
     * when the depot has more such units than its exact pending cargo task count.
     */
    private static boolean reservedForPendingBreadCargo(FrontierWorldState state, SubjectId settlementId, ExactItemStack item) {
        if (item.count() != 64) return false;
        long cargoTasks = state.strategicPlans().tasks().values().stream().filter(task -> task.ownerId().equals(settlementId)
                && task.kind() == StrategicTaskKind.PREPARE_BREAD_CARGO
                && (task.status() == StrategicTaskStatus.PENDING || task.status() == StrategicTaskStatus.ACTIVE)).count();
        if (cargoTasks == 0L) return false;
        SubjectId depot = FrontierWorldState.depotId(settlementId);
        long cargoStacks = state.inventory().items().values().stream().filter(candidate -> BREAD.equals(candidate.itemKind()) && candidate.count() == 64
                && candidate.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(depot)).count();
        return cargoStacks <= cargoTasks;
    }

    private static boolean coldFoodCustody(FrontierWorldState state, ResidentBirthJob job) {
        SubjectId depot = FrontierWorldState.depotId(job.settlementId());
        // A released reference replica is not a spending authority, but an ACTIVE canonical
        // surface still requires its exact physical receipt.  COLD semantics begin only when
        // the owned depot itself is unmaterialized and no live custodian holds it.
        return state.inventory().surfaces().get(depot).status() == ContainerSurfaceStatus.UNMATERIALIZED
                && (!ReferenceContainerCustody.isReferenceContainer(state, depot)
                || !ReferenceContainerCustody.hasLiveCustody(state, depot));
    }

    /** A missing physical intent at DUE is the durable COLD semantic receipt; a retained intent must be exactly confirmed. */
    private static boolean hasCompletedFoodReceipt(FrontierWorldState state, ResidentBirthJob job) {
        PhysicalIntent intent = state.physicalIntents().get(job.consumptionIntentId());
        return intent == null ? job.stage() == HouseholdBirthStage.DUE : intent.status() == PhysicalIntentStatus.CONFIRMED;
    }

    private static Household household(FrontierWorldState state, SubjectId settlementId) {
        return state.humanPopulation().households().values().stream().filter(value -> value.settlementId().equals(settlementId))
                .min(Comparator.comparingLong((Household value) -> state.humanPopulation().residents().values().stream()
                        .filter(resident -> resident.householdId().equals(value.id())).count()).thenComparing(Household::id)).orElse(null);
    }

    private static ResidentBirthJob job(WorldBounds bounds, TerrainSurfacePlan terrain, Settlement settlement, int housingBeds,
                                        Household household, ExactItemStack food, int ordinal, int placementOrdinal, long birthTick,
                                        List<SubjectId> participants, SubjectId homeFacility) {
        String suffix = suffix(settlement.id()) + "-" + ordinal;
        ResidentProfile resident = new ResidentProfile(new SubjectId("resident:" + suffix(settlement.id()) + "-born-" + ordinal), household.id(), settlement.id(), ResidentRole.FARMER,
                birthTick, HumanPopulation.birthSkills(ordinal));
        return new ResidentBirthJob(new SubjectId("job:resident-birth-" + suffix), settlement.id(), household.id(), food.id(),
                new PhysicalIntentId("intent:resident-birth-food-" + suffix), resident,
                FrontierSettlementActorSlots.residentSlot(bounds, terrain, settlement, housingBeds, placementOrdinal), participants, homeFacility,
                placementOrdinal % housingBeds, HouseholdBirthStage.PREPARING);
    }

    private static List<SubjectId> participants(FrontierWorldState state, Household household) {
        return state.humanPopulation().residents().values().stream().filter(resident -> resident.householdId().equals(household.id()))
                .filter(resident -> state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE)
                .filter(resident -> !FrontierWorldStateSupport.activeOperationClaim(state, resident.id()))
                .filter(resident -> !FrontierWorldStateSupport.activePatrolClaim(state, resident.id()))
                .filter(resident -> !FrontierWorldStateSupport.activeEmploymentClaim(state, resident.id()))
                .filter(resident -> !FrontierSceneAdmission.reserved(state, resident.id()))
                .map(ResidentProfile::id).sorted().limit(2).toList();
    }
    private static SubjectId homeFacility(Settlement settlement) {
        return settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HOUSING).map(SettlementStructure::id).sorted().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("birth household has no semantic housing facility"));
    }

    private static int nextOrdinal(ScheduledAction action) {
        String prefix = "schedule:resident-birth-review-" + suffix(action.subject()) + "-";
        if (!action.id().value().startsWith(prefix)) throw new IllegalStateException("resident birth review has invalid stable identity");
        return Math.addExact(Integer.parseInt(action.id().value().substring(prefix.length())), 1);
    }

    private static ScheduledAction complete(ResidentBirthJob job, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resident-birth-complete-" + job.id().value().substring("job:".length())), new SimInstant(dueAt), 0,
                job.id(), "frontier.population.birth.complete", 1);
    }

    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private static FixedPosition fixed(BlockPosition position) { return new FixedPosition(FixedScalar.whole(position.x()), FixedScalar.whole(position.y()), FixedScalar.whole(position.z())); }
    private static String suffix(SubjectId settlementId) { return settlementId.value().substring("settlement:".length()); }
}

package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleCatalog;
import io.farfrontier.palemirror.frontier.v3.model.*;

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
 * Bounded demographic growth: one canonical, exact-portion food commitment at a time per settlement.
 * The semantic food consequence is durable before its delayed resident admission; a serialized
 * depot replica is only a later projection of that current canonical balance.
 */
public final class PopulationBirthProcess {
    public static final String BREAD = "minecraft:bread";

    private PopulationBirthProcess() { }

    /** The permit already consumed its ration. Completion validates only this
     * household/output and the settlement's current housing boundary. */
    private record CompletionInputs(FrontierBootstrap bootstrap, ResidentBirthJob job, Household household,
            ResidentProfile outputResident, ActorLocation outputActor, int living, int housing) {
        static CompletionInputs capture(FrontierWorldState state, SubjectId id) {
            var job = state.humanPopulation().birthJobs().get(id);
            return job == null ? new CompletionInputs(state.bootstrap(), null, null, null, null, 0, 0)
                    : new CompletionInputs(state.bootstrap(), job, state.humanPopulation().households().get(job.householdId()),
                            state.humanPopulation().resident(job.resident().id()), state.actorLocations().get(job.resident().id()),
                            SettlementFacilityCapability.livingResidents(state, job.settlementId()),
                            SettlementFacilityCapability.housingCapacity(state, job.settlementId()));
        }
    }

    static FrontierScheduledPlanner completionPlanner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return planCompletion(state, action);
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> preparation(
                    FrontierWorldState state, ScheduledAction action, SimInstant at) {
                if (state.humanPopulation().birthJobs().containsKey(action.subject())) return Optional.empty();
                return Optional.of(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready(
                        () -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())))));
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                    FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var job = state.humanPopulation().birthJobs().get(action.subject());
                if (job == null) return Optional.empty();
                if (!complete(job, job.resident().birthTick()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("birth completion lacks its exact permit clock");
                var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, job.settlementId());
                return Optional.of(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory.owned(owner, () -> {
                    var input = CompletionInputs.capture(state, action.subject());
                    if (input.outputResident() != null || input.outputActor() != null)
                        throw new IllegalArgumentException("birth permit collides with an admitted output identity");
                    if (input.living() >= input.housing())
                        return io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory.Completion.waiting(
                                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<>(action,
                                        java.util.Set.of(input.job().settlementId(), input.job().id()),
                                        current -> input.equals(CompletionInputs.capture(current, action.subject()))));
                    return DeadlineScheduledAdvice.capture(owner, state, action, at,
                            current -> CompletionInputs.capture(current, action.subject()), () -> planCompletion(state, action)).prepare();
                }));
            }
        };
    }

    public static ScheduledAction review(SubjectId settlementId, int ordinal, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resident-birth-review-" + suffix(settlementId) + "-" + ordinal), new SimInstant(dueAt), 0,
                settlementId, "frontier.population.birth.review", 1);
    }

    public static List<ProposedEvent> planReview(FrontierWorldState state, ScheduledAction action) {
        return planReview(state, action, action.dueAt().ticks());
    }
    public static List<ProposedEvent> planReview(FrontierWorldState state, ScheduledAction action, long atTick) {
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), action.subject());
        List<ProposedEvent> events = new java.util.ArrayList<>();
        events.add(schedule(review(settlement.id(), nextOrdinal(action), atTick + state.bootstrap().ruleset().cadence().populationBirthReviewInterval())));
        if (hasActiveJob(state, settlement.id()) || !hasHousing(state, settlement.id())) return List.copyOf(events);
        // Growth is discretionary; the common food policy protects existing residents first.
        if (!SettlementFoodPolicy.allowsPopulationGrowth(state, settlement.id(), atTick)) return List.copyOf(events);
        Optional<ColdResourceConsumption> food = food(state, settlement);
        if (food.isEmpty()) return List.copyOf(events);
        Household household = household(state, settlement.id());
        if (household == null) return List.copyOf(events);
        int ordinal = nextOrdinal(action);
        int placementOrdinal = Math.toIntExact(state.humanPopulation().residents().values().stream()
                .filter(resident -> resident.settlementId().equals(settlement.id())).count());
        ResidentBirthJob job = job(state.bootstrap().bounds(), state.bootstrap().terrain(), settlement,
                Math.toIntExact(SettlementFacilityCapability.housingCapacity(state, settlement.id())), household, food.orElseThrow(), ordinal, placementOrdinal,
                atTick + state.bootstrap().ruleset().cadence().populationBirthCompletionDelay(),
                state.bootstrap().ruleset().residentLife(), state.bootstrap().seed());
        events.add(new ProposedEvent(settlement.id(), new ResidentBirthStarted(job)));
        events.add(schedule(complete(job, atTick + state.bootstrap().ruleset().cadence().populationBirthCompletionDelay())));
        return List.copyOf(events);
    }

    public static List<ProposedEvent> planCompletion(FrontierWorldState state, ScheduledAction action) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(action.subject());
        if (job == null) throw new IllegalStateException("resident birth completion has no active permit: " + action.subject().value());
        if (!complete(job, job.resident().birthTick()).equals(action))
            throw new IllegalArgumentException("resident birth completion lacks its exact retained schedule");
        return List.of(new ProposedEvent(job.settlementId(), new ResidentBorn(job.id(), job.resident(), job.position(),
                new io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity(job.resident().id(),
                        io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity.Kind.RESIDENT))),
                schedule(ResidentNeedProcess.review(job.resident().id(), ResidentNutrition.nourishedAtTick(job.resident().birthTick())
                        .nextThresholdTick(state.bootstrap().ruleset().residentLife(),
                                job.resident().characteristics().effectiveMetabolismPermille(job.resident().birthTick())))),
                schedule(ResidentActivityProcess.review(job.resident().id(), Math.addExact(job.resident().birthTick(), 1L))));
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, ResidentBirthStarted started, long atTick) {
        ResidentBirthJob job = started.job();
        if (!subject.equals(job.settlementId()) || !hasHousing(state, job.settlementId())
                || !SettlementFoodPolicy.allowsPopulationGrowth(state, job.settlementId(), atTick)
                || !ColdResourceConsumptionSupport.available(state, job.food(), java.util.Set.of(ResourceStorageRole.WAREHOUSE))) {
            throw new IllegalArgumentException("resident birth start lacks unfenced canonical food and housing");
        }
        // This is one semantic event: retain the exact pending resident and
        // atomically commit exactly one ration.  No PhysicalIntent is created,
        // so an unvisited replica cannot fence the rest of its stack from COLD
        // provisioning or turn a player visit into demographic eligibility.
        ExactInventory consumed = ColdResourceConsumptionSupport.consume(state, job.food(), java.util.Set.of(ResourceStorageRole.WAREHOUSE));
        return state.startResidentBirth(job).withInventory(consumed);
    }

    public static FrontierWorldState reduceBorn(FrontierWorldState state, SubjectId subject, ResidentBorn birth) {
        if (!subject.equals(birth.resident().settlementId())) throw new IllegalArgumentException("resident birth lacks its settlement owner");
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(birth.jobId());
        if (job == null || !job.settlementId().equals(subject)
                || !job.resident().equals(birth.resident()) || !job.position().equals(birth.position()))
            throw new IllegalArgumentException("resident birth has no active exact job and output");
        return state.completeResidentBirth(job);
    }

    private static boolean hasActiveJob(FrontierWorldState state, SubjectId settlementId) {
        return state.humanPopulation().birthJobs().values().stream().anyMatch(job -> job.settlementId().equals(settlementId));
    }

    private static boolean hasHousing(FrontierWorldState state, SubjectId settlementId) {
        return SettlementFacilityCapability.livingResidents(state, settlementId) < SettlementFacilityCapability.housingCapacity(state, settlementId);
    }

    private static Optional<ColdResourceConsumption> food(FrontierWorldState state, Settlement settlement) {
        return ColdResourceConsumptionSupport.select(state, settlement.id(), BREAD, 1,
                new SurfaceAnchor(settlement.anchor()), java.util.Set.of(ResourceStorageRole.WAREHOUSE));
    }

    private static Household household(FrontierWorldState state, SubjectId settlementId) {
        return state.humanPopulation().households().values().stream().filter(value -> value.settlementId().equals(settlementId))
                .min(Comparator.comparingLong((Household value) -> state.humanPopulation().residents().values().stream()
                        .filter(resident -> resident.householdId().equals(value.id())).count()).thenComparing(Household::id)).orElse(null);
    }

    private static ResidentBirthJob job(WorldBounds bounds, TerrainSurfacePlan terrain, Settlement settlement, int housingBeds,
                                        Household household, ColdResourceConsumption food, int ordinal, int placementOrdinal, long birthTick,
                                        FrontierRuleset.ResidentLife residentLife, long seed) {
        String suffix = suffix(settlement.id()) + "-" + ordinal;
        SubjectId residentId = new SubjectId("resident:" + suffix(settlement.id()) + "-born-" + ordinal);
        ResidentProfile resident = new ResidentProfile(residentId, household.id(), settlement.id(), ResidentRole.FARMER,
                ResidentNames.create(seed, residentId),
                birthTick, HumanPopulation.birthSkills(ordinal),CombatStyleCatalog.standard().forBirth(seed,residentId),CombatProfileGeneration.create(seed,residentId.value().hashCode()))
                .withCharacteristics(ResidentCharacteristics.initial(residentLife,
                        new SubjectId("resident:" + suffix(settlement.id()) + "-born-" + ordinal)));
        return new ResidentBirthJob(new SubjectId("job:resident-birth-" + suffix), settlement.id(), household.id(), food,
                new SubjectId("commitment:resident-birth-food-" + suffix), resident,
                FrontierSettlementActorSlots.residentSlot(bounds, terrain, settlement, housingBeds, placementOrdinal));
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
    private static String suffix(SubjectId settlementId) { return settlementId.value().substring("settlement:".length()); }
}

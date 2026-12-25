package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Exact admission boundary for a household birth's retained people, home and food permit. */
public final class FrontierHouseholdBirthSceneSupport {
    private FrontierHouseholdBirthSceneSupport() { }

    public static List<Candidate> candidates(FrontierWorldState state) {
        return state.humanPopulation().birthJobs().values().stream().sorted(java.util.Comparator.comparing(ResidentBirthJob::id))
                .map(job -> candidate(state, job)).flatMap(Optional::stream).toList();
    }

    public static Optional<Candidate> candidate(FrontierWorldState state, ResidentBirthJob job) {
        if (HumanPopulation.terminalBirth(job) || job.stage() != HouseholdBirthStage.CARE || hasScene(state, job.id())) return Optional.empty();
        PhysicalIntent intent = state.physicalIntents().get(job.consumptionIntentId());
        if (intent == null || intent.status() != PhysicalIntentStatus.PREPARED
                || state.structureConditions().get(job.homeFacilityId()) != StructureCondition.INTACT) return Optional.empty();
        Map<SubjectId, BlockPosition> positions = new LinkedHashMap<>();
        for (SubjectId participant : job.participantIds()) {
            ActorLocation actor = state.actorLocations().get(participant);
            if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE) return Optional.empty();
            positions.put(participant, actor.supportingSurface().support());
        }
        return Optional.of(new Candidate(job.id(), job.settlementId(), job.homeFacilityId(), job.position(), Map.copyOf(positions)));
    }

    public static ResidentBirthJob require(FrontierWorldState state, HouseholdBirthSceneCause cause) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(cause.jobId());
        if (job == null || HumanPopulation.terminalBirth(job)) throw new IllegalArgumentException("household birth scene has no active exact permit");
        return job;
    }

    public static SubjectId owner(FrontierWorldState state, HouseholdBirthSceneCause cause) { return require(state, cause).settlementId(); }

    /**
     * A completed observation retires its birth permit before the same HOT family can naturally
     * drain back to its carried duties.  The retained participant roster is therefore the
     * terminal owner witness: it resolves the original settlement without recreating a job or
     * allowing a foreign settlement to release the bodies.
     */
    public static SubjectId owner(FrontierWorldState state, HouseholdBirthSceneCause cause, SceneLease lease) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(cause.jobId());
        if (job != null && !HumanPopulation.terminalBirth(job)) return job.settlementId();
        Set<SubjectId> members = lease.members().stream().map(SceneMember::actorId).collect(java.util.stream.Collectors.toSet());
        return state.bootstrap().settlements().stream().filter(settlement -> settlement.residents().stream()
                        .map(Resident::id).collect(java.util.stream.Collectors.toSet()).containsAll(members))
                .map(Settlement::id).findFirst().orElseThrow(() -> new IllegalArgumentException(
                        "completed household birth scene cannot resolve its retained settlement owner"));
    }

    public static void validatePrepared(FrontierWorldState state, SceneLease lease) {
        ResidentBirthJob job = require(state, FrontierSceneBehaviors.householdBirth(lease));
        Candidate candidate = candidate(state, job).orElseThrow(() -> new IllegalArgumentException("household birth scene has no exact COLD-ready permit"));
        Set<SubjectId> members = lease.members().stream().map(SceneMember::actorId).collect(java.util.stream.Collectors.toSet());
        if (!lease.handoffPosition().equals(candidate.birthPosition()) || !members.equals(candidate.memberPositions().keySet())
                || !lease.memberPositions().equals(SceneLease.bodiesAboveSupportCells(candidate.memberPositions()))) {
            throw new IllegalArgumentException("household birth scene must retain its exact participants and birth position");
        }
    }

    public static boolean permitsCurrentConsumptionIntent(FrontierWorldState state, PhysicalIntent intent) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(intent.causeSubjectId());
        if (job == null || HumanPopulation.terminalBirth(job) || !job.consumptionIntentId().equals(intent.id())) return false;
        return state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isHouseholdBirth)
                .filter(lease -> FrontierSceneBehaviors.householdBirth(lease).jobId().equals(job.id()))
                .anyMatch(lease -> job.stage() == HouseholdBirthStage.CARE && lease.status() == SceneLeaseStatus.HOT
                        // After a crash neither provider may invent a result. The already-retained
                        // exact scene can only permit natural inspection of the same physical slot.
                        || job.stage() == HouseholdBirthStage.UNKNOWN_AFTER_RESTART && lease.status() == SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
    }

    private static boolean hasScene(FrontierWorldState state, SubjectId jobId) {
        return state.sceneLeases().values().stream().filter(lease -> lease.status() != SceneLeaseStatus.CLOSED)
                .filter(FrontierSceneBehaviors::isHouseholdBirth)
                .anyMatch(lease -> FrontierSceneBehaviors.householdBirth(lease).jobId().equals(jobId));
    }

    public record Candidate(SubjectId jobId, SubjectId settlementId, SubjectId homeFacilityId, BlockPosition birthPosition,
                            Map<SubjectId, BlockPosition> memberPositions) { }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ReplanEvidence.Cause;

/** Evaluation of the first eligible optional review. Actual execution rights,
 * canonical admission and existing choice invalidation are always independent. */
final class FrontierV3ReviewDecision {
    private FrontierV3ReviewDecision() { }
    enum Health { HEALTHY, WAITING, AT_RISK, DEGRADED, INVALID, COMPLETED }
    enum Action { ORIGINAL_REVIEW, PROPOSE_DEFER_OPTIONAL, PROPOSE_CLOSE_OPTIONAL }
    record Evidence(boolean validChoice, boolean nearestCovered, boolean confirmedWaiting, boolean distantAssessmentPending,
                    boolean localLoss, boolean obligationsComplete, boolean unresolved, boolean acceptedLocalPrefix,
                    Set<Cause> reasons, OptionalLong lastSafeStart) {
        Evidence { reasons = Set.copyOf(reasons); }
    }
    record Decision(Health health, Action action, boolean unresolved, OptionalLong lastSafeStart) { }

    static Decision evaluate(long tick, Evidence proof) {
        boolean time = proof.lastSafeStart().isPresent() && proof.lastSafeStart().getAsLong() > tick;
        Health health;
        if (!proof.validChoice()) health = Health.INVALID;
        else if (proof.obligationsComplete() && !proof.unresolved() && !proof.confirmedWaiting() && !proof.distantAssessmentPending())
            health = Health.COMPLETED;
        else if (proof.localLoss()) health = Health.DEGRADED;
        else if (!proof.nearestCovered() || proof.unresolved()) health = Health.AT_RISK;
        else if (proof.confirmedWaiting()) health = time ? Health.WAITING : Health.AT_RISK;
        else if (proof.distantAssessmentPending()) health = Health.AT_RISK;
        else health = Health.HEALTHY;

        boolean optionalOnly = proof.acceptedLocalPrefix() && proof.reasons().equals(Set.of(Cause.OPTIONAL_REFINEMENT))
                && !proof.unresolved() && proof.validChoice() && !proof.localLoss();
        Action action = Action.ORIGINAL_REVIEW;
        if (optionalOnly && health == Health.COMPLETED) action = Action.PROPOSE_CLOSE_OPTIONAL;
        else if (optionalOnly && proof.nearestCovered() && time) action = Action.PROPOSE_DEFER_OPTIONAL;
        return new Decision(health, action, proof.unresolved(), proof.lastSafeStart());
    }
}

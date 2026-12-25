package io.farfrontier.palemirror.frontier.v3.model.navigation;

/** Volatile calculation service requirement, never domain priority or movement permission. */
public enum PedestrianPlanningService {
    ORDINARY, PASSAGE_CLEARANCE, IMMEDIATE_REACTION, MOVEMENT_EXECUTION, LOCAL_ACTIVITY_PREPARATION, LOCAL_TRANSFER_ESTIMATE
}

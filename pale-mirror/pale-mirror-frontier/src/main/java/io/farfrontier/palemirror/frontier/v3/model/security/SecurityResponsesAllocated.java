package io.farfrontier.palemirror.frontier.v3.model.security;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
/** Exact policy selection and complete local evidence; application never repeats dispatch. */
public record SecurityResponsesAllocated(SubjectId home, SecurityAllocation allocation, long atTick) implements FrontierPayload {
    public static final String TYPE = "frontier.security.responses_allocated";
    public SecurityResponsesAllocated {
        Objects.requireNonNull(home); Objects.requireNonNull(allocation);
        if (!home.equals(allocation.inputs().home()) || !allocation.timeValid(atTick))
            throw new IllegalArgumentException("foreign or expired response declaration");
    }
    public Map<SubjectId, SecurityState.Response> responses() { return allocation.responsesAt(atTick); }
    public String type() { return TYPE; }
    public FrontierWorldState apply(FrontierWorldState state, SubjectId subject, long tick) {
        if (!home.equals(subject) || tick != atTick || !allocation.matches(state, tick))
            throw new IllegalArgumentException("stale or forged response allocation");
        return state.withChanges(FrontierWorldStateUpdate.begin().security(state.security().allocated(home, responses(), tick,
                state.bootstrap().ruleset().security())));
    }
}

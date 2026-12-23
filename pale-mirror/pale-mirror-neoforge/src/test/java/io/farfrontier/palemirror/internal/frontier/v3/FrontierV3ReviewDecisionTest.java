package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ReplanEvidence.Cause;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ReviewDecision.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReviewDecisionTest {
    private static Evidence evidence(Set<Cause> reasons, boolean local, boolean unknown, OptionalLong due,
            boolean valid, boolean lost) {
        return new Evidence(valid,true,true,false,lost,false,unknown,local,reasons,due);
    }
    @Test void onlyProvedLocalOptionalReviewCanBeProposedForDelay() {
        var optional = Set.of(Cause.OPTIONAL_REFINEMENT);
        var safe = evidence(optional,true,false,OptionalLong.of(950),true,false);
        assertEquals(Action.PROPOSE_DEFER_OPTIONAL,evaluate(930,safe).action());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(950,safe).action());
        assertEquals(Health.AT_RISK,evaluate(950,safe).health());
        assertEquals(Health.WAITING,evaluate(930,safe).health());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,evidence(optional,false,false,OptionalLong.of(950),true,false)).action());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,evidence(optional,true,true,OptionalLong.of(950),true,false)).action());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,evidence(optional,true,false,OptionalLong.empty(),true,false)).action());
        for(var cause:Cause.values()) if(cause!=Cause.OPTIONAL_REFINEMENT) {
            assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,evidence(Set.of(Cause.OPTIONAL_REFINEMENT,cause),true,false,OptionalLong.of(950),true,false)).action());
        }
        assertEquals(Health.INVALID,evaluate(930,evidence(optional,true,false,OptionalLong.of(950),false,false)).health());
        assertEquals(Health.DEGRADED,evaluate(930,evidence(optional,true,false,OptionalLong.of(950),true,true)).health());
    }
    @Test void aClosedQuestionCannotRetireOtherAlternativesOrUnconfirmedDeliveries() {
        var reasons = Set.of(Cause.OPTIONAL_REFINEMENT);
        var closed = new Evidence(true,true,false,false,false,true,false,true,reasons,OptionalLong.empty());
        assertEquals(Health.COMPLETED,evaluate(930,closed).health());
        assertEquals(Action.PROPOSE_CLOSE_OPTIONAL,evaluate(930,closed).action());
        var alternatives = new Evidence(true,true,false,true,false,true,false,true,reasons,OptionalLong.empty());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,alternatives).action());
        var waiting = new Evidence(true,true,true,false,false,true,false,true,reasons,OptionalLong.empty());
        assertEquals(Action.ORIGINAL_REVIEW,evaluate(930,waiting).action());
    }
}

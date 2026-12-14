package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Map;
import java.util.TreeMap;

/** Bounded scalar projection shared by graph and JFR. Never serialize a live
 * navigation provider, Optional internals or a captured owner state as facts. */
public final class OwnerAdmissionTrace {
    private OwnerAdmissionTrace() { }
    public static Map<String, Object> facts(OwnerAdmissionDecision decision) {
        var result = new TreeMap<String, Object>();
        result.put("state", decision.state().name()); result.put("reason", decision.reason());
        result.put("evidence", decision.evidence());
        result.put("evaluatedAtTick", decision.evaluatedAtTick()); result.put("exclusions", decision.exclusions());
        decision.condition().ifPresent(wait -> {
            var dependency = wait.dependency();
            result.put("expectedResult", wait.expectedResult().name()); result.put("dependencyType", dependency.getClass().getSimpleName());
            result.put("sinceTick", wait.sinceTick());
            result.put("producers", dependency.producers().stream().map(value -> value.kind() + "/" + value.subject().value()).sorted().limit(8).toList());
            result.put("producersTruncated", dependency.producers().size() > 8);
            if (dependency instanceof OwnerReviewDependency review) review.deadline().ifPresent(at -> result.put("deadline", at));
            if (dependency instanceof OwnerCalculationDependency calculation) result.put("resultKey", calculation.resultKey());
            if (dependency instanceof OwnerNavigationDependency navigation) result.put("resultKey", navigation.calculation().resultKey());
            if (dependency instanceof OwnerReplyDependency reply) result.put("resultKey", reply.resultKey());
        });
        return Map.copyOf(result);
    }
}

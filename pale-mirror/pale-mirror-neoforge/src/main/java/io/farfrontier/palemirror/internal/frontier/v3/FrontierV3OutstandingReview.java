package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ReplanEvidence.*;

/** Bounded intent to finish evaluating an accepted or provisional local choice.
 * These records have no execution authority. A deadline is a review boundary;
 * the last safe start still requires a conservative critical-path proof. */
final class FrontierV3OutstandingReview {
    private static final int MAX_DETAILS = 64;
    private FrontierV3OutstandingReview() { }

    record Request(FullReviewOrigin origin, long generation, String resultKey, long firstTick, long checkByTick,
            Set<Cause> causes, Map<String, Long> remaining, Set<String> unanswered, Set<String> expected,
            boolean incompleteDetail, String attemptedResult, long attemptGeneration, String status) {
        Request {
            Objects.requireNonNull(origin); Objects.requireNonNull(resultKey); Objects.requireNonNull(attemptedResult);
            Objects.requireNonNull(status); causes = Set.copyOf(causes); remaining = Map.copyOf(remaining);
            unanswered = Set.copyOf(unanswered); expected = Set.copyOf(expected);
            if (origin == FullReviewOrigin.NONE || generation < 0 || firstTick < 0 || checkByTick < 0 || attemptGeneration < -1
                    || causes.isEmpty() || resultKey.isBlank() || remaining.size() > MAX_DETAILS
                    || unanswered.size() > MAX_DETAILS || expected.size() > MAX_DETAILS)
                throw new IllegalArgumentException("invalid bounded production review intent");
        }
        static Request open(FullReviewOrigin origin, long generation, String resultKey, long tick, long boundary,
                Map<String, Long> remaining, Collection<String> unanswered, Collection<String> expected) {
            boolean overflow = remaining.size() > MAX_DETAILS || unanswered.size() > MAX_DETAILS || expected.size() > MAX_DETAILS;
            var bounded = new TreeMap<String, Long>(); remaining.entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(MAX_DETAILS)
                    .forEach(entry -> bounded.put(entry.getKey(), entry.getValue()));
            var causes = origin == FullReviewOrigin.LOCAL_PREFIX_ACCEPTED
                    ? Set.of(Cause.OPTIONAL_REFINEMENT) : Set.of(Cause.CURRENT_SUPPLY_CHANGED);
            return new Request(origin, generation, resultKey, tick, boundary, causes, bounded,
                    bounded(unanswered), bounded(expected), overflow, "", -1, "PENDING");
        }
        private static Set<String> bounded(Collection<String> values) {
            return Set.copyOf(values.stream().sorted().distinct().limit(MAX_DETAILS).toList());
        }
        Request reopen(Request current) {
            if (origin != current.origin) throw new IllegalArgumentException("incompatible review origins");
            if (generation != current.generation) {
                // A different choice is a recapture obligation, not compatible
                // data to union with an older generation's promises.
                return new Request(origin, current.generation, current.resultKey, firstTick, Math.min(checkByTick, current.checkByTick),
                        current.causes, current.remaining, current.unanswered, current.expected, true, "", -1, "GENERATION_RECHECK_REQUIRED");
            }
            var combined = EnumSet.copyOf(causes); combined.addAll(current.causes);
            var pending = new TreeSet<>(unanswered); pending.addAll(current.unanswered);
            var dependencies = new TreeSet<>(expected); dependencies.addAll(current.expected);
            return new Request(origin, current.generation, current.resultKey, firstTick, Math.min(checkByTick, current.checkByTick),
                    combined, current.remaining, bounded(pending), bounded(dependencies),
                    incompleteDetail || current.incompleteDetail || pending.size() > MAX_DETAILS || dependencies.size() > MAX_DETAILS,
                    "", -1, generation == current.generation ? "REQUEST_RETAINED" : "GENERATION_RECHECK_REQUIRED");
        }
        Request signal(long currentGeneration, Set<Cause> reasons, long boundary, Optional<String> result) {
            if (currentGeneration != generation) return new Request(origin, generation, resultKey, firstTick,
                    Math.min(checkByTick, boundary), causes, remaining, unanswered, expected, true,
                    result.orElse(attemptedResult), result.isPresent() ? currentGeneration : attemptGeneration, "GENERATION_RECHECK_REQUIRED");
            var combined = EnumSet.copyOf(causes); combined.addAll(reasons); combined.remove(Cause.FORECAST_DUE);
            String action = result.isPresent() ? "SEARCH_ADMITTED" : "REQUEST_RETAINED";
            return new Request(origin, generation, resultKey, firstTick, Math.min(checkByTick, boundary),
                    combined, remaining, unanswered, expected, incompleteDetail,
                    result.orElse(attemptedResult), result.isPresent() ? currentGeneration : attemptGeneration, action);
        }
        Request receipt(String result, boolean accepted, boolean complete, boolean reprojected,
                Collection<String> pendingAnswers, boolean currentPhysicalImage) {
            if (!attemptedResult.equals(result) || result.isBlank()) return this;
            String action = !accepted ? "OWNER_REFUSAL_RETAINED"
                    : !complete || !pendingAnswers.isEmpty() || incompleteDetail ? "PARTIAL_RESULT_RETAINED"
                    : reprojected || !currentPhysicalImage ? "REVALIDATION_REQUIRED"
                    : "FULL_RESULT_ACCEPTED_OTHER_DEPENDENCIES_UNRESOLVED";
            // R04 observes potential closure. It cannot retire a reason while
            // unexplained dependencies or obligations remain.
            var pending = new TreeSet<>(unanswered); pending.addAll(pendingAnswers);
            return new Request(origin, generation, resultKey, firstTick, checkByTick, causes, remaining,
                    bounded(pending), expected, incompleteDetail || pending.size() > MAX_DETAILS,
                    attemptedResult, attemptGeneration, action);
        }
    }
}

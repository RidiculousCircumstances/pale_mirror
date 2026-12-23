package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;

/** Game-time deadline evidence. An observed service percentile is not a
 * conservative completion bound. An unresolved stage requires original review. */
final class FrontierV3SafeReviewDeadline {
    private FrontierV3SafeReviewDeadline() { }

    record CriticalPath(long needAtTick, OptionalLong calculationAndAdmission, OptionalLong preparationAndDelivery,
                        OptionalLong reserve) {
        CriticalPath {
            if (needAtTick < 0 || negative(calculationAndAdmission) || negative(preparationAndDelivery) || negative(reserve))
                throw new IllegalArgumentException("negative production review timing");
        }
        private static boolean negative(OptionalLong value) { return value.isPresent() && value.getAsLong() < 0; }
        OptionalLong latestStart() {
            if (calculationAndAdmission.isEmpty() || preparationAndDelivery.isEmpty() || reserve.isEmpty())
                return OptionalLong.empty();
            // All stages must be complete before the need. Avoid overflow while
            // retaining immediate review if remaining game time is inadequate.
            long remaining = needAtTick;
            for (long duration : new long[]{calculationAndAdmission.getAsLong(), preparationAndDelivery.getAsLong(), reserve.getAsLong()}) {
                if (duration >= remaining) return OptionalLong.of(0);
                remaining -= duration;
            }
            return OptionalLong.of(remaining);
        }
    }
    record Assessment(OptionalLong lastSafeStart, String reason) {
        boolean permitsDelay(long tick) { return lastSafeStart.isPresent() && lastSafeStart.getAsLong() > tick; }
    }
    static Assessment assess(long tick, Collection<CriticalPath> paths, long programmeExpiry, long materialReview,
                             long obligationReview, long mandatoryAudit) {
        if (tick < 0 || programmeExpiry < 0 || materialReview < 0 || obligationReview < 0 || mandatoryAudit < 0)
            throw new IllegalArgumentException("negative production review boundary");
        long result = Math.min(Math.min(programmeExpiry, materialReview), Math.min(obligationReview, mandatoryAudit));
        if (result <= tick) return new Assessment(OptionalLong.of(result), "REVIEW_DUE");
        if (paths.isEmpty()) return new Assessment(OptionalLong.empty(), "CRITICAL_PATH_UNRESOLVED");
        for (var path : paths) {
            var start = path.latestStart();
            if (start.isEmpty()) return new Assessment(OptionalLong.empty(), "STAGE_COMPLETION_BOUND_UNKNOWN");
            result = Math.min(result, start.getAsLong());
        }
        return new Assessment(OptionalLong.of(result), result <= tick ? "REVIEW_DUE" : "OBSERVED_SAFE_BOUND");
    }
}

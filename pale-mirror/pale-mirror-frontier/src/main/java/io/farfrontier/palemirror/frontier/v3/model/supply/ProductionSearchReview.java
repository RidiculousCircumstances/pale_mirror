package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Transient evidence of the full-demand trial. Never an allocation or material reservation. */
public record ProductionSearchReview(
        String query, boolean commitmentsChecked, List<Visit> roots, int lastIndex,
        Optional<Focus> next, int work, String stop, boolean quantitySampleLimited,
        boolean reschedulingLimited, int variant, int nextProbe, boolean resumed) {
    public ProductionSearchReview {
        roots = List.copyOf(roots);
    }

    /** Match a request across recaptures without retaining stock, dates of lots or a schedule. */
    public record Focus(String item, Set<String> allowed, int priority, long deadline) {
        public Focus { allowed = Set.copyOf(allowed); }
    }

    public enum Attempt { SKIPPED, DEFERRED, CHECKED, ADDED, ZERO }

    public record Visit(int index, String item, long requested, Attempt firstPass,
            boolean deepened, long selected, String conflict) {}
}

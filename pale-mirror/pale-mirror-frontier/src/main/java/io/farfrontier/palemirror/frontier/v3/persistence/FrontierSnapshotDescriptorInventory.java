package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.process.FrontierDurationProcessDriverRegistry;

/** Exact composition fence. Compatibility edges admit one reviewed predecessor
 * for the same snapshot schema; arbitrary or transitive inventory changes fail closed. */
final class FrontierSnapshotDescriptorInventory {
    static final String BEFORE_CLINICAL_INTERRUPTION = "0846f5232278dcd5407b5b66290f998526468d8fdf20d0cdab5b994b0b4646fe";
    static final String WITH_CLINICAL_INTERRUPTION = "a4e05dd9504bb3b85a31c8400e0c0aa7c3b5530762b230f0857aaa8043fa64ca";
    static final String WITH_COLD_SEAT_RESELECTION = "b0d4db2a111251c8ec0d571fb0ea7f193dc791ee76d1edd5e210252967f80d75";
    private FrontierSnapshotDescriptorInventory() { }

    static boolean accepts(String retained) {
        return accepts(retained, FrontierDurationProcessDriverRegistry.inventoryFingerprint());
    }

    static boolean accepts(String retained, String current) {
        return current.equals(retained)
                || WITH_CLINICAL_INTERRUPTION.equals(current) && BEFORE_CLINICAL_INTERRUPTION.equals(retained)
                // The same population owner adds one event. Existing payloads, snapshot
                // records and physical lifecycle declarations retain their exact formats.
                || WITH_COLD_SEAT_RESELECTION.equals(current) && WITH_CLINICAL_INTERRUPTION.equals(retained);
    }
}

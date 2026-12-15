package io.farfrontier.palemirror.frontier.reference;

/** Physical hive-organ roles; each will materialize as a distinct graybox structure. */
public enum ReferenceOrganKind { CORE, SYNAPSE, DIGESTIVE_POOL, BROOD_SAC, SPORULATOR;

    double storage() {
        return switch (this) {
            case CORE -> 220.0d;
            case SYNAPSE -> 100.0d;
            case DIGESTIVE_POOL -> 360.0d;
            case BROOD_SAC -> 170.0d;
            case SPORULATOR -> 130.0d;
        };
    }
}

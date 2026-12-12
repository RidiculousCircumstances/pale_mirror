package io.farfrontier.palemirror.frontier.v3.model.ownership;

/** Captured finite source alternative. Concrete domains retain their own source
 * identity and resource binding; this value is neither a job nor stock. */
public sealed interface ProductionSourceWitness permits TimberProductionWitness, CultivationProductionWitness, MiningProductionWitness {
    CanonicalOwnerId producer();
    String process();
    String item();
    long capturedAtTick();
    long capacity();
    default String identity() { return toString(); }
}

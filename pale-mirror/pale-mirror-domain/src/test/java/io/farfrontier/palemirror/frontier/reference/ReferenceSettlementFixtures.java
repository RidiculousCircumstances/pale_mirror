package io.farfrontier.palemirror.frontier.reference;

/** Shared source-v2 settlement input; scenario actions and assertions stay with each test. */
final class ReferenceSettlementFixtures {
    private ReferenceSettlementFixtures() { }
    static ReferenceSettlement settlement(int id, int x, int y, double population) {
        return new ReferenceSettlement(id, "Settlement " + id, x, y, population, 100.0d,
                new ReferenceNaturalPotential(), new ReferenceFacilities(), ReferenceSimulationProfile.SOURCE_V2);
    }
}

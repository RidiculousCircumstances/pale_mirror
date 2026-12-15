package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HiveTerritoryPerceptionProcessTest {
    @Test void registeredObservationCodecsPreserveNegativeCoordinatesAndWireBytes() throws Exception {
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        var observer = new SubjectId("hive:codec-observer");
        var home = new SubjectId("settlement:codec-target");
        var position = new BlockPosition(-9, -63, -27);
        var territory = new HiveTerritoryObserved(new HiveTerritoryKnowledge.Belief(new InfectionCell(-2, -3),
                new FixedRatio(new FixedScalar(250_000)), observer, position, 77));
        var sighting = new HiveSettlementObserved(new HiveSettlementKnowledge.Sighting(home, observer, position, 88));
        for (var event : List.of(territory, sighting)) {
            var bytes = codecs.encode(event);
            assertEquals(event, codecs.decode(event.type(), bytes));
            var expected = new java.io.ByteArrayOutputStream();
            try (var out = new java.io.DataOutputStream(expected)) {
                if (event instanceof HiveTerritoryObserved) {
                    out.writeInt(-2); out.writeInt(-3); out.writeLong(250_000);
                    out.writeUTF(observer.value());
                } else {
                    out.writeUTF(home.value()); out.writeUTF(observer.value());
                }
                out.writeInt(-9); out.writeInt(-63); out.writeInt(-27);
                out.writeLong(event instanceof HiveTerritoryObserved ? 77 : 88);
            }
            org.junit.jupiter.api.Assertions.assertArrayEquals(expected.toByteArray(), bytes);
        }
    }

    @Test
    void livingScoutPersistsOnlyItsLocallyObservedInfection() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:hive-territory-local"), 401L));
        Bioform scout = state.bootstrap().hive().bioforms().stream().filter(Bioform::isScout).findFirst().orElseThrow();
        InfectionCell local = InfectionCell.at(FrontierTestPositions.supportOf(state.actorLocations().get(scout.id())));
        InfectionCell remote = new InfectionCell(local.x() + (local.x() > 0 ? -20 : 20), local.z() + (local.z() > 0 ? -20 : 20));
        state = state.withInfection(local, new FixedRatio(new FixedScalar(500_000L)))
                .withInfection(remote, new FixedRatio(new FixedScalar(750_000L)));

        HiveTerritoryPerceptionProcess.Refresh refresh = HiveTerritoryPerceptionProcess.refresh(state, 100L);

        assertTrue(refresh.knowledge().entries().containsKey(local));
        assertTrue(!refresh.knowledge().entries().containsKey(remote));
        assertTrue(refresh.events().stream().map(event -> event.payload()).filter(HiveTerritoryObserved.class::isInstance)
                .map(HiveTerritoryObserved.class::cast).anyMatch(observed -> observed.belief().cell().equals(local)));
    }

    @Test
    void forgedRemoteObservationIsRejectedEvenWhenTheCellExistsCanonically() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:hive-territory-forged"), 402L));
        Bioform scout = state.bootstrap().hive().bioforms().stream().filter(Bioform::isScout).findFirst().orElseThrow();
        InfectionCell remote = InfectionCell.at(FrontierTestPositions.supportOf(state.actorLocations().get(scout.id()))).equals(new InfectionCell(90, 90))
                ? new InfectionCell(-90, -90) : new InfectionCell(90, 90);
        state = state.withInfection(remote, new FixedRatio(new FixedScalar(500_000L)));
        HiveTerritoryObserved forged = new HiveTerritoryObserved(new HiveTerritoryKnowledge.Belief(remote,
                state.infection().get(remote), scout.id(), FrontierTestPositions.supportOf(state.actorLocations().get(scout.id())), 100L));

        FrontierWorldState finalState = state;
        assertThrows(IllegalArgumentException.class, () -> HiveTerritoryPerceptionProcess.reduce(finalState, finalState.bootstrap().hive().id(), forged));
    }

    @Test
    void beliefSurvivesCodecButExpiresFromStrategicTargeting() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:hive-territory-codec"), 403L));
        Bioform scout = state.bootstrap().hive().bioforms().stream().filter(Bioform::isScout).findFirst().orElseThrow();
        InfectionCell local = InfectionCell.at(FrontierTestPositions.supportOf(state.actorLocations().get(scout.id())));
        state = state.withInfection(local, new FixedRatio(new FixedScalar(500_000L)));
        HiveTerritoryObserved observed = new HiveTerritoryObserved(new HiveTerritoryKnowledge.Belief(local, state.infection().get(local), scout.id(),
                FrontierTestPositions.supportOf(state.actorLocations().get(scout.id())), 10L));
        state = HiveTerritoryPerceptionProcess.reduce(state, state.bootstrap().hive().id(), observed);

        FrontierWorldState restored = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));

        assertEquals(state.strategicPlans().hiveTerritoryKnowledge(), restored.strategicPlans().hiveTerritoryKnowledge());
        assertEquals(observed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(observed.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(observed)));
        assertTrue(restored.strategicPlans().hiveTerritoryKnowledge().freshInfection(restored.bootstrap().ruleset(), 10L).containsKey(local));
        assertTrue(restored.strategicPlans().hiveTerritoryKnowledge().freshInfection(restored.bootstrap().ruleset(),
                10L + restored.bootstrap().ruleset().cadence().hiveTerritoryKnowledgeMaxAge() + 1L).isEmpty());
    }
}

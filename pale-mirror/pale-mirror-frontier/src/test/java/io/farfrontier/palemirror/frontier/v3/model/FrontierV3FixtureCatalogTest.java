package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.EngineStatus;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEngine;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.HiveMobilizationProcess;
import io.farfrontier.palemirror.frontier.v3.process.HiveSettlementAssaultProcess;
import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3FixtureCatalogTest {




    @Test
    void everyDeclaredFixtureProfileHasExactlyOneLoadedProviderAndRequiredEvidenceContract() {
        List<FrontierV3FixtureCatalog.Profile> profiles = FrontierV3FixtureCatalog.profiles();
        assertTrue(!profiles.isEmpty(), "the catalog must declare at least one production fixture");
        assertEquals(profiles.size(), profiles.stream().map(FrontierV3FixtureCatalog.Profile::id).distinct().count());
        for (int index = 0; index < profiles.size(); index++) {
            FrontierV3FixtureCatalog.Profile profile = profiles.get(index);
            assertTrue(profile.provider().length() > 0);
            assertTrue(java.util.Set.of("production", "expedition-candidate", "quarry-graybox",
                    "fuelled-quarry", "supply-quarry", "market-quarry", "quarry-r22", "tool-graybox", "forestry-r28", "wood-production-r29", "wood-demand-r30",
                    "simulation-baseline-r31", "simulation-terrain-r31", "textiles-r32").contains(profile.rulesetId()));
            assertTrue(profile.sourceProfile().length() > 0);
            assertTrue(profile.requiredAssertion().length() > 0);
            String world = "frontier:catalog-" + profile.id();
            var configuration = FrontierV3FixtureCatalog.configuration(profile.id(), new WorldId(world), 41L);
            assertEquals(world, configuration.worldId().value());
            var expected = switch (profile.rulesetId()) {
                case "production" -> FrontierRulesets.production();
                case "textiles-r32" -> FrontierRulesets.installed("frontier-v3-textiles-terrain-r32");
                case "simulation-baseline-r31" -> FrontierRulesets.installed("frontier-v3-simulation-baseline-r31");
                case "simulation-terrain-r31" -> FrontierRulesets.installed("frontier-v3-simulation-terrain-r31");
                case "tool-graybox" -> FrontierRulesets.toolGraybox();
                case "expedition-candidate" -> FrontierRulesets.installed("frontier-v3-expedition-candidate-r2");
                case "quarry-graybox" -> FrontierRulesets.installed("frontier-v3-quarry-graybox-r4");
                case "fuelled-quarry" -> FrontierRulesets.fuelledQuarryGraybox();
                case "supply-quarry" -> FrontierRulesets.supplyQuarryGraybox();
                case "market-quarry" -> FrontierRulesets.marketQuarryGraybox();
                case "quarry-r22" -> FrontierRulesets.installed("frontier-v3-quarry-graybox-r22");
                case "wood-production-r29" -> FrontierRulesets.installed("frontier-v3-wood-production-graybox-r29");
                case "wood-demand-r30" -> FrontierRulesets.installed("frontier-v3-wood-demand-graybox-r30");
                case "forestry-r28" -> FrontierRulesets.installed("frontier-v3-forestry-graybox-r28");
                default -> throw new AssertionError("undeclared fixture ruleset " + profile.rulesetId());
            };
            assertEquals(expected, configuration.initialState().bootstrap().ruleset(),
                    "a fixture must use its explicitly declared immutable ruleset");
        }
    }

    @Test
    void unknownAndDuplicateFixtureProfilesFailBeforeAScenarioCanStart() {
        assertThrows(IllegalArgumentException.class, () -> FrontierV3FixtureCatalog.profile("not-a-profile"));
        FrontierV3FixtureCatalog.Profile duplicate = new FrontierV3FixtureCatalog.Profile("duplicate", "world", "production", "normal-world", "unit",
                "terminal", FrontierWorldRuntimeDefinition::configuration);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3FixtureCatalog.catalog(duplicate, duplicate));
    }














    private static io.farfrontier.palemirror.frontier.v3.api.CommandResult submit(FrontierEngine<FrontierWorldProjection> engine, WorldId world,
                                                                                    String command, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        var checkpoint = engine.checkpoint();
        var commandId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:" + command);
        return engine.submit(new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(1, commandId, world,
                checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(commandId), payload));
    }
}

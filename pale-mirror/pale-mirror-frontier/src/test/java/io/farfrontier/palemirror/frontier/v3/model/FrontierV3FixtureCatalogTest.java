package io.farfrontier.palemirror.frontier.v3.model;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FixtureCatalogTest {
    @Test void everyNativeProfileDeclaresOneRulesetRunnerAndEvidenceContract() {
        var profiles = FrontierV3FixtureCatalog.profiles();
        assertFalse(profiles.isEmpty());
        var ids = new HashSet<String>();
        for (var profile : profiles) {
            assertTrue(ids.add(profile.id()), "a selectable profile must have one identity");
            assertEquals(profile, FrontierV3FixtureCatalog.profile(profile.id()));
            var rules = FrontierV3FixtureCatalog.ruleset(profile.id());
            assertEquals(FrontierRulesets.installed(rules.id()), rules,
                    "native worldgen must receive the exact installed immutable content, not a custom state factory");
            assertEquals("disposable_lite", profile.allowedRunner());
            assertFalse(profile.sourceProfile().isBlank());
            assertFalse(profile.requiredAssertion().isBlank());
        }
        assertTrue(ids.contains(FrontierV3FixtureCatalog.DEFAULT_PROFILE));
    }

    @Test void unknownAndDuplicateFixtureProfilesFailBeforeAScenarioCanStart() {
        assertThrows(IllegalArgumentException.class, () -> FrontierV3FixtureCatalog.profile("not-a-profile"));
        var duplicate = new FrontierV3FixtureCatalog.Profile("duplicate", "world", "production", "normal-world", "unit", "terminal");
        assertThrows(IllegalArgumentException.class, () -> FrontierV3FixtureCatalog.catalog(duplicate, duplicate));
    }
}

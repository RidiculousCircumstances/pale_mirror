package io.farfrontier.palemirror.frontier.v3.model;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/** Native pilot profile metadata. The runner must establish and observe its real
 * preconditions through the current owners. This catalog does not create an
 * aggregate simulation or claim a prepared native outcome. Test-only artifact. */
public final class FrontierV3FixtureCatalog {
    private static final String RESOURCE = "frontier-v3-pilot-profiles.properties";
    private static final Map<String, FrontierRuleset> RULESETS = Map.ofEntries(
          Map.entry("ranged-r34", FrontierRulesets.installed("frontier-v3-ranged-guards-r34")),
          Map.entry("restaurant-r38", FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")),
          Map.entry("clinical-r35", FrontierRulesets.installed("frontier-v3-clinical-care-r35")),Map.entry("wood-production-r29",
        FrontierRulesets.installed("frontier-v3-wood-production-graybox-r29")),
            Map.entry("textiles-r32", FrontierRulesets.installed("frontier-v3-textiles-terrain-r32")),
            Map.entry("simulation-baseline-r31", FrontierRulesets.installed("frontier-v3-simulation-baseline-r31")),
            Map.entry("wood-demand-r30", FrontierRulesets.installed("frontier-v3-wood-demand-graybox-r30")),
            Map.entry("production", FrontierRulesets.production()),
            Map.entry("simulation-terrain-r31", FrontierRulesets.installed("frontier-v3-simulation-terrain-r31")),
            Map.entry("tool-graybox", FrontierRulesets.toolGraybox()),
            Map.entry("expedition-candidate", FrontierRulesets.installed("frontier-v3-expedition-candidate-r2")),
            Map.entry("quarry-graybox", FrontierRulesets.installed("frontier-v3-quarry-graybox-r4")),
            Map.entry("fuelled-quarry", FrontierRulesets.fuelledQuarryGraybox()),
            Map.entry("supply-quarry", FrontierRulesets.supplyQuarryGraybox()),
            Map.entry("market-quarry", FrontierRulesets.marketQuarryGraybox()),
            Map.entry("forestry-r28", FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")),
            Map.entry("quarry-r22", FrontierRulesets.installed("frontier-v3-quarry-graybox-r22")));
    private static final Set<String> PROVIDERS = Set.of(
            "rangedGuardWorld", "northwatchStationWork", "northwatchRestaurant", "northwatchWorld",
            "world", "northwatchAccess", "northwatchDining", "clinicalCare",
            "authoredBuildingsWorld", "peacefulGuards", "equipmentRepair", "equipmentManufacture",
            "woodProductionWorld", "forestryWorld", "forestryEquipped", "forestryReserve",
            "quarryR22World", "quarryWorld", "fuelledQuarryWorld", "supplyQuarryWorld",
            "distributedQuarryWorld", "consolidatedTrade", "buyerCollection", "storageGround",
            "goodsShipment", "expeditionProvisioning", "residentMeal", "textileWorld",
            "communalDining", "residentMealClaimedSource", "residentMealAfterColdTake", "residentWorkerMeal",
            "settlementAssault", "expeditionMarch", "multiFrontPressure", "coldBomberAftermath",
            "defenderEquipment", "defenderEquipmentReturn", "engineeringEquipment", "engineeringWorksite",
            "hiveGrowth", "hiveMobilization", "hiveReturn", "hiveNutrientTransfer",
            "hotScoutPatrolRecovery", "healthQuarantine", "medicalTreatment", "serviceDecontamination",
            "residentTransit", "productionWork", "fungibleProductionWork", "bakeryFreshJob",
            "fungibleProductionTwoLotWork", "resourceSiteHarvest", "concurrentFieldHarvest", "resourceSiteHarvest65",
            "resourceSiteHarvest65AfterColdPart", "productionInputTheft", "productionObstructionLiveness", "productionWorkerDeath",
            "routeMaintenanceColdSourceFairness", "routePatrol", "steppedRoute");
    private static final Catalog CATALOG = loadCatalog();
    public static final String DEFAULT_PROFILE = CATALOG.defaultProfile();
    private static final Map<String, Profile> PROFILES = CATALOG.profiles();
    private FrontierV3FixtureCatalog() { }
    public static Profile profile(String profileId) {
        Profile profile = PROFILES.get(Objects.requireNonNull(profileId, "profileId"));
        if (profile == null) throw new IllegalArgumentException("unknown Frontier v3 test fixture profile: " + profileId);
        return profile;
    }
    public static List<Profile> profiles() { return List.copyOf(PROFILES.values()); }
    public static FrontierRuleset ruleset(String profileId) { return RULESETS.get(profile(profileId).rulesetId()); }
    static Map<String, Profile> catalog(Profile... profiles) {
        Map<String, Profile> result = new LinkedHashMap<>();
        for (Profile profile : profiles) {
            if (result.putIfAbsent(profile.id(), profile) != null) throw new IllegalArgumentException("duplicate Frontier v3 test fixture profile: " + profile.id());
        }
        return Collections.unmodifiableMap(result);
    }

    private static Catalog loadCatalog() {
        Properties properties = new Properties();
        try (InputStream stream = FrontierV3FixtureCatalog.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IllegalStateException("missing Frontier v3 test fixture catalog resource");
            properties.load(stream);
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read Frontier v3 test fixture catalog", failure);
        }
        String listed = required(properties, "profiles");
        List<Profile> profiles = new java.util.ArrayList<>();
        for (String rawId : listed.split(",", -1)) {
            String id = rawId.trim();
            if (id.isEmpty()) throw new IllegalStateException("blank Frontier v3 test fixture profile id");
            String provider = required(properties, id + ".provider");
            if (!PROVIDERS.contains(provider)) throw new IllegalStateException("unknown Frontier v3 test fixture provider: " + provider);
            profiles.add(new Profile(id, provider, required(properties, id + ".ruleset"), required(properties, id + ".source"), required(properties, id + ".runner"),
                    required(properties, id + ".assertion")));
        }
        Map<String, Profile> byId = catalog(profiles.toArray(Profile[]::new));
        for (Profile profile : profiles) if (!RULESETS.containsKey(profile.rulesetId()))
            throw new IllegalStateException("unknown native fixture ruleset: " + profile.rulesetId());
        String defaultProfile = required(properties, "default");
        if (!byId.containsKey(defaultProfile)) throw new IllegalStateException("Frontier v3 test fixture catalog default is not declared: " + defaultProfile);
        return new Catalog(defaultProfile, byId);
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("missing Frontier v3 test fixture catalog entry: " + key);
        return value;
    }


    public record Profile(String id, String provider, String rulesetId, String sourceProfile,
                          String allowedRunner, String requiredAssertion) {
        public Profile {
            if (id == null || id.isBlank() || provider == null || provider.isBlank()
                    || rulesetId == null || rulesetId.isBlank() || sourceProfile == null || sourceProfile.isBlank()
                    || allowedRunner == null || allowedRunner.isBlank() || requiredAssertion == null || requiredAssertion.isBlank())
                throw new IllegalArgumentException("invalid Frontier v3 test fixture profile");
        }
    }
    private record Catalog(String defaultProfile, Map<String, Profile> profiles) { }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.FrontierV3FixtureCatalog;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/** Test/moddev-only fixture selector. This class is deliberately excluded from the packaged mod. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3PilotFixtureBootstrap {
    static final String PROFILE_PROPERTY = "pale_mirror.frontier_v3.pilot.profile";

    private FrontierV3PilotFixtureBootstrap() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void configureWorldgen(ServerAboutToStartEvent event) {
        if (!FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld()) return;
        if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.ordinary_persistent_world")) {
            ordinaryRuleset(); return;
        }
        String profileId = System.getProperty(PROFILE_PROPERTY, FrontierV3FixtureCatalog.DEFAULT_PROFILE);
        String rulesetId = FrontierV3FixtureCatalog.ruleset(profileId).id();
        String property = "pale_mirror.frontier_v3.ruleset";
        String configured = System.getProperty(property);
        if (configured != null && !configured.equals(rulesetId)) {
            throw new IllegalStateException("pilot worldgen and simulation rulesets differ: " + configured + " / " + rulesetId);
        }
        System.setProperty(property, rulesetId);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStarted(ServerStartedEvent event) {
        if (!FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld()) return;
        if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.ordinary_persistent_world")) {
            if (Boolean.getBoolean(FrontierV3PersistentGuardFixture.PROPERTY))
                throw new IllegalArgumentException("ordinary world cannot also admit prepared guard inputs");
            var rules = ordinaryRuleset();
            boolean supply = Boolean.getBoolean(FrontierV3GuardSupplyFixture.PROPERTY);
            boolean clinical = Boolean.getBoolean(FrontierV3ClinicalFixture.PROPERTY);
            boolean ammunition = Boolean.getBoolean(FrontierV3AmmunitionSupplyFixture.PROPERTY);
            boolean trade = Boolean.getBoolean(FrontierV3TradeSupplyFixture.PROPERTY);
            boolean pack = Boolean.getBoolean(FrontierV3PackStockFixture.PROPERTY);
            boolean weapons = Boolean.getBoolean(FrontierV3WeaponSupplyFixture.PROPERTY);
            boolean food = Boolean.getBoolean(FrontierV3FoodProductionFixture.PROPERTY);
            boolean forestry = Boolean.getBoolean(FrontierV3ForestryRenewalFixture.PROPERTY);
            boolean tools = Boolean.getBoolean(FrontierV3ToolRenewalFixture.PROPERTY) || Boolean.getBoolean(FrontierV3ToolRenewalFixture.SELF_SUPPLY_PROPERTY);
            int inputs = (supply ? 1 : 0) + (food ? 1 : 0) + (forestry ? 1 : 0) + (tools ? 1 : 0) + (clinical ? 1 : 0) + (ammunition ? 1 : 0) + (weapons ? 1 : 0) + (trade ? 1 : 0) + (pack ? 1 : 0);
            if (inputs > 1) throw new IllegalArgumentException("select one declared finite stock setup");
            if (pack) FrontierV3PackStockFixture.start(event.getServer(), rules);
            else if (trade) FrontierV3TradeSupplyFixture.start(event.getServer(), rules);
            else if (weapons) FrontierV3WeaponSupplyFixture.start(event.getServer(), rules);
            else if (ammunition) FrontierV3AmmunitionSupplyFixture.start(event.getServer(), rules);
            else if (clinical) FrontierV3ClinicalFixture.start(event.getServer(), rules);
            else if (tools) FrontierV3ToolRenewalFixture.start(event.getServer(), rules);
            else if (forestry) FrontierV3ForestryRenewalFixture.start(event.getServer(), rules);
            else if (food) FrontierV3FoodProductionFixture.start(event.getServer(), rules);
            else if (supply) FrontierV3GuardSupplyFixture.start(event.getServer(), rules);
            else FrontierV3ServerLifecycle.start(event.getServer());
            FrontierV3PilotLifecycleSignal.serverRunReady(event.getServer());
            PaleMirrorMod.LOGGER.info("PMV3_PILOT_ORDINARY_WORLD ruleset={} supplyInput={}", rules.id(), supply); return;
        }
        String profileId = System.getProperty(PROFILE_PROPERTY, FrontierV3FixtureCatalog.DEFAULT_PROFILE);
        FrontierV3FixtureCatalog.Profile profile = FrontierV3FixtureCatalog.profile(profileId);
        if (!"disposable_lite".equals(profile.allowedRunner())) {
            throw new IllegalStateException("Frontier v3 pilot profile is not allowed for the disposable runner: " + profileId);
        }
        if (Boolean.getBoolean(FrontierV3PersistentGuardFixture.PROPERTY)) {
            FrontierV3PersistentGuardFixture.start(event.getServer(), FrontierV3FixtureCatalog.ruleset(profileId)); return;
        }
        FrontierV3ServerLifecycle.start(event.getServer());
        // This is the first pilot-owned read after recovered state has been
        // installed and before any disposable client may continue it.  The
        // signal remains evidence only; it cannot schedule, load, or retain a
        // physical surface.
        FrontierV3PilotLifecycleSignal.serverRunReady(event.getServer());
        PaleMirrorMod.LOGGER.info("PMV3_PILOT_FIXTURE profile={} source={} assertion={}", profile.id(), profile.sourceProfile(), profile.requiredAssertion());
    }

    private static io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset ordinaryRuleset() {
        if (System.getProperty(PROFILE_PROPERTY) != null || System.getProperty("pale_mirror.frontier_v3.ruleset") == null)
            throw new IllegalArgumentException("ordinary world requires one explicit installed ruleset and no fixture profile");
        return FrontierV3WorldgenSettings.ruleset();
    }
}

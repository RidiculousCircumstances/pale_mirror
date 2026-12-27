package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;

/** A managed body changes the world only through its witnessed work. Vanilla asks this one question before a mob
 * picks up a loose stack or tramples farmland, so both stay out of the ledger's way. A per-body flag cannot hold
 * the rule: villagers switch their pickup back on at every load. Players and wild mobs keep Vanilla behaviour. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3ManagedBodyGriefing {
    private FrontierV3ManagedBodyGriefing() { }

    @SubscribeEvent
    public static void onMobGriefing(EntityMobGriefingEvent event) {
        if (FrontierV3ActorCarrierComposition.hasDeclarationMetadata(event.getEntity().getPersistentData())) event.setCanGrief(false);
    }
}

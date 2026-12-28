package io.farfrontier.palemirror.internal.client;

import io.farfrontier.palemirror.PaleMirrorMod;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The one client clock of every received cue and card. An owner missing here never ages or expires. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID, value = Dist.CLIENT)
public final class PaleMirrorClientClock {
    record Owner(Class<?> type, Runnable tick, Runnable clear) { }

    static final List<Owner> OWNERS = List.of(
            new Owner(PaleMirrorContextCardClient.class, PaleMirrorContextCardClient::tick, PaleMirrorContextCardClient::clear),
            new Owner(PaleMirrorStationWorkGestureClient.class, PaleMirrorStationWorkGestureClient::tick, PaleMirrorStationWorkGestureClient::clear),
            new Owner(PaleMirrorCombatClient.class, PaleMirrorCombatClient::tick, PaleMirrorCombatClient::clear),
            new Owner(PaleMirrorResidentWorkClient.class, PaleMirrorResidentWorkClient::tick, PaleMirrorResidentWorkClient::clear),
            new Owner(PaleMirrorResidentMealClient.class, PaleMirrorResidentMealClient::tick, PaleMirrorResidentMealClient::clear),
            new Owner(PaleMirrorResidentRoutineClient.class, PaleMirrorResidentRoutineClient::tick, PaleMirrorResidentRoutineClient::clear),
            new Owner(ResidentVisuals.class, ResidentVisuals::tick, ResidentVisuals::clear));

    private PaleMirrorClientClock() { }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) { OWNERS.forEach(owner -> owner.tick().run()); }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { OWNERS.forEach(owner -> owner.clear().run()); }
}

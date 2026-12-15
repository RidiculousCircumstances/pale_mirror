package io.farfrontier.palemirror;

import com.mojang.logging.LogUtils;
import io.farfrontier.palemirror.internal.network.PaleMirrorNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(PaleMirrorMod.MOD_ID)
public final class PaleMirrorMod {
    public static final String MOD_ID = "pale_mirror";
    public static final Logger LOGGER = LogUtils.getLogger();

    public PaleMirrorMod(IEventBus modBus, net.neoforged.fml.ModContainer container) {
        System.getProperties().putIfAbsent("pale_mirror.native.cache_dir",
                net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("cache").toString());
        modBus.addListener(PaleMirrorNetwork::register);
        NeoForge.EVENT_BUS.addListener(PaleMirrorCommandRegistrar::register);
        PaleMirrorItems.register(modBus);
        io.farfrontier.palemirror.internal.frontier.v3.PaleMirrorSeatEntities.register(modBus);
        io.farfrontier.palemirror.internal.agriculture.AgricultureRegistration.register(modBus);
        io.farfrontier.palemirror.internal.world.GeologyRegistration.register(modBus);
        io.farfrontier.palemirror.internal.forestry.ForestRegistration.register(modBus);
        io.farfrontier.palemirror.internal.production.PaleMirrorProductionStations.register(modBus);
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,
                io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.SPEC, "pale-mirror-server.toml");
        LOGGER.info("Pale Mirror bootstrapped; PM-owned vanilla anchors are available.");
    }
}

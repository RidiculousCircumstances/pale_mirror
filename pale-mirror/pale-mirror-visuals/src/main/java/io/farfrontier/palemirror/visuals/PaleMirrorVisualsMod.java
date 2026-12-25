package io.farfrontier.palemirror.visuals;

import com.mojang.logging.LogUtils;
import io.farfrontier.palemirror.visuals.genesis.AuthoredAssetCatalog;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/** Curated assets consumed by the current Frontier V3 generation and presentation owners. */
@Mod(PaleMirrorVisualsMod.MOD_ID)
public final class PaleMirrorVisualsMod {
    public static final String MOD_ID = "pale_mirror_visuals";
    public static final Logger LOGGER = LogUtils.getLogger();
    public PaleMirrorVisualsMod() {
        String failure = AuthoredAssetCatalog.verify();
        if (failure != null) throw new IllegalStateException(failure);
        LOGGER.info("Pale Mirror V3 authored assets verified: {}", AuthoredAssetCatalog.VERSION);
    }
}

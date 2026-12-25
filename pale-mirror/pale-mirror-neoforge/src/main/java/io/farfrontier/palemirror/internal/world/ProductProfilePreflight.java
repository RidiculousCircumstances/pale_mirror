package io.farfrontier.palemirror.internal.world;

import net.neoforged.fml.ModList;

/** Stops a product server before canonical world data is opened in an unrepresentable profile. */
public final class ProductProfilePreflight {
    public static final String PROFILE_PROPERTY = "pale_mirror.profile";
    public static final String CORE_ONLY = "core-only";

    private ProductProfilePreflight() { }

    public static boolean coreOnly() { return CORE_ONLY.equals(System.getProperty(PROFILE_PROPERTY, "product")); }

    public static void verify() {
        String profile = System.getProperty(PROFILE_PROPERTY, "product");
        if (CORE_ONLY.equals(profile)) return;
        if (!"product".equals(profile)) throw new IllegalStateException("Unknown Pale Mirror profile " + profile);
        requireMod("pale_mirror_visuals", null);
        requireMod("supplementaries", null);
        requireMod("create", "6.0.10");
        // The asset mod verifies its pinned structure bytes during mod construction,
        // before any server world is opened. No retired runtime advertises capabilities here.
    }

    private static void requireMod(String id, String exactVersion) {
        var container = ModList.get().getModContainerById(id).orElseThrow(() ->
                new IllegalStateException("Pale Mirror product profile requires mod " + id));
        String actual = container.getModInfo().getVersion().toString();
        if (exactVersion != null && !exactVersion.equals(actual)) {
            throw new IllegalStateException("Pale Mirror product profile requires " + id + " " + exactVersion
                    + " but found " + actual);
        }
    }
}

package io.farfrontier.palemirror.internal.frontier.v3.mixin;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3GameTestSlice;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.gametest.framework.TestFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/** Narrows only an explicitly requested dedicated GameTest-server run. */
@Mixin(GameTestRegistry.class)
abstract class FrontierV3GameTestSliceMixin {
    /**
     * GameTestServer obtains the functions inside a compiler-generated Main lambda, so filtering
     * that call site is brittle. Filter this read-only registry view instead; no property means
     * the original collection is returned byte-for-byte and normal/full launches are unchanged.
     */
    @Inject(method = "getAllTestFunctions", at = @At("RETURN"), cancellable = true)
    private static void frontierV3$selectGameTestSlice(CallbackInfoReturnable<Collection<TestFunction>> callback) {
        String slice = System.getProperty(FrontierV3GameTestSlice.PROPERTY, "");
        if (slice.isBlank()) return;
        String name = System.getProperty("pale_mirror.frontier_v3.game_test_name", "");
        var selected = callback.getReturnValue().stream()
                .filter(test -> FrontierV3GameTestSlice.includes(slice, test.batchName()))
                .filter(test -> name.isBlank() || test.testName().equals(name))
                .toList();
        if (!name.isBlank()) {
            if (selected.size() != 1) throw new IllegalArgumentException("named GameTest must select exactly one test in its slice: " + name);
            // Vanilla's reporter only prints the message and hides the originating
            // frame. A named diagnostic run needs the actual exception as evidence.
            net.minecraft.gametest.framework.GlobalTestReporter.replaceWith(new net.minecraft.gametest.framework.LogTestReporter() {
                @Override public void onTestFailed(net.minecraft.gametest.framework.GameTestInfo test) {
                    super.onTestFailed(test);
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_NAMED_GAME_TEST_FAILED name={}", test.getTestName(), test.getError());
                }
            });
        }
        callback.setReturnValue(selected);
    }
}

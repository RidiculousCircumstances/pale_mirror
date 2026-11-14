package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.apache.commons.lang3.tuple.Pair;
import java.util.Optional;
import java.util.function.Function;

/** Refuses container automation until its independent resource-owner protocol is ported. */
public final class FrontierV3AutomationTransfers {
    private static final ThreadLocal<HopperBlockEntity> DENIED_INSERT = new ThreadLocal<>();
    private FrontierV3AutomationTransfers() { }
    public static Optional<Boolean> extract(Optional<Pair<IItemHandler, Object>> selected,
            Function<Pair<IItemHandler, Object>, Boolean> nativeTransfer, Level world, Hopper destination) {
        if (world instanceof ServerLevel level && FrontierV3PhysicalWorld.isPhysical(level)) return Optional.of(false);
        return selected.map(nativeTransfer);
    }
    public static Optional<Boolean> insert(Optional<Pair<IItemHandler, Object>> selected,
            Function<Pair<IItemHandler, Object>, Boolean> nativeTransfer, HopperBlockEntity source) {
        if (source.getLevel() instanceof ServerLevel level && FrontierV3PhysicalWorld.isPhysical(level)) {
            // NeoForge otherwise retries through an uninstrumented Vanilla path.
            DENIED_INSERT.set(source);
            return Optional.of(false);
        }
        return selected.map(nativeTransfer);
    }
    public static void beginEjection() { DENIED_INSERT.remove(); }
    public static boolean deniedEjection(HopperBlockEntity source) { return DENIED_INSERT.get() == source; }
    public static void endEjection() { DENIED_INSERT.remove(); }
}

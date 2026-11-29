package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import net.minecraft.world.level.ChunkPos;

/** Read-only world boundary for resident decisions. It has no canonical command port.
 * The aggregate remains the world adapter's immutable geometry carrier during the fork cut;
 * resident positions, activities and resources are read from their persistent owners. */
final class FrontierV3ResidentEnvironment implements AutoCloseable {
    private final Supplier<FrontierWorldState> geometry;
    private final Predicate<ChunkPos> visible;
    private final FrontierV3ResidentCalculations calculations;
    private final FrontierV3ResidentWorldContent content;
    FrontierV3ResidentEnvironment(Supplier<FrontierWorldState> geometry, Predicate<ChunkPos> visible,
            FrontierV3ResidentCalculations calculations, FrontierV3ResidentWorldContent content) {
        this.geometry = Objects.requireNonNull(geometry); this.visible = Objects.requireNonNull(visible);
        this.calculations = Objects.requireNonNull(calculations);
        this.content = content;
    }
    FrontierWorldState geometry() { return Objects.requireNonNull(geometry.get(), "world geometry publication unavailable"); }
    Optional<CompletableFuture<FrontierV3NavigationTerrain.Prospect>> prospect(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region region, boolean ground) {
        return content == null ? Optional.empty() : content.prospect(region, ground);
    }
    boolean staticVisibilityComplete(ChunkPos column) { return visible.test(column); }
    /** One admitted future keeps its captured geometry across all CPU yields.
     * Refresh a cursor's geometry only between futures, after its result/dependency
     * publication. Rebasing an in-flight cursor on every native observation can
     * spend every renewed grant rebuilding the prefix instead of advancing it. */
    <T> Optional<CompletableFuture<T>> prepareOwnerSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return calculations.prepareOwnerSlices(owner, urgency, slice);
    }
    <T> Optional<CompletableFuture<List<T>>> prepareRealtimeBatch(ScheduledExecutionOwner owner, List<? extends Supplier<T>> inputs) {
        return calculations.prepareRealtimeBatch(owner, inputs);
    }
    @Override public void close() { FrontierV3BodyStoredRecovery.forgetIndependent(this); calculations.close(); FrontierV3ResidentNavigation.forget(this); }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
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
    private FrontierV3GeographicTravel geographicTravel;
    FrontierV3ResidentEnvironment(Supplier<FrontierWorldState> geometry, Predicate<ChunkPos> visible,
            FrontierV3ResidentCalculations calculations, FrontierV3ResidentWorldContent content) {
        this.geometry = Objects.requireNonNull(geometry); this.visible = Objects.requireNonNull(visible);
        this.calculations = Objects.requireNonNull(calculations);
        this.content = content;
    }
    FrontierWorldState geometry() { return Objects.requireNonNull(geometry.get(), "world geometry publication unavailable"); }
    void enableGeographicTravel(net.minecraft.server.level.ServerLevel level,
            io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration registration) {
        if (geographicTravel != null) throw new IllegalStateException("geographic travel already bound");
        geographicTravel = new FrontierV3GeographicTravel(level, this, geometry().bootstrap().bounds(),
                registration.incarnation() + "/" + registration.bootstrapSha256());
    }
    Optional<FrontierV3GeographicTravel> geographicTravel() { return Optional.ofNullable(geographicTravel); }
    Optional<CompletableFuture<FrontierV3NavigationTerrain.Prospect>> prospect(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region region, boolean ground) {
        return content == null ? Optional.empty() : content.prospect(region, ground);
    }
    Optional<CompletableFuture<FrontierV3NavigationTerrain.Prospect>> geometry(
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region region,
            Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> points) {
        return content == null ? Optional.empty() : content.geometry(region, points);
    }
    void learnPassage(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea passage) {
        if (content == null) throw new IllegalStateException("navigation content owner unavailable");
        content.learnPassage(passage);
    }
    boolean staticVisibilityComplete(ChunkPos column) { return visible.test(column); }
    int forecastWorkers() { return calculations.forecastWorkers(); }
    Map<String, Object> retainedPressure() { return calculations.retainedPressure(); }
    /** One admitted future keeps its captured geometry across all CPU yields.
     * Refresh a cursor's geometry when its future is absent or already completed,
     * before draining and immediately resubmitting the continuation. A completed
     * future is still a boundary even when no visit observes a null future.
     * Rebasing an in-flight cursor on every native observation can
     * spend every renewed grant rebuilding the prefix instead of advancing it. */
    <T> Optional<CompletableFuture<T>> prepareOwnerSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return calculations.prepareOwnerSlices(owner, urgency, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareOwnerSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency,
            Function<FrontierV3CalculationFuture<T>, Supplier<Optional<T>>> factory) {
        return calculations.prepareSlices(owner, null, urgency, factory);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, Supplier<Optional<T>> slice) {
        return calculations.prepareForecastSlices(owner, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareForecastSlices(ScheduledExecutionOwner owner, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return calculations.prepareForecastSlices(owner, urgency, slice);
    }
    /** A stage keeps one serialization key across yields, retries and late cancellation. */
    static CommandId actionCommand(String stage, ActorExecutionId execution) {
        var identity = execution.actorId().value() + "/" + execution.generation();
        return new CommandId(stage + ":" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    <T> Optional<CompletableFuture<T>> prepareAssignedSlices(ScheduledExecutionOwner settlement,
            CommandId command, ScheduledExecutionUrgency urgency, Supplier<Optional<T>> slice) {
        return calculations.prepareSlices(settlement, Objects.requireNonNull(command), urgency, slice);
    }
    <T> Optional<CompletableFuture<T>> prepareAssignedSlices(ScheduledExecutionOwner settlement, CommandId command,
            ScheduledExecutionUrgency urgency, Function<FrontierV3CalculationFuture<T>, Supplier<Optional<T>>> factory) {
        return calculations.prepareSlices(settlement, Objects.requireNonNull(command), urgency, factory);
    }
    void prioritizePreparation(CompletableFuture<?> future, ScheduledExecutionUrgency urgency) {
        calculations.prioritize(future, urgency);
    }
    <T> Optional<CompletableFuture<List<T>>> prepareRealtimeBatch(ScheduledExecutionOwner owner, List<? extends Supplier<T>> inputs) {
        return calculations.prepareRealtimeBatch(owner, inputs);
    }
    @Override public void close() {
        FrontierV3BodyStoredRecovery.forgetIndependent(this);
        if (geographicTravel != null) geographicTravel.close();
        // Stop readiness producers before retiring their preparation service.
        FrontierV3ResidentNavigation.forget(this);
        calculations.close();
    }
}

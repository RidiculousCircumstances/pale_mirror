package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Bounded native avoidance within the current execution, never another task/body/cargo owner. */
final class FrontierV3PedestrianCourtesy {
    private record Target(FrontierV3ActorActuation authority, SurfaceAnchor station,
                          FrontierV3CourtesyPassage.Claim passage, java.util.OptionalLong parkedAt,
                          FrontierV3CourtesyPassage.Hold hold) {
        Target parked(long atTick) { return new Target(authority, station, passage, java.util.OptionalLong.of(atTick), hold); }
        Target holding(FrontierV3CourtesyPassage.Hold next) { return new Target(authority, station, passage, parkedAt, next); }
    }
    private static final Map<Mob, Target> TARGETS = new WeakHashMap<>();
    private static final Map<Mob, Long> NEXT_QUERY = new WeakHashMap<>();
    private static final Map<Mob, FrontierV3ClearanceProbe> SEARCHES = new WeakHashMap<>();
    private static final Map<Mob, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCheckpoint.Wait> DEFERRED = new WeakHashMap<>();
    private static final Map<ServerLevel, Integer> CURSORS = new WeakHashMap<>();
    private static final int MAX_ACTIVE = 32, MAX_ADMISSIONS_PER_TICK = 4;
    private FrontierV3PedestrianCourtesy() { }

    static boolean active(Mob body) {
        var target = TARGETS.get(body);
        return target != null && target.authority().current(body);
    }

    /** A child waits only for the exact still-current physical request that made this body yield. */
    static java.util.Optional<FrontierV3PedestrianYieldRequests.Request> requestFor(Mob body) {
        var target = TARGETS.get(body);
        return target != null && target.authority().current(body)
                ? java.util.Optional.of(target.passage().request()) : java.util.Optional.empty();
    }

    static boolean active(FrontierWorldState state, SubjectId actor) {
        return TARGETS.entrySet().stream().anyMatch(entry -> entry.getValue().authority().id().execution().actorId().equals(actor)
                && entry.getValue().authority().current(entry.getKey())
                && state.actorExecutions().actors().get(actor) != null
                && state.actorExecutions().actors().get(actor).current().filter(
                    entry.getValue().authority().id().execution()::equals).isPresent()
                && ActorSpatialCourtesy.assess(state, entry.getValue().authority().id().execution()).ready());
    }

    static java.util.Optional<FrontierV3MinecraftGoalNavigation.Observation> observation(Mob body) {
        var target = TARGETS.get(body);
        if (target == null || !target.authority().current(body)) return java.util.Optional.empty();
        return java.util.Optional.of(new FrontierV3MinecraftGoalNavigation.Observation(
                target.parkedAt().isPresent() ? "COURTESY_PASSAGE_WAIT" : "COURTESY_CLEARING",
                "requester=" + target.passage().request().requester(), List.of(target.station()), List.of()));
    }
}

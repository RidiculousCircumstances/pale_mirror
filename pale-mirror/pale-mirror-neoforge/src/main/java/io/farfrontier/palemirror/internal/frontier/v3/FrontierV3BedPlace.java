package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** Vanilla beds behind the ordinary place contract: the resident really lies in the bed. Who sleeps where and how long
 * is the household's decision. The block's own occupied flag can outlive its sleeper, so only an actual sleeper counts. */
final class FrontierV3BedPlace implements FrontierV3SeatProvider {
    public Optional<Contact> contact(ServerLevel level, WorldId world, SeatUse use, Mob actor, ActorActuationId authority, SeatUse.Action action) {
        return Optional.of(new Contact(() -> ready(level, use, actor, action), () -> change(level, use, actor, action)));
    }
    private boolean ready(ServerLevel level, SeatUse use, Mob actor, SeatUse.Action action) {
        if (!actor.isAlive()) return false;
        if (action == SeatUse.Action.EXIT) return FrontierV3LoadedWorld.ready(level, pos(use.place().egress().support()));
        return available(level, use.place(), actor).orElse(false) && !actor.isPassenger() && FrontierV3SurfaceObservation.at(actor, use.place().approach());
    }
    private FrontierV3NativeEffect.Outcome change(ServerLevel level, SeatUse use, Mob actor, SeatUse.Action action) {
        if (!ready(level, use, actor, action)) return FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT;
        if (action == SeatUse.Action.EXIT) {
            if (actor.isSleeping()) actor.stopSleeping();
            var beside = FrontierV3SemanticMovement.point(level, use.place().egress(), actor.getBbWidth());
            actor.setPos(beside.x, beside.y, beside.z); FrontierV3BodyObservation.refreshGroundContact(level, actor);
            return actor.isSleeping() ? FrontierV3NativeEffect.Outcome.UNKNOWN : FrontierV3NativeEffect.Outcome.APPLIED;
        }
        actor.startSleeping(pos(use.place().chair()));
        return seated(use, actor) ? FrontierV3NativeEffect.Outcome.APPLIED : FrontierV3NativeEffect.Outcome.UNKNOWN;
    }
    public boolean seated(SeatUse use, Mob actor) {
        return actor.getSleepingPos().equals(Optional.of(pos(use.place().chair()))) && FrontierV3RestingPose.current(actor);
    }
    public Optional<Boolean> available(ServerLevel level, SeatPlace place, Mob actor) {
        var head = pos(place.chair()); var foot = foot(place);
        if (!FrontierV3LoadedWorld.ready(level, head) || !FrontierV3LoadedWorld.ready(level, foot)) return Optional.empty();
        return Optional.of(furniturePresent(level, place) && !FrontierV3RestingPose.otherSleeper(level, head, foot, actor));
    }
    public boolean furniturePresent(ServerLevel level, SeatPlace place) {
        var head = pos(place.chair());
        return FrontierV3LoadedWorld.ready(level, head) && level.getBlockState(head).isBed(level, head, null)
                && BuiltInRegistries.BLOCK.getKey(level.getBlockState(head).getBlock()).toString().equals(place.chairBlock());
    }
    private static BlockPos foot(SeatPlace place) { return pos(place.chair().offset(-place.facing().x(), 0, -place.facing().z())); }
    private static BlockPos pos(BlockPosition value) { return new BlockPos(value.x(), value.y(), value.z()); }
}

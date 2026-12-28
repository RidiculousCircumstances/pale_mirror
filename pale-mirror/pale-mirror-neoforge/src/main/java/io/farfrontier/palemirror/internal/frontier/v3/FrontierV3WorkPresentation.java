package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.internal.network.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import java.util.*;
/** Cosmetic only. Work owners prove their current labour before emitting a bounded pulse. */
final class FrontierV3WorkPresentation {
    // Six native ticks match vanilla's ordinary arm-swing duration, not a work-rate rule.
    static final int DURATION=6;
    private static final double UNDERFOOT=.35;
    private record Stamp(long epoch,long sequence,long until,ResidentWorkGesture gesture){}
    private static final Map<Mob,Stamp> STAMPS=new WeakHashMap<>();
    /** One accepted stretch of labour. Owners visit a worker on change, not every tick, so the gesture repeats here. */
    private record Labour(long epoch,ResidentWorkGesture gesture,net.minecraft.world.phys.Vec3 target,long until){}
    private static final Map<Mob,Labour> LABOUR=new WeakHashMap<>();
    /** Shows labour at its exact target until its own deadline, a cleared cue or departure from the station. */
    static void work(Mob worker,ResidentWorkGesture gesture,net.minecraft.world.phys.Vec3 target,long until){
        var body=FrontierV3ActorCarrierComposition.declaredBy(worker).orElseThrow(()->new IllegalArgumentException("work cue requires a declared physical body"));
        LABOUR.put(worker,new Labour(body.epoch(),gesture,target,until));advance(worker);
    }
    /** The worker's ordinary entity turn. */
    static void advance(Mob worker){
        var labour=LABOUR.get(worker);if(labour==null)return;
        if(worker.level().getGameTime()>=labour.until() || !worker.isAlive() || FrontierV3ActorCarrierComposition.declaredBy(worker)
                .filter(body->body.epoch()==labour.epoch()).isEmpty()){LABOUR.remove(worker);return;}
        face(worker,labour.target());pulse(worker,labour.gesture());
    }
    /** Rotation only, at the work owner's exact target; never movement or work credit. */
    static void face(Mob worker,net.minecraft.world.phys.Vec3 target){
        var eye=worker.getEyePosition();double dx=target.x-eye.x,dz=target.z-eye.z,across=Math.sqrt(dx*dx+dz*dz);
        // A crop underfoot has no direction: keep the heading. A head bends no further than vanilla lets it.
        float yaw=across<UNDERFOOT?worker.getYRot():(float)Math.toDegrees(Math.atan2(-dx,dz));
        float limit=worker.getMaxHeadXRot();
        float pitch=net.minecraft.util.Mth.clamp((float)-Math.toDegrees(Math.atan2(target.y-eye.y,across)),-limit,limit);
        worker.setYRot(yaw);worker.setXRot(pitch);worker.setYBodyRot(yaw);worker.setYHeadRot(yaw);
        // Head control runs in the same turn: ask it for this very pose, or the two would alternate.
        worker.getLookControl().setLookAt(eye.add(net.minecraft.world.phys.Vec3.directionFromRotation(pitch,yaw).scale(3)));
    }
    static boolean active(Mob worker){if(LABOUR.containsKey(worker))return true;var p=STAMPS.get(worker);return p!=null && p.gesture()!=ResidentWorkGesture.CLEAR && worker.level().getGameTime()<p.until();}
    static boolean pulse(Mob worker,ResidentWorkGesture gesture){
        if(gesture==ResidentWorkGesture.CLEAR)throw new IllegalArgumentException("use explicit work gesture retirement");
        var level=(ServerLevel)worker.level();
        var body=FrontierV3ActorCarrierComposition.declaredBy(worker).orElseThrow(()->new IllegalArgumentException("work cue requires a declared physical body"));
        var previous=STAMPS.get(worker);long now=level.getGameTime();
        if(previous!=null && previous.epoch()==body.epoch() && now<previous.until() && previous.gesture()==gesture)return false;
        long sequence=previous==null?1:Math.addExact(previous.sequence(),1);
        STAMPS.put(worker,new Stamp(body.epoch(),sequence,now+DURATION,gesture));
        send(level,worker,new ResidentWorkGesturePayload(worker.getId(),worker.getUUID(),body.epoch(),sequence,gesture,DURATION));return true;
    }
    /** Cues sent to this body so far; read only. */
    static long sequence(Mob worker){var p=STAMPS.get(worker);return p==null?0:p.sequence();}
    static void clear(Mob worker){
        LABOUR.remove(worker);
        var prior=STAMPS.get(worker);if(prior==null || prior.gesture()==ResidentWorkGesture.CLEAR)return;
        var body=FrontierV3ActorCarrierComposition.declaredBy(worker);
        if(body.isEmpty() || body.orElseThrow().epoch()!=prior.epoch()){STAMPS.remove(worker);return;}
        var level=(ServerLevel)worker.level();long sequence=Math.addExact(prior.sequence(),1);
        STAMPS.put(worker,new Stamp(prior.epoch(),sequence,level.getGameTime(),ResidentWorkGesture.CLEAR));
        send(level,worker,new ResidentWorkGesturePayload(worker.getId(),worker.getUUID(),prior.epoch(),sequence,ResidentWorkGesture.CLEAR,DURATION));
    }
    private static void send(ServerLevel level,Mob worker,ResidentWorkGesturePayload cue){
        for(var player:level.players())if(player.distanceToSqr(worker)<=128*128 && NetworkRegistry.hasChannel(player.connection,ResidentWorkGesturePayload.TYPE.id()))
            PacketDistributor.sendToPlayer(player,cue);
    }
    private FrontierV3WorkPresentation(){}
}

package io.farfrontier.palemirror.internal.frontier.v3.client;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import java.util.Comparator;
/** Setup-only rendezvous with received physical bodies; never derives their pose from old route origins. */
final class FrontierV3PilotEntityVisit {
    private static int targetId=-1;
    private static boolean sent;
    private static long retryAt;
    private static net.minecraft.world.phys.Vec3 requestedPoint;
    static void reset(){targetId=-1;sent=false;retryAt=0;requestedPoint=null;}
    static boolean ready(Minecraft minecraft,JsonObject action){
        var expectedType=ResourceLocation.parse(action.get("entityType").getAsString());
        var expectedName=FrontierV3PilotPresentationName.resolve(minecraft,action);
        if(expectedName==null)return false;
        double maximum=action.has("maxDistance")?action.get("maxDistance").getAsDouble():64.0;
        Entity target=targetId<0?minecraft.level.getEntitiesOfClass(Entity.class,minecraft.player.getBoundingBox().inflate(maximum),
                entity->FrontierV3PilotEntityIdentity.matches(minecraft,action,entity) && entity.isAlive() && !entity.isRemoved() && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(expectedType)
                        && entity.getCustomName()!=null && entity.getCustomName().getString().contains(expectedName)).stream()
                .min(Comparator.comparingDouble((Entity entity)->entity.distanceToSqr(minecraft.player)).thenComparing(Entity::getUUID)).orElse(null)
                :minecraft.level.getEntity(targetId);
        if(target==null){leaveBlockedPlacement(minecraft,action);return false;}
        double distance=action.has("standOff")?action.get("standOff").getAsDouble():0;
        double arrivalRange=distance>2?distance+1:2.5;
        boolean arrived=minecraft.player.onGround() && minecraft.player.distanceToSqr(target)<=arrivalRange*arrivalRange && minecraft.player.hasLineOfSight(target)
                && (distance<=2 || requestedPoint!=null && minecraft.player.position().distanceToSqr(requestedPoint)<=1)
                && FrontierV3ClientChunkReadiness.received(minecraft.level,minecraft.player.blockPosition());
        if(sent && arrived)return true;
        // The body can keep walking while the player's ordinary teleport/chunk packets settle.
        // Setup may renew its player-only rendezvous; never pin or move the resident.
        if(sent && minecraft.level.getGameTime()>=retryAt)sent=false;
        if(!sent){
            targetId=target.getId();minecraft.options.keyUp.setDown(false);minecraft.options.keyJump.setDown(false);
            double[] offset=standOff(minecraft,target,action.has("standOff")?action.get("standOff").getAsDouble():0);
            if(offset==null)return false;
            // Overview visits may retain creative flight. A supported rendezvous
            // requires normal gravity/contact so arrived can observe onGround.
            // Change only the player's ordinary ability after a safe floor was found.
            if(minecraft.player.getAbilities().flying){
                minecraft.player.getAbilities().flying=false;
                minecraft.player.onUpdateAbilities();
            }
            requestedPoint=target.position().add(offset[0],offset[1],offset[2]);
            minecraft.player.connection.sendCommand("execute at "+target.getUUID()+" run tp @s ~"+offset[0]+" ~"+offset[1]+" ~"+offset[2]);sent=true;retryAt=minecraft.level.getGameTime()+20;return false;
        }
        return false;
    }
    /** A setup player must not prevent the very body it is waiting to meet.
     * Only the player moves, to a received collision-supported neighbour. */
    private static void leaveBlockedPlacement(Minecraft minecraft,JsonObject action){
        if(!action.has("workerId") || !minecraft.player.getAbilities().instabuild || minecraft.level.getGameTime()<retryAt)return;
        retryAt=minecraft.level.getGameTime()+20;
        String worker=action.get("workerId").getAsString();
        minecraft.player.connection.sendCommand("pale_mirror v3 inspect actor "+worker);
        var received=FrontierV3TestPilotClient.diagnostics.get(new FrontierV3TestPilotClient.DiagnosticIdentity("actor",worker));
        if(received==null)return;var admission=received.value().getAsJsonObject("physicalAdmission");
        if(admission==null || !admission.has("placement") || !admission.get("placement").isJsonObject()
                || !"BODY_SPACE_OCCUPIED".equals(admission.get("status").getAsString()))return;
        var p=admission.getAsJsonObject("placement");
        var origin=new net.minecraft.world.phys.Vec3(p.get("x").getAsDouble()+0.5,p.get("y").getAsDouble(),p.get("z").getAsDouble()+0.5);
        if(minecraft.player.position().distanceToSqr(origin)>4)return;
        for(int direction=0;direction<8;direction++)for(int dy:new int[]{0,-1,1}){
            var point=origin.add(3*Math.cos(direction*Math.PI/4),dy,3*Math.sin(direction*Math.PI/4));
            var box=minecraft.player.getBoundingBox().move(point.subtract(minecraft.player.position()));
            if(!FrontierV3ClientChunkReadiness.received(minecraft.level,net.minecraft.core.BlockPos.containing(point))
                    || !minecraft.level.noCollision(minecraft.player,box) || minecraft.level.noCollision(minecraft.player,box.move(0,-0.1,0)))continue;
            minecraft.player.connection.sendCommand("tp @s "+point.x+" "+point.y+" "+point.z);return;
        }
    }
    /** Setup chooses a real collision-supported player contact, never a resident pose or canonical result. */
    private static double[] standOff(Minecraft minecraft,Entity target,double distance){
        if(distance==0)return new double[]{0,0,0};
        // A narrow outdoor lane need not intersect one of eight compass rays.
        // Keep the contact contract; sample the distant ring at bounded finer angles.
        int directions=distance>2?64:8;
        for(int direction=0;direction<directions;direction++)for(int dy:new int[]{0,-1,1}){
            double dx=Math.cos(direction*2*Math.PI/directions)*distance,dz=Math.sin(direction*2*Math.PI/directions)*distance;
            var point=target.position().add(dx,dy,dz);var box=minecraft.player.getBoundingBox().move(point.subtract(minecraft.player.position()));
            if(!FrontierV3ClientChunkReadiness.received(minecraft.level,net.minecraft.core.BlockPos.containing(point))
                    || !minecraft.level.noCollision(minecraft.player,box) || minecraft.level.noCollision(minecraft.player,box.move(0,-0.1,0)))continue;
            // A distant player waypoint explicitly needs a real open contact patch,
            // not a blind offset inside a house, chair, hole or unseen chunk.
            if(distance>2 && !openPatch(minecraft,box))continue;
            // A supported contact behind a wall can never satisfy arrived's LOS.
            // Match vanilla's eye-to-eye ray from the proposed player position.
            var eye=point.add(0,minecraft.player.getEyeHeight(),0);
            var sight=minecraft.level.clip(new net.minecraft.world.level.ClipContext(eye,target.getEyePosition(),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,minecraft.player));
            if(sight.getType()==net.minecraft.world.phys.HitResult.Type.MISS)return new double[]{dx,dy,dz};
        }
        return null;
    }
    private static boolean openPatch(Minecraft minecraft,net.minecraft.world.phys.AABB box){
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var shifted=box.move(x,0,z);
            var point=net.minecraft.core.BlockPos.containing(shifted.getCenter());
            if(!FrontierV3ClientChunkReadiness.received(minecraft.level,point) || !minecraft.level.noCollision(minecraft.player,shifted)
                    || minecraft.level.noCollision(minecraft.player,shifted.move(0,-.1,0)))return false;
        }
        return true;
    }
    private FrontierV3PilotEntityVisit(){}
}

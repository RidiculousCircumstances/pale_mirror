package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.BlockGetter;
import java.util.*;

/** Native bed pose evidence, independent of profession or care. It grants no rest reservation or movement. */
final class FrontierV3RestingPose {
    static boolean sleepingDimensions(LivingEntity entity){return entity.isSleeping()&&entity.getPose()==Pose.SLEEPING&&entity.getSleepingPos().isPresent();}
    static boolean otherSleeper(net.minecraft.server.level.ServerLevel level,BlockPos head,BlockPos foot,LivingEntity actor){
        return !level.getEntitiesOfClass(LivingEntity.class,new net.minecraft.world.phys.AABB(head).minmax(new net.minecraft.world.phys.AABB(foot)).inflate(.5),
            other->other!=actor&&other.isSleeping()&&other.getSleepingPos().filter(p->p.equals(head)||p.equals(foot)).isPresent()).isEmpty();
    }
    static boolean at(Entity entity,BlockGetter geometry,BlockPos support){
        if(!(entity instanceof LivingEntity living)||!living.isSleeping()||living.getPose()!=Pose.SLEEPING
                ||!living.getSleepingPos().equals(Optional.of(support))||!geometry.getBlockState(support).isBed(entity.level(),support,living))return false;
        return Math.abs(entity.getX()-(support.getX()+0.5))<0.001&&Math.abs(entity.getZ()-(support.getZ()+0.5))<0.001
                &&lying(entity.getY()-support.getY(),geometry.getBlockState(support).getCollisionShape(geometry,support));
    }
    /** Minecraft lays a body slightly above the mattress and lets it sink onto it; both are the same rest. */
    private static boolean lying(double height,net.minecraft.world.phys.shapes.VoxelShape mattress){
        double top=mattress.isEmpty()?LAID_AT:mattress.max(net.minecraft.core.Direction.Axis.Y);
        return height>Math.min(top,LAID_AT)-0.001&&height<Math.max(top,LAID_AT)+0.001;
    }
    private static final double LAID_AT=0.6875;
    static boolean current(LivingEntity entity){
        var position=entity.getSleepingPos();
        if(position.isEmpty()||!(entity.level() instanceof net.minecraft.server.level.ServerLevel level))return false;
        var pos=position.orElseThrow();var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null&&at(entity,chunk,pos);
    }
    private FrontierV3RestingPose(){}
}

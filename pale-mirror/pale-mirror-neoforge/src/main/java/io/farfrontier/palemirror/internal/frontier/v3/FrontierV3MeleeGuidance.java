package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import java.util.*;

/** A melee approach requests finite physical latitude; common navigation alone drives the body. */
final class FrontierV3MeleeGuidance {
    record Footwork(MeleeStrike strike,CombatOrder order,SurfaceAnchor origin,SurfaceAnchor target,long tick) { }
    record Access(MeleeRules rules,WorldBounds bounds,MovementOrder parent,FrontierV3ActorActuation actuation,CombatOrder permission,
            java.util.function.Function<Footwork,Optional<SurfaceAnchor>> footwork,java.util.function.BooleanSupplier retained,Runnable ready) {
        Access {
            Objects.requireNonNull(rules);Objects.requireNonNull(bounds);Objects.requireNonNull(parent);Objects.requireNonNull(actuation);
            Objects.requireNonNull(permission);Objects.requireNonNull(footwork);Objects.requireNonNull(retained);Objects.requireNonNull(ready);
            if(!actuation.id().execution().equals(permission.execution()) || !parent.actorId().equals(permission.execution().actorId())
                    || !parent.ownerId().equals(permission.execution().activityOwnerId()))throw new IllegalArgumentException("melee guidance has another retained owner");
        }
    }
    static void observe(ServerLevel level,FrontierWorldState state,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            Mob fighter,LivingEntity target,MeleeStrike strike,boolean tracking,long tick){
        if(!strike.attack().guidesApproach())return;
        var execution=strike.attacker().execution();var parent=MeleeApproach.parent(state,execution);
        if(parent.isEmpty()){trace(level,fighter,target,strike,"NO_PARENT");return;}
        var permission=CombatComposition.CAPABILITIES.current(state,execution,tick);
        if(permission.isEmpty() || !permission.orElseThrow().target().equals(strike.target())){trace(level,fighter,target,strike,"PERMISSION");return;}
        var actuation=FrontierV3ActorActuation.capture(state,fighter,execution,runtime::decodedState);
        var access=new Access(state.bootstrap().ruleset().melee(),state.bootstrap().bounds(),parent.orElseThrow(),actuation,permission.orElseThrow(),request->{
            var knowledge=CombatComposition.CAPABILITIES.require(execution).maneuverKnowledge(state,execution);
            var supported=PedestrianInteractionStations.within(knowledge.geometry(),request.origin(),4,Set.of()).stream().filter(knowledge::clearStation).toList();
            return MeleeFootwork.candidates(state.combat(),request.order(),request.strike().attack(),request.origin(),request.target(),supported,request.tick(),state.bootstrap().ruleset().melee())
                    .stream().filter(point->MeleePositions.available(state,request.order(),point,request.tick())).findFirst();
        },()->runtime.decodedState().map(current->strike.equals(current.combat().pending().get(strike.owner()))).orElse(false),
                ()->FrontierV3ActorProbeSchedule.wake(runtime,state,execution.actorId(),level.getGameTime()));
        observe(level,access,fighter,target,strike,tracking,tick);
    }
    static void observe(ServerLevel level,Access access,Mob fighter,LivingEntity target,MeleeStrike strike,boolean tracking,long tick){
        if(!strike.attack().guidesApproach())return;
        var deadline=FrontierV3CombatPresentation.guidanceDeadline(level,fighter,strike,access.rules());
        if(deadline.isEmpty()){trace(level,fighter,target,strike,"EXPIRED");return;}
        var order=access.parent();var actuation=access.actuation();
        var prior=FrontierV3LocalGoalCorrection.current(fighter,actuation,order);
        if(!tracking){
            trace(level,fighter,target,strike,prior.filter(p->p.token()==strike.attemptOrdinal()).isPresent()?"COMMITTED_RETAINED":"COMMITTED_WITHOUT_CORRECTION");
            return; // The last observed target is frozen until the original finite deadline.
        }
        var origin=FrontierV3BodyObservation.capture(fighter).supportedBody();
        var observed=FrontierV3BodyObservation.capture(target).support();
        if(origin.isEmpty() || observed.isEmpty()){trace(level,fighter,target,strike,"UNSUPPORTED_BODY");return;}
        var contact=observed.orElseThrow();var direction=fighter.position().subtract(target.position()).normalize();
        if(strike.attack()==MeleeAttack.FOLLOWUP && Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()))
                >strike.profile().reach()+access.rules().followup().technique().approachAllowance())return;
        var permission=access.permission();
        // A short contact step preserves the declared style gap; it never orders a backward retreat.
        double contactGap=Math.min(permission.style().preferredGapMicros()/1_000_000.0,
                strike.profile().reach()-access.rules().rangeHysteresisMicros()/1_000_000.0);
        double separation=strike.attack()==MeleeAttack.QUICK?Math.max(1.0,contactGap):strike.attack()==MeleeAttack.FOLLOWUP?
                Math.max(1.0,strike.profile().reach()-access.rules().rangeHysteresisMicros()/1_000_000.0):1.0;
        var station=SurfaceAnchor.at((int)Math.floor(target.getX()+direction.x*separation),contact.y(),(int)Math.floor(target.getZ()+direction.z*separation));
        if(strike.attack()==MeleeAttack.LATERAL || strike.attack()==MeleeAttack.FLANK || strike.attack()==MeleeAttack.RETREAT){
            if(prior.filter(value->value.token()==strike.attemptOrdinal()).isPresent())return;
            Optional<SurfaceAnchor> selected;
            try { selected=access.footwork().apply(new Footwork(strike,permission,origin.orElseThrow().supportingSurface(),contact,tick)); }
            catch(KnownPedestrianNavigation.RouteUnavailable waiting){trace(level,fighter,target,strike,"FOOTWORK_GEOMETRY_"+waiting.status());return;}
            if(selected.isEmpty())return;station=selected.orElseThrow();
        }
        final var selectedStation=station;
        int radius=strike.attack().closesDistance()?access.rules().engagements().lungeCorrectionBlocks():access.rules().engagements().contactCorrectionBlocks();
        if(strike.attack()==MeleeAttack.FLANK)radius=access.rules().training().number("footwork.flankRadius");
        final int permittedRadius=radius;
        if(origin.orElseThrow().supportingSurface().manhattanDistance(station)>radius
                && order.legalStations().stream().noneMatch(p->p.manhattanDistance(selectedStation)<=permittedRadius)){trace(level,fighter,target,strike,"OUTSIDE_LATITUDE");return;}
        if(strike.attack()==MeleeAttack.QUICK
                && Math.hypot(station.x()+0.5-target.getX(),station.z()+0.5-target.getZ())
                    >=Math.hypot(fighter.getX()-target.getX(),fighter.getZ()-target.getZ())){trace(level,fighter,target,strike,"CONTACT_RETAINED");return;}
        if(!permission.engagement().contains(station)){trace(level,fighter,target,strike,"PERMISSION");return;}
        var envelope=LocalNavigationEnvelope.between(origin.orElseThrow(),List.of(station));
        var allowed=envelope.permittedSupports().stream().filter(p->access.bounds().contains(p)
                && permission.engagement().contains(new SurfaceAnchor(p))).collect(java.util.stream.Collectors.toSet());
        if(!allowed.contains(station.support())){trace(level,fighter,target,strike,"OUTSIDE_SCOPE");return;}
        boolean changed=FrontierV3LocalGoalCorrection.offer(fighter,actuation,order,strike.attemptOrdinal(),station,new LocalNavigationEnvelope(allowed),deadline.getAsLong(),
                access.retained());
        if(changed)access.ready().run();
        trace(level,fighter,target,strike,changed?"OFFERED":"RETAINED");
    }
    private static void trace(ServerLevel level,Mob fighter,LivingEntity target,MeleeStrike strike,String result){
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"GUIDANCE",result);
    }
    private FrontierV3MeleeGuidance(){}
}

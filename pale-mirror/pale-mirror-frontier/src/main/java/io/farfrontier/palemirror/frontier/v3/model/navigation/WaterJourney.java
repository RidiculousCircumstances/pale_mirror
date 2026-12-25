package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;

/** One exact physical transition retained across native custody changes. The
 * original certificate and goal never become a new64-block allowance. */
public record WaterJourney(MovementOrder order,WaterCrossing crossing,TravelTrajectory trajectory,
        long authorityEpoch,Optional<TravelCorridor.Point> physicalPoint) implements BodyJourney {
    public WaterJourney {
        Objects.requireNonNull(order);Objects.requireNonNull(crossing);Objects.requireNonNull(trajectory);Objects.requireNonNull(physicalPoint);
        if(authorityEpoch<1||!crossing.profile().capabilities().contains(io.farfrontier.palemirror.frontier.v3.model.TraversalCapability.SWIMMING)
                ||!trajectory.corridor().points().getLast().equals(WaterCrossing.shorePose(crossing.exit()))
                    &&!trajectory.corridor().points().getLast().equals(WaterCrossing.shorePose(crossing.entry())))
            throw new IllegalArgumentException("water traversal lost its authority or confirmed exit");
    }
    public static WaterJourney depart(MovementOrder order,WaterCrossing crossing,long tick,double workPerTick,long epoch) {
        var path=crossing.corridor("water:"+order.actorId().value()+"/"+epoch,2);
        return new WaterJourney(order,crossing,TravelTrajectory.depart(path,tick,workPerTick),epoch,Optional.empty());
    }
    @Override public long departedAtTick(){return trajectory.checkpointTick();}
    @Override public long arrivalTick(){return physicalPoint.isPresent()?Long.MAX_VALUE:trajectory.arrivalTick();}
    @Override public boolean arrivedBy(long tick){return physicalPoint.isEmpty()&&trajectory.arrivedBy(tick);}
    @Override public TravelCorridor.Point pointAt(long tick){
        if(tick<departedAtTick())throw new IllegalArgumentException("water pose precedes its checkpoint");
        return physicalPoint.orElseGet(()->trajectory.pointAt(tick));
    }
    @Override public int waypointCount(){return trajectory.corridor().points().size();}
    public io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact targetShore(){
        return trajectory.corridor().points().getLast().equals(WaterCrossing.shorePose(crossing.exit()))?crossing.exit():crossing.entry();
    }
    /** Remaining physical path, including the actual pose after a native impulse.
     * Geometry validates this path, not merely the old shore-to-shore certificate. */
    public TravelCorridor remaining(long tick){
        var actual=pointAt(tick);var remaining=trajectory.corridor().suffix(physicalPoint.isPresent()?trajectory.checkpointWork():trajectory.workAt(tick));
        if(actual.equals(remaining.points().getFirst()))return remaining;
        return new TravelCorridor(remaining.geography(),List.of(actual,remaining.points().getFirst()),
                List.of(actual.distance(remaining.points().getFirst())*2)).followedBy(remaining);
    }
    /** Return along the original section. Its certificate and64-block limit are
     * retained; a replacement activity can take over only after actual landfall. */
    public WaterJourney retreat(long tick){
        if(physicalPoint.isEmpty())throw new IllegalArgumentException("water retreat needs a frozen actual pose");
        var actual=physicalPoint.orElseThrow();var original=crossing.corridor(trajectory.corridor().geography(),2);
        var prefix=original.prefix(original.closestWork(actual));
        var points=new ArrayList<>(prefix.points());Collections.reverse(points);
        var costs=new ArrayList<>(prefix.costs());Collections.reverse(costs);
        if(!points.getFirst().equals(actual)){costs.addFirst(actual.distance(points.getFirst())*2);points.addFirst(actual);}
        var path=new TravelCorridor(original.geography(),points,costs);
        return new WaterJourney(order,crossing,TravelTrajectory.depart(path,tick,trajectory.workPerTick()),authorityEpoch,Optional.of(actual));
    }
    public WaterJourney pause(long tick){
        if(physicalPoint.isPresent())return this;
        return new WaterJourney(order,crossing,trajectory.checkpoint(tick),authorityEpoch,Optional.of(trajectory.pointAt(tick)));
    }
    public WaterJourney observe(TravelCorridor.Point actual,long tick){
        if(physicalPoint.isEmpty()||tick<departedAtTick())throw new IllegalArgumentException("native pose needs a paused water clock");
        double progress=Math.max(trajectory.checkpointWork(),trajectory.corridor().closestWork(actual));
        var clock=new TravelTrajectory(trajectory.corridor(),tick,progress,trajectory.workPerTick());
        return new WaterJourney(order,crossing,clock,authorityEpoch,Optional.of(actual));
    }
    /** The actual native point starts the remaining path; no projection snaps
     * the body. Current geometry must approve any small joining connector. */
    public WaterJourney resume(long tick){
        if(physicalPoint.isEmpty()||tick<departedAtTick())throw new IllegalArgumentException("water resume needs its retained native point");
        var remaining=remaining(tick);
        return new WaterJourney(order,crossing,TravelTrajectory.depart(remaining,tick,trajectory.workPerTick()),authorityEpoch,Optional.empty());
    }
}

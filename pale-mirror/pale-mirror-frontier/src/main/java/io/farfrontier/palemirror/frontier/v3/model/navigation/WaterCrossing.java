package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.*;

/** A bounded continuous water section between real shore contacts. Interior
 * points are body poses, never pedestrian supports or workstation arrivals. */
public record WaterCrossing(NavigationContact entry, NavigationContact exit, UnitNavigationProfile profile,
                            List<BlockPosition> water, double waterDistance) {
    public static final int MAX_WATER_BLOCKS=64;
    public WaterCrossing {
        Objects.requireNonNull(entry); Objects.requireNonNull(exit); Objects.requireNonNull(profile);
        water=List.copyOf(water);
        if (water.isEmpty() || water.size()>MAX_WATER_BLOCKS+1 || entry.support().equals(exit.support())
                || !Double.isFinite(waterDistance) || waterDistance<=0 || waterDistance>MAX_WATER_BLOCKS+1e-7)
            throw new IllegalArgumentException("water crossing exceeds its continuous distance or lacks two shores");
        int y=water.getFirst().y();
        for (int i=0;i<water.size();i++) {
            var at=water.get(i);
            if (at.y()!=y || i>0 && horizontal(water.get(i-1),at)!=1)
                throw new IllegalArgumentException("water section needs adjacent columns at one surface level");
        }
        if (horizontal(entry.support().support(),water.getFirst())!=1
                || horizontal(exit.support().support(),water.getLast())!=1)
            throw new IllegalArgumentException("water section is disconnected from its shore contacts");
        double expected=water.size()-1+shoreDistance(water.getFirst(),entry)+shoreDistance(water.getLast(),exit);
        if (Math.abs(expected-waterDistance)>1e-7)
            throw new IllegalArgumentException("water length must include its actual boundary intersections");
    }
    private static long horizontal(BlockPosition a,BlockPosition b) {
        return Math.abs((long)a.x()-b.x())+Math.abs((long)a.z()-b.z());
    }
    /** Reconfirm departure from the observed sub-cell contact on this bank;
     * moving to an imagined centre is unnecessary and would need separate steering. */
    public WaterCrossing departingAt(NavigationContact contact){
        if(!contact.support().equals(entry.support()))throw new IllegalArgumentException("water departure changed its shore");
        if(contact.equals(entry))return this;
        return new WaterCrossing(contact,exit,profile,water,water.size()-1+shoreDistance(water.getFirst(),contact)+shoreDistance(water.getLast(),exit));
    }
    static double shoreDistance(BlockPosition water,NavigationContact shore) {
        double dx=shore.x()-(water.x()+.5),dz=shore.z()-(water.z()+.5);
        double fraction=Math.min(dx==0?Double.POSITIVE_INFINITY:.5/Math.abs(dx),
                dz==0?Double.POSITIVE_INFINITY:.5/Math.abs(dz));
        return Math.hypot(dx,dz)*fraction;
    }
    /** Standard source-water surface is8/9; keep the head above it, including
     * for a smaller declared body. This is not a standing contact. */
    static double feetY(int waterY,UnitNavigationProfile profile) {
        return waterY+8d/9-Math.min(.8,profile.height()/2);
    }
    static TravelCorridor.Point waterPose(BlockPosition at,UnitNavigationProfile profile) {
        return new TravelCorridor.Point(at.x()+.5,feetY(at.y(),profile),at.z()+.5);
    }
    static TravelCorridor.Point shorePose(NavigationContact at) {
        return new TravelCorridor.Point(at.x(),at.feetY(),at.z());
    }
    public double travelCost(double walkingCostMultiplier) {
        requirePace(walkingCostMultiplier);
        var first=water.getFirst();var last=water.getLast();double y=feetY(first.y(),profile);
        return walkingCostMultiplier*(Math.hypot(entry.x()-first.x()-.5,entry.z()-first.z()-.5)
                +Math.abs(entry.feetY()-y)+water.size()-1+Math.abs(exit.feetY()-y)
                +Math.hypot(exit.x()-last.x()-.5,exit.z()-last.z()-.5));
    }
    public Set<PedestrianGeometryRevision.Region> footprintRegions(int halo){
        var result=new HashSet<PedestrianGeometryRevision.Region>();var points=new ArrayList<>(water);
        points.add(entry.support().support());points.add(exit.support().support());
        for(var point:points)for(int x=(point.x()-halo)>>4;x<=(point.x()+halo)>>4;x++)
            for(int z=(point.z()-halo)>>4;z<=(point.z()+halo)>>4;z++)result.add(new PedestrianGeometryRevision.Region(x,z));
        return Set.copyOf(result);
    }
    private static void requirePace(double multiplier) {
        if (!Double.isFinite(multiplier)||multiplier<=0)throw new IllegalArgumentException("swimming pace needs a positive cost");
    }
    /** The existing trajectory clock can consume the same geometry in COLD.
     * The caller supplies measured/policy swimming cost, independently of the64-block bound. */
    public TravelCorridor corridor(String identity,double walkingCostMultiplier) {
        requirePace(walkingCostMultiplier);
        var points=new ArrayList<TravelCorridor.Point>();
        points.add(shorePose(entry));
        var first=waterPose(water.getFirst(),profile);
        var last=waterPose(water.getLast(),profile);
        add(points,new TravelCorridor.Point(first.x(),entry.feetY(),first.z()));
        for (var at:water)add(points,waterPose(at,profile));
        add(points,new TravelCorridor.Point(last.x(),exit.feetY(),last.z()));add(points,shorePose(exit));
        var costs=new ArrayList<Double>();
        for(int i=1;i<points.size();i++)costs.add(points.get(i-1).distance(points.get(i))*walkingCostMultiplier);
        return new TravelCorridor(identity,points,costs);
    }
    private static void add(List<TravelCorridor.Point> points,TravelCorridor.Point at) {
        if(!points.getLast().equals(at))points.add(at);
    }
}

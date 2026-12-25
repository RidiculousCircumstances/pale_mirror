package io.farfrontier.palemirror.frontier.v3.model.combat;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
/** Bounded melee station selection over common geometry/navigation. No role or local pathfinder. */
public final class MeleePositions {
    public static Optional<WeaponProfile> weapon(CombatState state,CombatOrder order){
        return Optional.ofNullable(state.armaments().get(order.owner())).filter(arm->arm.matches(order)).map(CombatState.Armament::profile);
    }
    public static boolean legal(CombatOrder order,WeaponProfile weapon,SurfaceAnchor station){
        long dx=(long)station.x()-order.targetPosition().x(),dy=(long)station.y()-order.targetPosition().y(),dz=(long)station.z()-order.targetPosition().z();
        return order.engagement().contains(station) && (dx!=0 || dz!=0) && dx*dx+dy*dy+dz*dz<=weapon.reach()*weapon.reach();
    }
    public static boolean permitted(FrontierWorldState state,CombatOrder order,WeaponProfile weapon,SurfaceAnchor station,long tick){
        var rules=state.bootstrap().ruleset().melee();var sector=MeleeTactics.sector(state.combat(),order,tick,rules);
        return tactical(order,weapon,station,sector,rules.engagements());
    }
    private static boolean tactical(CombatOrder order,WeaponProfile weapon,SurfaceAnchor station,MeleeSector sector,EngagementRules rules){
        boolean outer=CombatApproach.arc(order,sector,rules);
        if(!permitted(order,weapon,station,outer,rules))return false;
        if(outer)return true;
        return sector.role()==MeleeSector.Role.PRESSURE || sector.role()==MeleeSector.Role.SUPPORT
                || sector.alignment(station,order.targetPosition())>=rules.flankAlignmentPermille()/1000.0;
    }
    private static boolean permitted(CombatOrder order,WeaponProfile weapon,SurfaceAnchor station,boolean outer,EngagementRules rules){
        if(!outer)return legal(order,weapon,station);
        double distance=CombatEngagement.distance(station,order.targetPosition());
        return order.engagement().contains(station) && distance>=weapon.reach()+0.5 && distance<=rules.outerRadius()+1;
    }
    public static boolean needsReplacement(CombatState state,CombatOrder order,long tick,MeleeRules rules){
        return order.station().filter(station->!state.rejected(order,station,tick,rules)
                && weapon(state,order).filter(profile->{
                    return retains(order,profile,station,MeleeTactics.sector(state,order,tick,rules),rules);
                }).isPresent()).isEmpty();
    }
    public static boolean holding(FrontierWorldState state,CombatOrder order,long tick){
        var stance=state.combat().stances().get(order.owner());
        // Only a current physical contact can hold a position. Weapon recovery
        // alone cannot retain a station after the observed target moves away.
        return stance!=null && state.combat().holding(order,tick,state.bootstrap().ruleset().melee())
                && ActorBodyAuthority.retainsPhysicalCustody(state,order.execution().actorId())
                && ActorBodyAuthority.current(state,order.execution().actorId()).equals(stance.observer().body());
    }
    public static void requireClaim(FrontierWorldState state,CombatOrder order,SurfaceAnchor station,long tick){
        if(weapon(state.combat(),order).filter(profile->permitted(state,order,profile,station,tick)).isEmpty() || !available(state,order,station,tick)
                || !ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId()).test(station))
            throw new IllegalArgumentException("melee position has foreign reach or a competing spatial claim");
    }
    public static boolean available(FrontierWorldState state,CombatOrder order,SurfaceAnchor station,long tick){
        var rules=state.bootstrap().ruleset().melee();
        return MeleeManeuvers.available(state,order,station) && state.combat().positions().values().stream().filter(point->!point.execution().equals(order.execution()) && point.active(tick,rules)
                && point.execution().equals(state.actorExecutions().current(point.execution().activityKind()).get(point.execution().actorId())))
                .noneMatch(point->point.overlaps(station,order.navigation().widthMicros(),order.navigation().heightMicros()));
    }
    public static Optional<SurfaceAnchor> select(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers,long tick,Set<SurfaceAnchor> failed){return plan(state,order,knowledge,peers,tick,failed).station();}
    public static CombatPositionChoice plan(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers,long tick,Set<SurfaceAnchor> failed){
        var profile=weapon(state.combat(),order);if(profile.isEmpty())return new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
        var weapon=profile.orElseThrow();var rules=state.bootstrap().ruleset().melee();
        // An intercept is purposeful finite movement, not idle parking. Keep the
        // same service-turn, active-exit and body claims used by combat maneuvers.
        var access=ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId());
        var activePeers=peers.stream().filter(peer->peer.method()==CombatMethod.MELEE).filter(peer->peer.party().equals(order.party()) && peer.target().equals(order.target()))
                .filter(peer->{var point=state.combat().positions().get(peer.owner());return point!=null && point.active(tick,rules);}).toList();
        var retained=order.station().filter(station->knowledge.geometry().traversalPenalty(station)==0 && !failed.contains(station) && available(state,order,station,tick)
                && !state.combat().rejected(order,station,tick,rules) && permitted(state,order,weapon,station,tick)
                && !needsReplacement(state.combat(),order,tick,rules) && knowledge.clearStation(station) && access.test(station));
        if(retained.isPresent())try{knowledge.plannedBetween(order.actorPosition(),retained.orElseThrow());return new CombatPositionChoice(retained,MeleePosition.Reason.RESERVED);}
        catch(KnownPedestrianNavigation.RouteUnavailable waiting){
            if(waiting.status()!=PedestrianRouteResult.Status.NO_PATH)return new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
        }
        var sector=MeleeTactics.sector(state.combat(),order,tick,rules);
        boolean arc=CombatApproach.arc(order,sector,rules.engagements());
        int radius=arc?rules.engagements().outerRadius()+1:Math.min(rules.maximumRadius(),Math.max(1,(int)Math.ceil(weapon.reach())));
        var physical=PedestrianInteractionStations.within(knowledge.geometry(),order.targetPosition(),radius,Set.of()).stream()
                .filter(station->!failed.contains(station) && !state.combat().rejected(order,station,tick,rules) && tactical(order,weapon,station,sector,rules.engagements())
                        && (!arc || CombatApproach.score(order,sector,station,rules.engagements())<CombatApproach.score(order,sector,order.actorPosition(),rules.engagements()))
                        && knowledge.clearStation(station) && access.test(station)).toList();
        boolean missing=knowledgeMissing(knowledge.geometry(),order,weapon,radius,arc,rules.engagements());
        if(physical.isEmpty())return missing?pendingGeometry(knowledge,order):new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.NO_POSITION);
        var candidates=physical.stream().filter(station->available(state,order,station,tick)).toList();
        if(candidates.isEmpty())return new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.SPACE_OCCUPIED);
        var facing=MeleeRearApproach.facing(state.combat(),order,tick,rules);
        var ranked=rankApproach(order,weapon,candidates,activePeers,sector,rules,facing);
        // Spatial preference comes from the common navigator, independently of combat style.
        var preferred=ranked.stream().sorted(Comparator.comparingInt(knowledge.geometry()::traversalPenalty)).toList();
        try{var selected=reachable(preferred,rules.routeRequestLimit(),station->knowledge.plannedBetween(order.actorPosition(),station));
            if(selected.isEmpty() && missing)return pendingGeometry(knowledge,order);
            return new CombatPositionChoice(selected,selected.isPresent()?MeleePosition.Reason.RESERVED:MeleePosition.Reason.NO_PATH);
        }catch(KnownPedestrianNavigation.RouteUnavailable pending){
            if(pending.status()==PedestrianRouteResult.Status.NO_PATH)throw pending;
            return new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
        }
    }
    /** Missing columns/clearance cannot establish that every attack station is impossible. */
    public static boolean knowledgeMissing(PedestrianRouteGeometry geometry,CombatOrder order,WeaponProfile weapon,int radius,boolean outer,EngagementRules rules){
        for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            if(Math.abs(dx)+Math.abs(dz)==0 || Math.abs(dx)+Math.abs(dz)>radius)continue;
            var levels=geometry.surfacesAt(order.targetPosition().x()+dx,order.targetPosition().z()+dz);
            if(levels.isEmpty())return true;
            if(levels.stream().anyMatch(point->permitted(order,weapon,point,outer,rules) && !geometry.clearanceKnown(point)))return true;
        }
        return false;
    }
    private static CombatPositionChoice pendingGeometry(KnownPedestrianRouteKnowledge knowledge,CombatOrder order){
        // Request ordinary knowledge along the actual observed target, never invent a floor for a missing column.
        try{knowledge.plannedBetween(order.actorPosition(),order.targetPosition());}
        catch(KnownPedestrianNavigation.RouteUnavailable pending){ /* Shared planner retains the dependency. */ }
        return new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
    }
    /** Completed negative answers do not consume the outstanding-query budget or hide later candidates. */
    public static Optional<SurfaceAnchor> reachable(List<SurfaceAnchor> ranked,int requestLimit,java.util.function.Consumer<SurfaceAnchor> requireRoute){
        if(requestLimit<1)throw new IllegalArgumentException("invalid melee route request budget");
        KnownPedestrianNavigation.RouteUnavailable pending=null;int requests=0;
        for(var station:ranked)try{requireRoute.accept(station);return Optional.of(station);}
        catch(KnownPedestrianNavigation.RouteUnavailable unavailable){
            if(unavailable.status()==PedestrianRouteResult.Status.NO_PATH)continue;
            if(pending==null)pending=unavailable;
            if(++requests>=requestLimit)throw pending;
        }
        if(pending!=null)throw pending;return Optional.empty();
    }
    /** Pure ranking API: the caller supplies geometry candidates, never a fabricated route. */
    public static List<SurfaceAnchor> rank(CombatOrder order,WeaponProfile weapon,List<SurfaceAnchor> candidates,
            List<CombatOrder> peers,MeleeSector sector,MeleeRules rules,Optional<CombatFacing> facing){
        var claimed=peers.stream().filter(peer->!peer.execution().equals(order.execution())).flatMap(peer->peer.station().stream()).collect(java.util.stream.Collectors.toSet());
        return candidates.stream().distinct().filter(station->legal(order,weapon,station) && !claimed.contains(station)
                && (sector.role()==MeleeSector.Role.PRESSURE || sector.role()==MeleeSector.Role.SUPPORT
                    || sector.alignment(station,order.targetPosition())>=rules.engagements().flankAlignmentPermille()/1000.0))
                .sorted(Comparator.comparingDouble((SurfaceAnchor station)->score(order,weapon,station,peers,rules)+MeleeRearApproach.cost(order,station,
                facing)+rules.sectorWeightPermille()/1000.0*(1.0-sector.alignment(station,order.targetPosition())))
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).toList();
    }
    /** Same outer-arc/inner-contact preference for legacy and independently owned preparations. */
    public static boolean retains(CombatOrder order,WeaponProfile weapon,SurfaceAnchor station,MeleeSector sector,MeleeRules rules){
        if(CombatApproach.arc(order,sector,rules.engagements()))
            return permitted(order,weapon,station,true,rules.engagements()) && station.manhattanDistance(order.actorPosition())>1;
        return tactical(order,weapon,station,sector,rules.engagements());
    }
    public static List<SurfaceAnchor> rankApproach(CombatOrder order,WeaponProfile weapon,List<SurfaceAnchor> candidates,
            List<CombatOrder> peers,MeleeSector sector,MeleeRules rules,Optional<CombatFacing> facing){
        if(!CombatApproach.arc(order,sector,rules.engagements()))return rank(order,weapon,candidates,peers,sector,rules,facing);
        return candidates.stream().distinct().filter(station->permitted(order,weapon,station,true,rules.engagements())
                && CombatApproach.score(order,sector,station,rules.engagements())<CombatApproach.score(order,sector,order.actorPosition(),rules.engagements()))
                .sorted(Comparator.comparingDouble((SurfaceAnchor station)->CombatApproach.score(order,sector,station,rules.engagements())
                    +crowding(order,station,peers,rules)+MeleeRearApproach.cost(order,station,facing))
                    .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).toList();
    }
    private static double score(CombatOrder order,WeaponProfile weapon,SurfaceAnchor station,List<CombatOrder> peers,MeleeRules rules){
        double range=Math.hypot(station.x()-order.targetPosition().x(),station.z()-order.targetPosition().z());
        double preferred=Math.max(0.1,Math.min(order.style().preferredGapMicros()/1_000_000.0,weapon.reach()-rules.rangeHysteresisMicros()/1_000_000.0));
        return crowding(order,station,peers,rules)+2.0*Math.abs(range-preferred)+0.05*station.manhattanDistance(order.actorPosition());
    }
    private static double crowding(CombatOrder order,SurfaceAnchor station,List<CombatOrder> peers,MeleeRules rules){
        double crowding=0;
        for(var peer:peers)if(!peer.execution().equals(order.execution()) && peer.party().equals(order.party()) && peer.target().equals(order.target())){
            var point=peer.station().orElse(peer.actorPosition());double dx=station.x()-point.x(),dz=station.z()-point.z();
            double spacing=(order.navigation().width()+peer.navigation().width())/2.0+rules.engagements().spacingMicros()/1_000_000.0;
            crowding+=4.0*spacing*spacing/(1.0+dx*dx+dz*dz);
        }
        return crowding;
    }
    private MeleePositions(){}

    /** Current permission for an advisory positive candidate. Preferences may
     * change while calculating; reach, tactics, custody, claims and geometry
     * must still permit this exact standing contact at publication time. */
    public static boolean acceptsPrepared(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,
                                           SurfaceAnchor station,long tick) {
        var profile=weapon(state.combat(),order);var rules=state.bootstrap().ruleset().melee();
        if(profile.isEmpty() || !order.current(tick) || !available(state,order,station,tick)
                || state.combat().rejected(order,station,tick,rules) || !knowledge.clearStation(station)
                || !ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId()).test(station))return false;
        var weapon=profile.orElseThrow();var sector=MeleeTactics.sector(state.combat(),order,tick,rules);
        if(!tactical(order,weapon,station,sector,rules.engagements()))return false;
        if(order.station().equals(Optional.of(station)) && knowledge.geometry().traversalPenalty(station)==0
                && !needsReplacement(state.combat(),order,tick,rules))return true;
        boolean arc=CombatApproach.arc(order,sector,rules.engagements());
        int radius=arc?rules.engagements().outerRadius()+1:Math.min(rules.maximumRadius(),Math.max(1,(int)Math.ceil(weapon.reach())));
        return station.manhattanDistance(order.targetPosition())<=radius
                && knowledge.geometry().bounds().contains(station.support()) && knowledge.geometry().clearanceKnown(station)
                && knowledge.geometry().supportAvailable(station) && knowledge.geometry().clearStation(station)
                && (!arc || CombatApproach.score(order,sector,station,rules.engagements())<CombatApproach.score(order,sector,order.actorPosition(),rules.engagements()));
    }
}

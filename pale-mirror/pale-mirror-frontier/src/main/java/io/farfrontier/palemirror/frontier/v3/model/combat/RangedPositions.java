package io.farfrontier.palemirror.frontier.v3.model.combat;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
/** Bounded firing/retreat stations over shared multi-level geometry; never drives an actuator. */
public final class RangedPositions implements CombatPositioning.Strategy {
    public CombatMethod method(){return CombatMethod.CROSSBOW;}
    public static double distance(SurfaceAnchor a,SurfaceAnchor b){return Math.sqrt(Math.pow((long)a.x()-b.x(),2)+Math.pow((long)a.y()-b.y(),2)+Math.pow((long)a.z()-b.z(),2));}
    public boolean legal(FrontierWorldState s,CombatOrder o,SurfaceAnchor p,long t){
        return RangedTactics.legalStation(o,p,s.bootstrap().ruleset().ranged());
    }
    public boolean holding(FrontierWorldState s,CombatOrder o,long t){
        var sight=s.combat().ranged().stances().get(o.owner());var r=s.bootstrap().ruleset().ranged();
        return !RangedTactics.relocate(s.combat().ranged(),o,t) && sight!=null && sight.current(o,t,r) && sight.visible() && sight.clearShot() && sight.withinRange() && legal(s,o,o.actorPosition(),t)
                && ActorBodyAuthority.retainsPhysicalCustody(s,o.execution().actorId()) && ActorBodyAuthority.current(s,o.execution().actorId()).equals(sight.observer().body());
    }
    public boolean needsReplacement(FrontierWorldState s,CombatOrder o,long t){
        var sight=s.combat().ranged().stances().get(o.owner());var r=s.bootstrap().ruleset().ranged();
        var relocation=RangedTactics.followup(s.combat().ranged(),o,t).filter(v->RangedTactics.relocate(s.combat().ranged(),o,t));
        boolean needsRelocation=relocation.filter(v->o.station().filter(p->RangedTactics.relocationStation(v,o,p)).isEmpty()).isPresent();
        return needsRelocation || o.station().filter(p->legal(s,o,p,t) && !s.combat().rejected(o,p,t,s.bootstrap().ruleset().melee())).isEmpty()
                || sight!=null && sight.current(o,t,r) && (!sight.visible()||!sight.clearShot()||!sight.withinRange()) && o.station().filter(p->p.equals(o.actorPosition())).isPresent();
    }
    public CombatState reconcile(FrontierWorldState s,CombatState combat,ExactInventory inventory,CombatOrder o,long t,CombatCapabilities capabilities){return combat;}
    public CombatState enlisted(CombatState s,CombatOrder o,long t,MeleeRules rules){return s;}
    public CombatPositionChoice plan(FrontierWorldState s,CombatOrder o,KnownPedestrianRouteKnowledge k,List<CombatOrder> peers,long t,Set<SurfaceAnchor> failed){
        return new Search(s,o,k,peers,t,failed).advance(PreparationSliceBudget.inline()).orElseThrow();
    }
    /** Three rings, their bearings and route attempts keep their own cursors.
     * A pending route completes this disposable attempt with its addressed wait;
     * exhausting CPU alone preserves the cursor without publishing a refusal. */
    public static final class Search {
        private final FrontierRuleset rules;
        private final CombatState combat;
        private final java.util.function.Predicate<SurfaceAnchor> available;
        private final CombatOrder order;
        private final KnownPedestrianRouteKnowledge knowledge;
        private final List<CombatOrder> peers;
        private final Set<SurfaceAnchor> failed;
        private final Optional<RangedFollowup> relocation;
        private final long tick;
        private final List<TerrainColumn> columns=new ArrayList<>();
        private final Set<SurfaceAnchor> candidates=new LinkedHashSet<>();
        private final Set<SurfaceAnchor> serviceStations=new HashSet<>();
        private List<SurfaceAnchor> ranked;
        private int column,route,pending;
        private boolean unknown;
        private CombatPositionChoice completed;
        Search(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,List<CombatOrder> peers,long tick,Set<SurfaceAnchor> failed) {
            this(state.bootstrap().ruleset(),state.combat(),order,knowledge,peers,tick,failed,legacyAvailability(state,order,tick),CombatPositioning.holding(state,order,tick));
        }
        /** Existing algorithm with explicit owner-local mechanics and spatial access. */
        public Search(FrontierRuleset rules,CombatState combat,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,List<CombatOrder> peers,
                long tick,Set<SurfaceAnchor> failed,java.util.function.Predicate<SurfaceAnchor> available,boolean holding) {
            this.rules=Objects.requireNonNull(rules);this.combat=Objects.requireNonNull(combat);this.available=Objects.requireNonNull(available);
            this.order=order;this.knowledge=knowledge;this.peers=List.copyOf(peers);this.tick=tick;this.failed=Set.copyOf(failed);
            relocation=RangedTactics.followup(combat.ranged(),order,tick).filter(v->RangedTactics.relocate(combat.ranged(),order,tick));
            if(holding && RangedTactics.legalStation(order,order.actorPosition(),rules.ranged()) && available.test(order.actorPosition()))
                completed=new CombatPositionChoice(Optional.of(order.actorPosition()),MeleePosition.Reason.RESERVED);
            var rangedRules=rules.ranged();int preferred=RangedTactics.preferredRange(order,rangedRules);
            int outer=relocation.isPresent()?Math.max(preferred+3,(int)Math.ceil(distance(order.actorPosition(),order.targetPosition())+3)):preferred+3;
            double heading=Math.atan2(order.actorPosition().z()-order.targetPosition().z(),order.actorPosition().x()-order.targetPosition().x());
            for(int radius:new int[]{rangedRules.minimumRange()+1,preferred,Math.min(rangedRules.maximumRange()-1,outer)})for(int i=0;i<16;i++) {
                double angle=heading+i*Math.PI/8;
                columns.add(new TerrainColumn(order.targetPosition().x()+(int)Math.round(Math.cos(angle)*radius),
                        order.targetPosition().z()+(int)Math.round(Math.sin(angle)*radius)));
            }
        }
        private static java.util.function.Predicate<SurfaceAnchor> legacyAvailability(FrontierWorldState state,CombatOrder order,long tick) {
            var access=ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId());
            return point->CombatPositioning.available(state,order,point,tick) && access.test(point);
        }
        Set<TerrainColumn> columns(){return Set.copyOf(columns);}
        Set<SurfaceAnchor> serviceStations(){return Set.copyOf(serviceStations);}
        public Optional<CombatPositionChoice> advance(PreparationSliceBudget budget) {
            if(completed!=null)return Optional.of(completed);
            while(column<columns.size()) {
                if(!budget.tryAcquire())return Optional.empty();
                var next=columns.get(column++);var levels=knowledge.surfacesAt(next.x(),next.z());if(levels.isEmpty())unknown=true;
                serviceStations.addAll(levels);
                for(var point:levels)if(RangedTactics.legalStation(order,point,rules.ranged()) && knowledge.clearStation(point)
                        && !failed.contains(point) && !point.equals(order.actorPosition())
                        && !combat.rejected(order,point,tick,rules.melee())
                        && available.test(point)
                        && relocation.map(v->RangedTactics.relocationStation(v,order,point)).orElse(true))candidates.add(point);
            }
            if(ranked==null)ranked=candidates.stream().sorted(Comparator.comparingInt(knowledge.geometry()::traversalPenalty)
                    .thenComparingDouble(point->score(order,point,peers,rules.ranged()))
                    .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).toList();
            while(route<ranked.size()) {
                if(!budget.tryAcquire())return pending>0?finish(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING):Optional.empty();
                var station=ranked.get(route++);
                try {knowledge.plannedBetween(order.actorPosition(),station);return finish(Optional.of(station),MeleePosition.Reason.RESERVED);}
                catch(KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if(unavailable.status()!=PedestrianRouteResult.Status.NO_PATH && ++pending>=rules.melee().routeRequestLimit())
                        return finish(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
                }
            }
            if(pending>0)return finish(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
            if(unknown) {
                if(!budget.tryAcquire())return Optional.empty();
                try {knowledge.plannedBetween(order.actorPosition(),order.targetPosition());}catch(KnownPedestrianNavigation.RouteUnavailable waiting) { }
                return finish(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING);
            }
            return finish(Optional.empty(),MeleePosition.Reason.NO_PATH);
        }
        private Optional<CombatPositionChoice> finish(Optional<SurfaceAnchor> station,MeleePosition.Reason reason) {
            completed=new CombatPositionChoice(station,reason);return Optional.of(completed);
        }
    }
    static boolean acceptsPrepared(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,SurfaceAnchor station,long tick) {
        return order.current(tick) && CombatPositioning.permitsClaim(state,order,station,tick) && knowledge.clearStation(station)
                && !state.combat().rejected(order,station,tick,state.bootstrap().ruleset().melee())
                && RangedTactics.followup(state.combat().ranged(),order,tick).filter(v->RangedTactics.relocate(state.combat().ranged(),order,tick))
                        .map(v->RangedTactics.relocationStation(v,order,station)).orElse(true);
    }
    private static double score(CombatOrder o,SurfaceAnchor p,List<CombatOrder> peers,RangedRules r){
        double cost=distance(p,o.actorPosition())+2*Math.abs(distance(p,o.targetPosition())-RangedTactics.preferredRange(o,r));
        for(var peer:peers)if(!peer.owner().equals(o.owner())&&peer.party().equals(o.party())&&peer.target().equals(o.target())){
            var ally=peer.station().orElse(peer.actorPosition());double gap=distance(p,ally);if(gap<3)cost+=20*(3-gap);
            // Preserve a friendly front while favoring an offset line of fire instead of shooting through sword fighters.
            double vx=o.targetPosition().x()-p.x(),vz=o.targetPosition().z()-p.z();double norm=vx*vx+vz*vz;
            double along=((ally.x()-p.x())*vx+(ally.z()-p.z())*vz)/Math.max(1,norm);
            double across=Math.abs((ally.x()-p.x())*vz-(ally.z()-p.z())*vx)/Math.sqrt(Math.max(1,norm));
            if(along>0&&along<1&&across<2)cost+=(30+o.style().retreatWeight()/4.0)*(2-across);
            if(peer.method()==CombatMethod.MELEE){double ax=ally.x()-o.targetPosition().x(),az=ally.z()-o.targetPosition().z();if((p.x()-o.targetPosition().x())*ax+(p.z()-o.targetPosition().z())*az<0)cost+=12;}
        }
        return cost;
    }
}

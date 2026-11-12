package io.farfrontier.palemirror.frontier.v3.process;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
/** Guard coverage continuation. No body writer or path-search implementation. */
final class GuardPatrolProcess {
    /** Keep the exact admitted approach during windup; no retarget, role switch or body handoff. */
    static List<ProposedEvent> preparing(FrontierWorldState state,ScheduledAction action,GuardDuty duty,long tick) {
        return choosePreparing(state, action, duty, tick).events(state, action, duty, tick);
    }
    private static GuardPatrolDecision choosePreparing(FrontierWorldState state,ScheduledAction action,GuardDuty duty,long tick) {
        var strike=state.combat().pending().get(duty.id());
        if(strike==null || !strike.attacker().execution().equals(duty.execution()))throw new IllegalArgumentException("foreign preparing guard");
        var move=state.actorMovements().get(duty.execution().actorId());
        if(state.actorLocations().get(duty.execution().actorId()).condition().status()!=ActorLifeStatus.ALIVE
                || !state.actorExecutions().actors().get(duty.execution().actorId()).current().equals(Optional.of(duty.execution()))
                || CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).filter(order->order.target().equals(strike.target())).isEmpty()
                || move!=null || tick>=strike.impactAt(state.bootstrap().ruleset().melee()) || duty.mission().isEmpty()
                || !duty.mission().orElseThrow().response().equals(Optional.of(strike.target()))
                || duty.missionOrder().arrivedAt(state.actorLocations().get(duty.execution().actorId()).supportingSurface()))
            return new GuardPatrolDecision.Delay(state.bootstrap().ruleset().melee().sensingInterval());
        // No mission reselection while an exact effect is retained. The shared navigator
        // owns route waiting/blockage for this already admitted goal.
        return new GuardPatrolDecision.Admit();
    }
    static List<ProposedEvent> progress(FrontierWorldState state, ScheduledAction action, GuardDuty duty, long tick) {
        return chooseProgress(state, action, duty, tick, new Preparation()).events(state, action, duty, tick);
    }
    private static GuardPatrolDecision chooseProgress(FrontierWorldState state, ScheduledAction action, GuardDuty duty, long tick, Preparation prepared) {
        var input=inputs(state,duty,tick);var mission=input.mission();var threat=input.threat();var combatOrder=input.order();
        if(threat.isPresent() && combatOrder.filter(order->CombatPositioning.holding(state,order,tick)).isPresent())
            return new GuardPatrolDecision.Delay(state.bootstrap().ruleset().melee().sensingInterval());
        if(threat.isPresent() && mission.isPresent()) {
            if(!input.choosing(state,duty,tick)) {
                if(!duty.missionOrder().arrivedAt(state.actorLocations().get(duty.execution().actorId()).supportingSurface())) return start(state,action,duty,tick,prepared);
                return new GuardPatrolDecision.RefreshPosition();
            }
            var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
            var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).orElseThrow();
            return combatChoice(state,action,duty,order,knowledge,tick,Set.of(),prepared);
        }
        if(mission.isPresent() && mission.orElseThrow().response().isPresent()) {
            if (combatOrder.filter(order->state.combat().deferred(order,tick)).isEmpty()
                    && GuardResponse.investigating(state,duty,tick)) return search(state,action,duty,tick,prepared);
            var resumed=mission.orElseThrow().resume().orElseThrow().mission();
            if(ProtectionObligations.read(state,duty.home()).stream().anyMatch(target->target.kind()==resumed.targetKind() && target.id().equals(resumed.target())))
                return new GuardPatrolDecision.Select(resumed,true);
            mission=Optional.empty();
        }
        if (mission.isPresent()) {
            var goal = mission.orElseThrow();
            if (goal.watchUntil() == 0) {
                if (!duty.missionOrder().arrivedAt(state.actorLocations().get(duty.execution().actorId()).supportingSurface()))
                    return start(state, action, duty, tick,prepared);
                return new GuardPatrolDecision.Watch(goal);
            }
            if (tick < goal.watchUntil()) return new GuardPatrolDecision.Until(goal.watchUntil());
        }
        return selectPost(state,action,duty,tick,mission.map(value->value.visitOrdinal()+1).orElse(0L),prepared);
    }
    private static GuardPatrolDecision search(FrontierWorldState state,ScheduledAction action,GuardDuty duty,long tick,Preparation prepared) {
        var mission=duty.mission().orElseThrow();var rules=state.bootstrap().ruleset().security();
        var sighting=state.security().contact(duty.home(),mission.response().orElseThrow());
        if(mission.stage()!=GuardMission.Stage.SEARCH || mission.search().orElseThrow().sightingRevision()!=sighting.revision()) {
            var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
            prepared.touch(new SurfaceAnchor(sighting.position()),GuardResponse.MAX_CONTACT_STATION_DISTANCE);
            var station=approach(state,duty,knowledge,sighting.position(),prepared);
            if(station.isEmpty())return new GuardPatrolDecision.Delay(rules.observationInterval());
            var searching=mission.searching(station.orElseThrow(),0,0,sighting.revision());
            return new GuardPatrolDecision.Select(searching,false);
        }
        if(!duty.missionOrder().arrivedAt(state.actorLocations().get(duty.execution().actorId()).supportingSurface()))
            return start(state,action,duty,tick,prepared);
        var search=mission.search().orElseThrow();
        if(search.pauseUntil()==0) {
            return new GuardPatrolDecision.SearchPause(mission);
        }
        if(tick<search.pauseUntil())return new GuardPatrolDecision.Until(search.pauseUntil());
        if(search.probe()<rules.searchProbes()) {
            var contact=state.security().contact(duty.home(),mission.response().orElseThrow());
            var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
            if(prepared.probe==null) {
            prepared.touch(new SurfaceAnchor(contact.position()),rules.searchRadius());
            var excluded=new HashSet<>(search.visited());
            GuardEquipment.in(state,duty.home()).stream().filter(g -> !g.id().equals(duty.id()))
                    .flatMap(g -> g.mission().stream()).map(GuardMission::station).forEach(excluded::add);
            var entrances = FrontierWorldStateSupport.settlement(state.bootstrap(), duty.home()).structures().stream()
                    .flatMap(facility -> io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(facility).publicEntrances().stream())
                    .filter(port -> SecurityCoverage.distance(port.thresholdSurface(), new SurfaceAnchor(contact.position())) <= rules.searchRadius())
                    .map(FacilityTraversalPort::interiorConnector)
                    // The actual destination owns the search radius; a nearby threshold
                    // does not authorize its more distant (possibly raised) connector.
                    .filter(station -> SecurityCoverage.distance(station, new SurfaceAnchor(contact.position())) <= rules.searchRadius())
                    .filter(station -> !excluded.contains(station))
                    .filter(knowledge::clearStation)
                    .sorted(Comparator.comparingLong(station -> SecurityCoverage.distance(station, new SurfaceAnchor(contact.position())))).toList();
            var radial=PedestrianInteractionStations.within(knowledge.geometry(),new SurfaceAnchor(contact.position()),rules.searchRadius(),excluded)
                    .stream().filter(surface -> GuardResponse.permitsStation(state,duty,surface) && !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(surface.support())
                            && ServiceBoundaryComposition.turnoverPoint(state,surface).isEmpty())
                    .sorted(Comparator.comparingLong((SurfaceAnchor surface) -> -SecurityCoverage.distance(surface,new SurfaceAnchor(contact.position())))
                            .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
            var candidates = java.util.stream.Stream.concat(entrances.stream(), radial.stream()).distinct()
                    .filter(station -> GuardResponse.permitsStation(state, duty, station)).toList();
            prepared.probe=new Reachable(knowledge,mission.station(),candidates);
            }
            var selected=prepared.probe.advance(prepared);
            if(selected.isPresent())return new GuardPatrolDecision.Select(mission.searching(selected.orElseThrow(),search.probe()+1,0,search.sightingRevision()),false);
        }
        var resumed=mission.post().mission();
        return new GuardPatrolDecision.Select(resumed,true);
    }
    private static Optional<SurfaceAnchor> approach(FrontierWorldState state,GuardDuty duty,
            KnownPedestrianRouteKnowledge knowledge,BlockPosition position,Preparation prepared) {
        if(prepared.approach!=null)return prepared.approach.advance(prepared);
        var reserved=GuardEquipment.in(state,duty.home()).stream().filter(other -> !other.id().equals(duty.id()))
                .flatMap(other -> other.mission().stream()).map(GuardMission::station).collect(java.util.stream.Collectors.toSet());
        var origin=state.actorLocations().get(duty.execution().actorId()).supportingSurface();
        var stations=PedestrianInteractionStations.within(knowledge.geometry(),new SurfaceAnchor(position),
                GuardResponse.MAX_CONTACT_STATION_DISTANCE,reserved).stream().filter(station -> GuardResponse.permitsStation(state,duty,station))
                .sorted(Comparator.comparingLong((SurfaceAnchor station) -> SecurityCoverage.distance(station, new SurfaceAnchor(position)))
                        .thenComparingInt(knowledge.geometry()::traversalPenalty)
                        .thenComparingLong(station -> SecurityCoverage.distance(station,origin))).toList();
        prepared.approach=new Reachable(knowledge,origin,stations);
        return prepared.approach.advance(prepared);
    }
    private static GuardPatrolDecision selectPost(FrontierWorldState state,ScheduledAction action,GuardDuty duty,long tick,long ordinal,Preparation prepared) {
        if(prepared.post==null)prepared.post=new PostSelection(state,duty,ordinal);
        return prepared.post.advance(prepared);
    }
    /** Only the best eight contacts can be tried by the existing policy. Keep
     * that exact ordering in a bounded heap instead of sorting every contact. */
    private static final class PostSelection {
        private final FrontierWorldState state; private final GuardDuty duty; private final long ordinal;
        private final List<ProtectedTarget> targets; private final int offset;
        private final KnownPedestrianRouteKnowledge knowledge; private final Set<SurfaceAnchor> reserved;
        private final ServiceBoundaryComposition.TurnoverPreparation turnover;
        private int trial; private int column; private int height;
        private List<SurfaceAnchor> surfaces=List.of();
        private Comparator<SurfaceAnchor> order; private PriorityQueue<SurfaceAnchor> best;
        private Reachable reachable;
        private boolean checkingTurnover;
        PostSelection(FrontierWorldState state,GuardDuty duty,long ordinal) {
            this.state=state;this.duty=duty;this.ordinal=ordinal;
            targets=SecurityCoverage.posts(state,duty.home());
            offset=GuardEquipment.in(state,duty.home()).stream().map(GuardDuty::id).toList().indexOf(duty.id());
            knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
            reserved=GuardEquipment.in(state,duty.home()).stream().filter(other->!other.id().equals(duty.id()))
                    .flatMap(other->other.mission().stream()).map(GuardMission::station).collect(java.util.stream.Collectors.toSet());
            turnover=new ServiceBoundaryComposition.TurnoverPreparation(state);
        }
        GuardPatrolDecision advance(Preparation prepared) {
            while(trial<targets.size()) {
                var target=targets.get(Math.floorMod(ordinal+offset+trial,targets.size()));var origin=target.observationAnchor();
                if(best==null) {
                    order=Comparator.comparingInt(knowledge.geometry()::traversalPenalty)
                            .thenComparingLong((SurfaceAnchor point)->SecurityCoverage.distance(point,origin))
                            .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);
                    best=new PriorityQueue<>(8,order.reversed());
                }
                while(column<169 || height<surfaces.size()) {
                    if(checkingTurnover) {
                        // The retained inner cursor gets the renewed grant's
                        // first progress step; the parent must not consume it.
                        var station=surfaces.get(height);var region=turnover.advance(station,prepared.budget);
                        if(region.isEmpty())throw CpuYield.INSTANCE;
                        if(region.orElseThrow().point().isEmpty()) {
                            if(best.size()<8)best.add(station);
                            else if(order.compare(station,best.peek())<0){best.poll();best.add(station);}
                        }
                        checkingTurnover=false;height++;continue;
                    }
                    prepared.take();
                    if(height>=surfaces.size()) {
                        int dx=column/13-6,dz=column%13-6;
                        if(Math.max(Math.abs(dx),Math.abs(dz))<3){column++;continue;}
                        var cell=origin.offset(dx,0,dz);prepared.touch(cell,0);
                        surfaces=knowledge.surfacesAt(cell.x(),cell.z());height=0;column++;continue;
                    }
                    var station=surfaces.get(height);
                    if(SecurityCoverage.permitsPost(target,station) && !knowledge.geometry().blocked(station)
                            && !reserved.contains(station) && !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(station.support())) {
                        checkingTurnover=true;continue;
                    }
                    height++;
                }
                if(reachable==null)reachable=new Reachable(knowledge,state.actorLocations().get(duty.execution().actorId()).supportingSurface(),
                        best.stream().sorted(order).toList());
                var selected=reachable.advance(prepared);
                if(selected.isPresent())return new GuardPatrolDecision.Select(new GuardMission(target.kind(),target.id(),selected.orElseThrow(),ordinal,0,GuardMission.Stage.PATROL),false);
                trial++;column=0;height=0;surfaces=List.of();best=null;reachable=null;
            }
            return new GuardPatrolDecision.Delay(state.bootstrap().ruleset().security().watchTicks());
        }
    }
    private static GuardPatrolDecision start(FrontierWorldState state, ScheduledAction action, GuardDuty duty, long tick,Preparation prepared) {
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
        try { knowledge.plannedBetween(state.actorLocations().get(duty.execution().actorId()).supportingSurface(),duty.mission().orElseThrow().station()); }
        catch(KnownPedestrianNavigation.RouteUnavailable failure) {
            var combat=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick);
            if(failure.status()!=PedestrianRouteResult.Status.NO_PATH){
                if(combat.isPresent() && duty.mission().orElseThrow().response().isPresent()){
                    var order=combat.orElseThrow();
                    return new GuardPatrolDecision.PositionFailure(new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.ROUTE_PENDING));
                }
                throw failure;
            }
            if(combat.isPresent() && duty.mission().orElseThrow().response().isPresent())
                return combatChoice(state,action,duty,combat.orElseThrow(),knowledge,tick,Set.of(duty.mission().orElseThrow().station()),prepared);
            return selectPost(state,action,duty,tick,duty.mission().orElseThrow().visitOrdinal()+1,prepared);
        }
        return new GuardPatrolDecision.Admit();
    }
    static List<ProposedEvent> moving(FrontierWorldState state,ScheduledAction action,GuardDuty duty,ActorMovement movement,long tick) {
        return chooseMoving(state,action,duty,movement,tick,new Preparation()).events(state,action,duty,tick);
    }
    static boolean motionBlocked(FrontierWorldState state,GuardDuty duty,ActorMovement movement,long tick) {
        var knowledge=new GuardMissionMovementProvider().placementKnowledge(state,movement);
        var body=ActorMovementProcess.bodyAt(state,duty.execution().actorId(),tick);var goal=duty.mission().orElseThrow().station();
        var combat=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick);
        return combat.filter(order->CombatPositioning.holding(state,order,tick)
                || state.combat().deferred(order,tick) && duty.mission().orElseThrow().response().isPresent()
                || GuardResponse.redirect(state,duty,tick)).isPresent()
                || knowledge.geometry().clearanceKnown(goal) && !knowledge.clearStation(goal)
                || PedestrianRoutePlanning.peek(knowledge.geometry(),body.supportingSurface(),goal)
                        .filter(result->result.status()==PedestrianRouteResult.Status.NO_PATH).isPresent();
    }
    private static GuardPatrolDecision chooseMoving(FrontierWorldState state,ScheduledAction action,GuardDuty duty,ActorMovement movement,long tick,Preparation prepared) {
        prepared.touch(duty.mission().orElseThrow().station(),0);
        var combat=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick);
        if(!motionBlocked(state,duty,movement,tick))return combat.isPresent() && duty.mission().orElseThrow().response().isPresent()
                ?new GuardPatrolDecision.RefreshPosition():new GuardPatrolDecision.Delay(20);
        var checkpoint=ActorMovementInterruptionPlanner.checkpoint(state,movement,tick);
        if(checkpoint.isEmpty())return new GuardPatrolDecision.Delay(20);
        var interrupted=new ActorMovementInterrupted(duty.execution().actorId(),movement.order().goalRevision(),tick,checkpoint.orElseThrow(),movement.executionId());
        var after=ActorMovementInterruptionPlanner.reduce(state,duty.execution().actorId(),interrupted);
        GuardPatrolDecision next;
        if(combat.filter(order->CombatPositioning.holding(state,order,tick)).isPresent())
            next=new GuardPatrolDecision.Delay(state.bootstrap().ruleset().melee().sensingInterval());
        else {
            var order=CombatComposition.CAPABILITIES.current(after,duty.execution(),tick);
            if(order.isPresent() && (!after.combat().deferred(order.orElseThrow(),tick) || duty.mission().orElseThrow().response().isPresent()))
                next=combatChoice(after,action,duty,order.orElseThrow(),new GuardMissionMovementProvider().placementKnowledge(after,movement),tick,
                        Set.of(duty.mission().orElseThrow().station()),prepared);
            else next=selectPost(after,action,duty,tick,duty.mission().orElseThrow().visitOrdinal()+1,prepared);
        }
        return new GuardPatrolDecision.Interrupt(movement,checkpoint.orElseThrow(),next);
    }
    private static GuardPatrolDecision combatChoice(FrontierWorldState state,ScheduledAction action,GuardDuty duty,CombatOrder order,
            KnownPedestrianRouteKnowledge knowledge,long tick,Set<SurfaceAnchor> failed,Preparation prepared){
        if(state.combat().deferred(order,tick)){
            var resumed=duty.mission().orElseThrow().post().mission();
            return new GuardPatrolDecision.Select(resumed,false);
        }
        // A route wait completes a disposable decision, not the retained action.
        // Resume against newly delivered reads; a CPU yield alone keeps its cursor.
        if(prepared.positionSearch==null || prepared.position!=null && prepared.position.awaitingRoutes()) {
            prepared.positionSearch=new PreparedCombatPosition.Search(state,order,knowledge,CombatComposition.CAPABILITIES.orders(state,tick),tick,failed);
            prepared.position=null;
        }
        var completed=prepared.positionSearch.advance(prepared.budget);
        if(completed.isEmpty())throw CpuYield.INSTANCE;
        prepared.position=completed.orElseThrow();var choice=prepared.position.choice();
        if(choice.station().isPresent())return new GuardPatrolDecision.Select(duty.mission().orElseThrow().responding(choice.station().orElseThrow(),order.target()),false);
        return new GuardPatrolDecision.PositionFailure(choice);
    }
    static List<ProposedEvent> selectedFailure(ScheduledAction action,GuardDuty duty,CombatOrder order,CombatPositionChoice choice,long tick,long interval) {
        if(choice.station().isPresent())throw new IllegalArgumentException("a negative position cannot admit a station");
        return List.of(new ProposedEvent(duty.id(),choice.event(order)),scheduled(action,duty,Math.addExact(tick,interval)));
    }
    static List<ProposedEvent> retainPosition(FrontierWorldState state,ScheduledAction action,GuardDuty duty,CombatOrder order,long tick){
        if(order.station().filter(station->!CombatPositioning.permitsClaim(state,order,station,tick)).isPresent())
            return selectedFailure(action,duty,order,new CombatPositionChoice(Optional.empty(),MeleePosition.Reason.SPACE_OCCUPIED),tick,
                    state.bootstrap().ruleset().melee().sensingInterval());
        var prior=state.combat().positions().get(order.owner());var rules=state.bootstrap().ruleset().melee();
        if(prior==null || !prior.matches(order) || tick-prior.atTick()>=rules.positionLeaseTicks()/2)
            return List.of(new ProposedEvent(duty.id(),new CombatEvent.PositionPlanned(order.execution(),order.target(),order.targetPosition(),order.station(),MeleePosition.Reason.RESERVED)),
                    scheduled(action,duty,tick+rules.sensingInterval()));
        return List.of(scheduled(action,duty,tick+rules.sensingInterval()));
    }
    private static final class Reachable {
        private final KnownPedestrianRouteKnowledge knowledge; private final SurfaceAnchor origin;
        private final List<SurfaceAnchor> candidates; private int next;
        Reachable(KnownPedestrianRouteKnowledge knowledge,SurfaceAnchor origin,List<SurfaceAnchor> candidates) {
            this.knowledge=knowledge;this.origin=origin;this.candidates=List.copyOf(candidates);
        }
        Optional<SurfaceAnchor> advance(Preparation prepared) {
            while(next<candidates.size()) {
                prepared.take();var station=candidates.get(next);
                try {knowledge.plannedBetween(origin,station);return Optional.of(station);}
                catch(KnownPedestrianNavigation.RouteUnavailable failure) {
                    if(failure.status()!=PedestrianRouteResult.Status.NO_PATH)throw failure;
                    next++;
                }
            }
            return Optional.empty();
        }
    }
    private static ProposedEvent scheduled(ScheduledAction action, GuardDuty duty, long tick) {
        return new ProposedEvent(duty.id(), new ScheduleEffect.Rescheduled(action.id(), GuardContinuation.progress(duty.id(), tick)));
    }
    static final class Preparation {
        private final Set<TerrainColumn> columns=new HashSet<>();
        private PreparedCombatPosition position;
        private PreparedCombatPosition.Search positionSearch;
        private GuardPatrolDecision decision;
        private Reachable approach; private Reachable probe; private PostSelection post;
        private PreparationSliceBudget budget=PreparationSliceBudget.inline();
        private PedestrianCalculationMemory reads=PedestrianCalculationMemory.empty();
        private void take(){if(!budget.tryAcquire())throw CpuYield.INSTANCE;}
        PedestrianCalculationMemory reads(){return reads;}
        void reads(PedestrianCalculationMemory value){reads=value;}
        private void touch(SurfaceAnchor origin,int radius) {
            for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++)columns.add(new TerrainColumn(origin.x()+dx,origin.z()+dz));
        }
        Set<TerrainColumn> columns(){return Set.copyOf(columns);}
        Optional<PreparedCombatPosition> position(){return Optional.ofNullable(position);}
        GuardPatrolDecision decision(){return Objects.requireNonNull(decision);}
    }
    private static final class CpuYield extends RuntimeException {
        private static final CpuYield INSTANCE=new CpuYield();
        private CpuYield(){super(null,null,false,false);}
    }
    static Optional<Preparation> advance(FrontierWorldState state,ScheduledAction action,GuardDuty duty,long tick,Preparation prepared) {
        prepared.budget=PreparationSliceBudget.bounded(128);prepared.decision=null;
        try {
            if(state.combat().pending().containsKey(duty.id()))prepared.decision=choosePreparing(state,action,duty,tick);
            else {
                var movement=state.actorMovements().get(duty.execution().actorId());
                if(movement==null)prepared.decision=chooseProgress(state,action,duty,tick,prepared);
                else if(GuardResponse.redirect(state,duty,tick)) {
                    var checkpoint=ActorMovementInterruptionPlanner.checkpoint(state,movement,tick);
                    prepared.decision=checkpoint.<GuardPatrolDecision>map(body->new GuardPatrolDecision.Interrupt(movement,body,new GuardPatrolDecision.Redirect()))
                            .orElseGet(()->new GuardPatrolDecision.Delay(state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval()));
                } else prepared.decision=chooseMoving(state,action,duty,movement,tick,prepared);
            }
        } catch(CpuYield unfinished) {return Optional.empty();}
        catch(KnownPedestrianNavigation.RouteUnavailable pending) {
            prepared.decision=new GuardPatrolDecision.Delay(state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval());
        }
        return Optional.of(prepared);
    }
    private GuardPatrolProcess() { }

    /** One shared branch predicate for synchronous policy and conditional preparation. */
    private record Inputs(Optional<GuardMission> mission,Optional<SecurityState.Contact> threat,Optional<CombatOrder> order) {
        boolean choosing(FrontierWorldState state,GuardDuty duty,long tick) {
            return threat.isPresent() && mission.isPresent()
                    && order.filter(value->CombatPositioning.holding(state,value,tick)).isEmpty()
                    && !(mission.orElseThrow().response().equals(Optional.of(threat.orElseThrow().target()))
                            && !GuardResponse.redirect(state,duty,tick));
        }
    }
    private static Inputs inputs(FrontierWorldState state,GuardDuty duty,long tick) {
        var mission=duty.mission();
        if(mission.isPresent() && !GuardResponse.targetRetained(state,duty))mission=Optional.empty();
        var threat=GuardResponse.contact(state,duty,tick);
        var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick);
        if(order.filter(value->state.combat().deferred(value,tick)).isPresent())threat=Optional.empty();
        return new Inputs(mission,threat,order);
    }
    static Optional<CombatOrder> tacticalOrder(FrontierWorldState state,GuardDuty duty,long tick) {
        var input=inputs(state,duty,tick);
        return input.choosing(state,duty,tick)?Optional.of(input.order().orElseThrow()):Optional.empty();
    }
    static List<ProposedEvent> selectedTactical(GuardDuty duty,CombatOrder order,SurfaceAnchor station,long tick) {
        return List.of(new ProposedEvent(duty.id(),new GuardMissionSelected(duty.id(),duty.revision(),
                duty.mission().orElseThrow().responding(station,order.target()))),GuardContinuation.wake(duty.id(),tick));
    }
}

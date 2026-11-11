package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Safety owns a disposable destination choice. Current family checkpoints and
 * resource/body custody are proved again before any fresh movement is emitted. */
final class EvasionReviewAdvice {
    private EvasionReviewAdvice() { }
    private record Target(SubjectId episode,SubjectId home,SurfaceAnchor origin,PedestrianPathProof path) { }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action) {
                throw new IllegalArgumentException("safety planning requires its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action,SimInstant at) {
                return EvasionProcess.review(state,action,at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
                if(!action.kind().equals(EvasionProcess.REVIEW) || !action.id().equals(EvasionProcess.at(action.subject(),action.dueAt().ticks()).id())
                        || at.compareTo(action.dueAt())<0)throw new IllegalArgumentException("foreign or future safety preparation");
                var episode=snapshot.combat().evasions().get(action.subject());
                if(episode==null)return Optional.empty(); // Retired schedule has only its ordinary cancellation left.
                var resident=Objects.requireNonNull(snapshot.humanPopulation().resident(action.subject()),"declared safety resident");
                // The security incident retains its declared settlement scope;
                // migration cannot silently reclassify that unfinished owner.
                FrontierWorldStateSupport.settlement(snapshot.bootstrap(),episode.scope());
                var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,episode.scope());
                return Optional.of(ScheduledAdvisory.sliced(owner,ScheduledAdviceService.RESPONSIVE,ScheduledExecutionUrgency.COMBAT,new java.util.function.Supplier<>() {
                    private Search search;
                    private ScheduledAdvisory.Completion<FrontierWorldState> completed;
                    @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                        if(completed!=null)return Optional.of(completed);
                        if(search==null) {
                            var prefix=EvasionProcess.prefix(snapshot,action,at.ticks());
                            if(prefix.request().isEmpty())return done(Optional.empty());
                            search=new Search(prefix);
                        }
                        var result=search.advance(512);
                        if(search.awaitingRoute)return Optional.of(checked(Optional.empty()));
                        return result.map(this::completion);
                    }
                    private Optional<ScheduledAdvisory.Completion<FrontierWorldState>> done(Optional<Target> target) {
                        return Optional.of(completion(target));
                    }
                    private ScheduledAdvisory.Completion<FrontierWorldState> completion(Optional<Target> target) {
                        search=null;
                        var result=checked(target);
                        // Only a completed positive proof is reusable. A negative
                        // owner checkpoint must be revisited after its dependency wakes.
                        if(target.isPresent())completed=result;
                        return result;
                    }
                    private ScheduledAdvisory.Completion<FrontierWorldState> checked(Optional<Target> target) {
                        return new ScheduledAdvisory.Completion<>() {
                            private String rejection="NONE";
                            @Override public String rejectionReason() { return rejection; }
                            private Optional<ScheduledPreparation> reject(String reason) { rejection=reason;return Optional.empty(); }
                            @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current,SimInstant now) {
                                rejection="NONE";
                                if(current.bootstrap()!=snapshot.bootstrap())return reject("SAFETY_BOOTSTRAP");
                                if(now.compareTo(at)<0)return reject("SAFETY_TIME");
                                if(!resident.equals(current.humanPopulation().resident(action.subject())))return reject("SAFETY_RESIDENT");
                                // Never reuse checkpoint events, execution generations or clocks
                                // from the old private preview, including a newly released work owner.
                                var fresh=EvasionProcess.prefix(current,action,now.ticks());
                                if(fresh.request().isEmpty())return Optional.of(new ScheduledPreparation.Ready(fresh::events));
                                // The shared planning continuation already acquires the
                                // worker's declared unresolved route. A negative result
                                // must publish that wait, never repeat the whole search
                                // (including service geometry) on the native owner.
                                if(target.isEmpty())return Optional.of(new ScheduledPreparation.Ready(
                                        ()->EvasionProcess.waitingForDestination(fresh,action,now.ticks())));
                                var choice=target.orElseThrow();var request=fresh.request().orElseThrow();
                                var value=request.episode();var state=fresh.following();var point=choice.path().destination();
                                if(!choice.episode().equals(value.id()) || !choice.home().equals(value.scope()))return reject("SAFETY_EPISODE");
                                if(!choice.origin().equals(request.origin()))return reject("SAFETY_ORIGIN");
                                if(EvasionDestinations.rank(request.origin(),value.threatPosition(),List.of(point),List.of(),state.bootstrap().ruleset().evasion()).isEmpty()
                                        || FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(point.support())
                                        || ServiceBoundaryComposition.turnoverPoint(state,point).isPresent())return reject("SAFETY_THREAT_OR_DESTINATION");
                                var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,value.scope(),List.of()).forActor(state,action.subject());
                                if(!knowledge.clearStation(point) || !knowledge.supportsPath(choice.path())
                                        || approachesThreat(choice.path().surfaces(),request.origin(),value.threatPosition()))return reject("SAFETY_PATH");
                                return Optional.of(new ScheduledPreparation.Ready(()->EvasionProcess.selected(fresh,action,now.ticks(),point)));
                            }
                        };
                    }
                }));
            }
        };
    }
    private static boolean approachesThreat(List<SurfaceAnchor> path,SurfaceAnchor origin,Optional<SurfaceAnchor> threat) {
        return threat.isPresent() && path.stream().anyMatch(point->EvasionDestinations.distance(point,threat.orElseThrow())+1
                <EvasionDestinations.distance(origin,threat.orElseThrow()));
    }
    /** Same finite interaction diamond/ranking as the synchronous policy, with
     * columns and individual levels charged to this exact unfinished owner. */
    private static final class Search {
        private final FrontierWorldState state;
        private final Evasion value;
        private final SurfaceAnchor origin;
        private final KnownPedestrianRouteKnowledge knowledge;
        private final PedestrianRouteGeometry geometry;
        private final int radius;
        private final List<SurfaceAnchor> candidates=new ArrayList<>();
        private Iterator<SurfaceAnchor> levels=Collections.emptyIterator();
        private List<SurfaceAnchor> ranked;
        private int dx,dz,index;
        private boolean awaitingRoute;
        private Search(EvasionProcess.ReviewPrefix prefix) {
            state=prefix.following();var request=prefix.request().orElseThrow();value=request.episode();origin=request.origin();
            knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,value.scope(),List.of()).forActor(state,value.actor());
            geometry=knowledge.geometry();radius=state.bootstrap().ruleset().evasion().searchRadius();dx=-radius;dz=-radius;
        }
        Optional<Optional<Target>> advance(int allowance) {
            awaitingRoute=false;
            var budget=PreparationSliceBudget.bounded(allowance);
            while(budget.tryAcquire()) {
                if(ranked!=null) {
                    if(index>=ranked.size())return Optional.of(Optional.empty());
                    var point=ranked.get(index++);
                    try {
                        var route=knowledge.plannedBetween(origin,point);
                        if(approachesThreat(route,origin,value.threatPosition()))continue;
                        var path=PedestrianPathProof.from(route);
                        if(!knowledge.supportsPath(path))throw new IllegalStateException("safety planner returned an invalid captured path");
                        return Optional.of(Optional.of(new Target(value.id(),value.scope(),origin,path)));
                    }catch(KnownPedestrianNavigation.RouteUnavailable pending) {
                        if(pending.status()!=PedestrianRouteResult.Status.NO_PATH) {
                            // A declared external wait returns to the owning continuation;
                            // it is never an empty CPU slice or proof of disconnection.
                            index--;awaitingRoute=true;
                            return Optional.of(Optional.empty());
                        }
                    }
                } else if(levels.hasNext()) {
                    var surface=levels.next();
                    if(surface.manhattanDistance(origin)<=radius && geometry.bounds().contains(surface.support())
                            && geometry.clearanceKnown(surface) && geometry.supportAvailable(surface) && geometry.clearStation(surface)
                            && knowledge.clearStation(surface) && !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(surface.support())
                            && ServiceBoundaryComposition.turnoverPoint(state,surface).isEmpty())candidates.add(surface);
                } else if(dx>radius) {
                    var protection=GuardEquipment.in(state,value.scope()).stream().filter(g->io.farfrontier.palemirror.frontier.v3.model.security.SecurityDispatch.eligible(state,g))
                            .map(g->state.actorLocations().get(g.execution().actorId()).supportingSurface()).toList();
                    ranked=EvasionDestinations.rank(origin,value.threatPosition(),candidates,protection,state.bootstrap().ruleset().evasion());
                } else {
                    int x=dx,z=dz;
                    if(++dz>radius) { dz=-radius;dx++; }
                    if(Math.abs(x)+Math.abs(z)>0 && Math.abs(x)+Math.abs(z)<=radius)
                        levels=geometry.surfacesAt(origin.x()+x,origin.z()+z).iterator();
                }
            }
            return Optional.empty();
        }
    }
}

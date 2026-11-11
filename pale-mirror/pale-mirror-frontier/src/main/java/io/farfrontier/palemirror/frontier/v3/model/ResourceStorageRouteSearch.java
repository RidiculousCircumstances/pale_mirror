package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorPreparationInputs;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Private equipment discovery cursor. A candidate carries its declared port;
 * coordinates never discover a permission lens or a resource owner. */
final class ResourceStorageRouteSearch<T> {
    enum ContactPolicy { DISCOVER_APPROACH, RETAIN_DECLARED_STATION }
    record Candidate<T>(T value, ShipmentEndpoint endpoint) { }
    record Found<T>(T value, ShipmentEndpoint endpoint, Optional<PedestrianRouteReceipt> route) { }
    private record Lens(ShipmentEndpoint endpoint,List<PedestrianCalculationMemory.Read> reads) {
        boolean current(FrontierWorldState state,SubjectId actor,SurfaceAnchor origin,UnitNavigationProfile profile) {
            var knowledge=ResourceStorageNavigation.forDeparture(state,origin,endpoint).forActor(state,actor);
            for(var read:reads) {
                var query=read.query();
                if(!read.matches(knowledge.routeRequest(query.start(),query.target(),query.extent())))return false;
            }
            return true;
        }
    }
    private record Attempt(ShipmentEndpoint endpoint, Set<PedestrianGeometryRevision.Region> footprint,
            PedestrianGeometryRevision geometry, List<Lens> reads) {
        static Attempt capture(FrontierWorldState state, SubjectId actor, SurfaceAnchor origin, UnitNavigationProfile profile,
                ShipmentEndpoint endpoint, List<Lens> reads) {
            var regions=new HashSet<PedestrianGeometryRevision.Region>();
            // The local positive shortcut surveys at most sixteen blocks. Port
            // contact discovery uses the bounded native interaction envelope.
            area(regions,origin.x(),origin.z(),16+Math.max(1,profile.footprintRadius()));
            var position=state.inventory().surfaces().get(endpoint.containerId()).position(state);
            area(regions,position.x(),position.z(),8);
            var knowledge=ResourceStorageNavigation.forDeparture(state,origin,endpoint).forActor(state,actor);
            for(var contact:ShipmentEndpointComposition.approachStations(state,endpoint,knowledge))area(regions,contact.x(),contact.z(),4);
            area(regions,endpoint.station().x(),endpoint.station().z(),4);
            return new Attempt(endpoint,Set.copyOf(regions),knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions),List.copyOf(reads));
        }
        boolean current(FrontierWorldState state,SubjectId actor,SurfaceAnchor origin,UnitNavigationProfile profile) {
            var knowledge=ResourceStorageNavigation.forDeparture(state,origin,endpoint).forActor(state,actor);
            if(!knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(footprint).equals(geometry))return false;
            for(var read:reads)if(!read.current(state,actor,origin,profile))return false;
            return true;
        }
        private static void area(Set<PedestrianGeometryRevision.Region> into,int x,int z,int radius) {
            for(int rx=(x-radius)>>4;rx<=(x+radius)>>4;rx++)for(int rz=(z-radius)>>4;rz<=(z+radius)>>4;rz++)
                into.add(new PedestrianGeometryRevision.Region(rx,rz));
        }
    }
    private final FrontierWorldState snapshot;
    private final ActorPreparationInputs actor;
    private final SurfaceAnchor origin;
    private final UnitNavigationProfile profile;
    private final List<Candidate<T>> candidates;
    private final ContactPolicy contacts;
    private final List<Attempt> attempts=new ArrayList<>();
    private int cursor;
    private Found<T> found;
    private boolean done,waiting;
    ResourceStorageRouteSearch(FrontierWorldState snapshot,SubjectId actor,List<Candidate<T>> candidates) {
        this(snapshot,actor,candidates,ContactPolicy.DISCOVER_APPROACH);
    }
    ResourceStorageRouteSearch(FrontierWorldState snapshot,SubjectId actor,List<Candidate<T>> candidates,ContactPolicy contacts) {
        this.snapshot=snapshot;this.actor=ActorPreparationInputs.capture(snapshot,actor);
        this.origin=this.actor.body().supportingSurface();this.profile=this.actor.profile();this.candidates=List.copyOf(candidates);
        this.contacts=Objects.requireNonNull(contacts);
    }
    /** False is CPU exhaustion. True includes an explicit external wait; that
     * wait leaves the cursor on this candidate and acquires no worker capacity. */
    boolean advance(int operations) {
        return advance(PreparationSliceBudget.bounded(operations));
    }
    boolean advance(PreparationSliceBudget budget) {
        if(done)return true;
        waiting=false;
        while(cursor<candidates.size()) {
            if(!budget.tryAcquire())return false;
            var candidate=candidates.get(cursor);
            var reads=new ArrayList<Lens>();
            var approach=contacts==ContactPolicy.RETAIN_DECLARED_STATION?Optional.of(candidate.endpoint())
                    :probe(candidate.endpoint(),reads,()->ResourceStorageNavigation.selectApproach(snapshot,actor.actorId(),origin,candidate.endpoint()));
            if(approach.isPresent()) {
                var endpoint=approach.orElseThrow();
                var route=probe(endpoint,reads,()->Optional.of(ResourceStorageNavigation.plannedPath(snapshot,actor.actorId(),origin,endpoint)));
                if(route.isPresent()) {
                    var path=route.orElseThrow();found=new Found<>(candidate.value(),endpoint,path.size()>1
                            ?Optional.of(new PedestrianRouteReceipt(path)):Optional.empty());
                    done=true;attempts.clear();return true;
                }
            }
            // The actual selected contact can have a different permission lens
            // from its preferred port. Retain each phase's explicit producer.
            var proof=Attempt.capture(snapshot,actor.actorId(),origin,profile,candidate.endpoint(),reads);
            if(attempts.size()==cursor)attempts.add(proof);else attempts.set(cursor,proof);
            if(waiting)return true;
            cursor++;
        }
        done=true;return true;
    }
    private <R> Optional<R> probe(ShipmentEndpoint endpoint,List<Lens> reads,java.util.function.Supplier<Optional<R>> calculation) {
        var observed=PedestrianRoutePlanning.observe(()->{
            try{return calculation.get();}
            catch(KnownPedestrianNavigation.RouteUnavailable pending) {
                if(pending.status()!=PedestrianRouteResult.Status.NO_PATH)waiting=true;
                return Optional.<R>empty();
            }
        });
        reads.add(new Lens(endpoint,observed.reads().completedReads()));
        return observed.result();
    }
    boolean waiting(){return waiting;}
    Optional<Found<T>> found(){return Optional.ofNullable(found);}
    private record Destination(ShipmentEndpoint endpoint,Optional<PedestrianRouteReceipt> route) { }
    private record Proof(FrontierBootstrap bootstrap,ActorPreparationInputs actor,SurfaceAnchor origin,UnitNavigationProfile profile,
            Optional<Destination> selected,List<Attempt> attempts) implements java.util.function.Predicate<FrontierWorldState> {
        @Override public boolean test(FrontierWorldState state) {
            if(state.bootstrap()!=bootstrap || !state.actorLocations().containsKey(actor.actorId())
                    || !actor.equals(ActorPreparationInputs.capture(state,actor.actorId())))return false;
            try {
                if(selected.isPresent()) {
                    var target=selected.orElseThrow();ShipmentEndpointComposition.validate(state,target.endpoint());
                    ResourceStorageNavigation.requireAcceptedDestination(state,actor.actorId(),origin,target.endpoint(),target.route());return true;
                }
                for(var attempt:attempts)if(!attempt.current(state,actor.actorId(),origin,profile))return false;
                return true;
            }catch(IllegalArgumentException stale){return false;}
        }
    }
    /** A completion/wait retains immutable facts, never this mutable cursor.
     * Its validation can overlap a later worker slice without changing meaning. */
    java.util.function.Predicate<FrontierWorldState> proof() {
        return new Proof(snapshot.bootstrap(),actor,origin,profile,found().map(value->new Destination(value.endpoint(),value.route())),List.copyOf(attempts));
    }
    boolean current(FrontierWorldState state){return proof().test(state);}
}

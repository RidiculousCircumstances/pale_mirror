package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.Node;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.Portal;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Directed search over shared sector areas; the resulting witness is refined by
 * the ordinary chunk/cell executor. No speculative edge becomes a route. */
final class PedestrianSectorSearch {
    record Vertex(PedestrianSectorCache.Key key,Node area) { }
    record Link(Vertex adjacent,Portal portal) { }
    record Open(Vertex vertex,int distance,long estimate) { }
    record Result(PedestrianRouteResult.Status status,List<Portal> itinerary,SurfaceAnchor target,
                  Set<BlockPosition> missing,String reason) { }
    record Unknown(PedestrianRegionFrontiers.Gap gap,boolean reverse,long cost) { }
    static final Comparator<Open> ORDER=Comparator.comparingLong(Open::estimate).thenComparingInt(Open::distance);
    private PedestrianRouteGeometry geometry;
    private final boolean prepareTerrain;
    private boolean needsTopology;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private int goalMinX=Integer.MAX_VALUE,goalMinZ=Integer.MAX_VALUE,goalMaxX=Integer.MIN_VALUE,goalMaxZ=Integer.MIN_VALUE;
    private final PedestrianRegionCache regions;
    private final Map<PedestrianSectorCache.Sector,PedestrianSectorCache.Image> images=new LinkedHashMap<>();
    private final Set<PedestrianRegion.Tile> preparedTiles=new HashSet<>();
    private long retainedBytes;
    private Iterator<PedestrianSectorCache.Image> seedImages;
    private long seedBytes;
    /** Restart only upper connectivity. Validate/transfer each retained image
     * inside ordinary worker grants; never reuse old component/goal labels. */
    PedestrianSectorSearch refresh(PedestrianRouteGeometry current) {
        dependencies.clear();
        var resumed = new PedestrianSectorSearch(current, start, targets, regions, dependencies);
        resumed.seedImages = images.values().iterator(); resumed.seedBytes = retainedBytes;
        return resumed;
    }
    private final Map<PedestrianRegion.Tile,Object> dependencies;
    private final Map<Vertex,Integer> forward=new HashMap<>();
    private Map<Vertex,Integer> reverse=new HashMap<>();
    private final Map<Vertex,Link> previous=new HashMap<>();
    private final PriorityQueue<Open> left=new PriorityQueue<>(ORDER);
    private PedestrianSectorGoals.Entry shared;
    private final List<Vertex> forwardOrder=new ArrayList<>();
    private long reverseGeneration=-1;private int scan=-1,scanLimit;
    private final Map<Vertex,List<SurfaceAnchor>> goals=new LinkedHashMap<>();
    private final Map<SurfaceAnchor,Node> contacts=new HashMap<>();
    private final List<Unknown> uncertainties=new ArrayList<>();
    private final Set<BlockPosition> missingTargets=new LinkedHashSet<>();
    private Node origin;private Vertex source,meeting;
    private int targetCursor,targetsFinished,readyCursor;
    private final BitSet finishedTargets=new BitSet();
    private boolean prepareTurn=true;
    private Open expanding;private boolean backwards;private List<Portal> exits;private int exit;
    private List<Portal> crossings;private List<Portal> route=new ArrayList<>();private int crossing;
    private Node joinFrom;private Join join;private SurfaceAnchor selectedTarget;
    private Result result;private long work;private int expanded;
    private Unknown lastUnknown;
    private Vertex rewind;
    private PedestrianSectorGoals.Witness frozenRight;
    private List<Portal> before,after,combined;
    private int unwindPhase,combineIndex;
    PedestrianSectorSearch(PedestrianRouteGeometry geometry,SurfaceAnchor start,List<SurfaceAnchor> targets,PedestrianRegionCache regions) {
        this(geometry,start,targets,regions,new LinkedHashMap<>());
    }
    /** The enclosing search owns this read journal. Record even negative reads
     * immediately, before any yield or failed preparation; never recopy its prefix. */
    PedestrianSectorSearch(PedestrianRouteGeometry geometry,SurfaceAnchor start,List<SurfaceAnchor> targets,
            PedestrianRegionCache regions,Map<PedestrianRegion.Tile,Object> dependencies) {
        this(geometry,start,targets,regions,dependencies,true);
    }
    static PedestrianSectorSearch prepared(PedestrianRouteGeometry geometry,SurfaceAnchor start,List<SurfaceAnchor> targets,PedestrianRegionCache regions) {
        return new PedestrianSectorSearch(geometry,start,targets,regions,new LinkedHashMap<>(),false);
    }
    private PedestrianSectorSearch(PedestrianRouteGeometry geometry,SurfaceAnchor start,List<SurfaceAnchor> targets,
            PedestrianRegionCache regions,Map<PedestrianRegion.Tile,Object> dependencies,boolean prepareTerrain) {
        this.prepareTerrain=prepareTerrain;
        this.dependencies=Objects.requireNonNull(dependencies);
        this.geometry=geometry;this.start=start;this.targets=List.copyOf(targets);this.regions=regions;
        for(var target:targets) {goalMinX=Math.min(goalMinX,target.x());goalMaxX=Math.max(goalMaxX,target.x());goalMinZ=Math.min(goalMinZ,target.z());goalMaxZ=Math.max(goalMaxZ,target.z());}
    }
    void rebase(PedestrianRouteGeometry current) {geometry=current;}
    boolean dependenciesMatch(PedestrianRouteGeometry current) {
        var revision=geometry.regionalRevision().orElseThrow();
        return new PedestrianRegionDependencies(geometry.bounds(),revision.scope(),revision.geometryScope(),dependencies).matches(current);
    }
    boolean needsTopology() {return needsTopology;}
    Map<PedestrianRegion.Tile,Object> dependencies() {return dependencies;}
    int sectors() {return images.size();}
    int preparedRegions() {return preparedTiles.size();} int expanded() {return expanded;}
    Result result() {return result;}
    long retainedBytes() {return retainedBytes + seedBytes;}
    long retainedMetadataBytes() {
        return 192L * ((long) forward.size() + reverse.size() + previous.size() + left.size()
                + forwardOrder.size() + goals.size() + contacts.size() + uncertainties.size() + missingTargets.size())
                + 64L * (dependencies.size() + preparedTiles.size() + images.size());
    }
    long work() {return work;}
    void notePreparedRegions(Collection<PedestrianRegion.Tile> tiles) {preparedTiles.addAll(tiles);}
    int areas() {return forward.size()+reverse.size();}
    int queued() {return left.size()+(shared==null?0:shared.queue.size());}
    private PedestrianSectorCache.Image image(PedestrianSectorCache.Sector sector,int budget,BooleanSupplier mayContinue,int[] spent) {
        var prior=images.get(sector);if(prior!=null)return prior;
        var lookup=prepareTerrain?regions.sectors.lookup(geometry,sector,budget,mayContinue):regions.sectors.prepared(geometry,sector,budget,mayContinue);
        spent[0]+=lookup.work();needsTopology|=lookup.needsTopology();
        if(lookup.limited()) {finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"SECTOR_PREPARATION_LIMIT",Set.of());return null;}
        if(lookup.image()!=null)retain(lookup.image());
        return lookup.image();
    }
    /** Passive bounded snapshot of held area graphs, on the calculation lane.
     * Missing arcs mean unprepared/truncated evidence, never a negative route proof. */
    Map<String,Object> inspectConnectivity() {
        var result=new LinkedHashMap<String,Object>();
        result.put("sectors",images.size());result.put("preparedTiles",preparedTiles.size());
        result.put("expanded",expanded);result.put("forwardAreas",forward.size());
        result.put("forwardQueued",left.size());result.put("forwardUnknown",uncertainties.size());
        result.put("forwardLowerBound",left.isEmpty()?-1:left.peek().estimate());
        result.put("source",source==null?"":label(source));
        result.put("goals",goals.keySet().stream().limit(32).map(PedestrianSectorSearch::label).toList());
        var graph=new org.jgrapht.graph.DefaultDirectedGraph<String,org.jgrapht.graph.DefaultEdge>(org.jgrapht.graph.DefaultEdge.class);
        int[] inspected={0};boolean[] truncated={false};
        areas: for(var image:images.values()) for(var entry:image.exits.entrySet()) {
            var from=label(new Vertex(image.key,entry.getKey()));
            if(graph.vertexSet().size()>=8192&&!graph.containsVertex(from)) {truncated[0]=true;break areas;}
            graph.addVertex(from);
            for(var portal:entry.getValue()) {
                if(++inspected[0]>65536 || graph.edgeSet().size()>=32768) {truncated[0]=true;break areas;}
                var tail=images.get(PedestrianSectorCache.Sector.at(portal.to().tile()));
                if(tail==null)continue;var area=tail.area(portal.to());if(area==null)continue;
                var to=label(new Vertex(tail.key,area));
                if(!graph.containsVertex(to)&&graph.vertexSet().size()>=8192) {truncated[0]=true;continue;}
                graph.addVertex(to);if(!from.equals(to))graph.addEdge(from,to);
            }
        }
        if(source!=null)graph.addVertex(label(source));
        boolean connects=source!=null&&goals.keySet().stream().map(PedestrianSectorSearch::label)
                .filter(graph::containsVertex).anyMatch(goal->org.jgrapht.alg.shortestpath.BFSShortestPath.findPathBetween(graph,label(source),goal)!=null);
        result.put("knownGraphHasPath",connects);result.put("graphTruncated",truncated[0]);
        result.put("omittedArcs",Math.max(0,graph.edgeSet().size()-256));
        result.put("knownArcs",graph.edgeSet().stream().limit(256).map(edge->List.of(graph.getEdgeSource(edge),graph.getEdgeTarget(edge))).toList());
        boolean acquired=shared!=null&&shared.lease.tryAcquire();
        result.put("sharedBusy",shared!=null&&!acquired);
        if(acquired)try {
            result.put("reverseAreas",shared.distances.size());result.put("reverseUnknown",shared.unknown.size());
            result.put("reverseLowerBound",shared.lowerBound());result.put("reverseCapacityLimited",shared.capacityLimited);
            result.put("reverseComplete",shared.complete());
            var unknown=bestUnknown();result.put("bestUnknownCost",unknown.map(Unknown::cost).orElse(-1L));
            result.put("bestUnknownPoint",unknown.map(value->value.gap().candidate()).stream().toList());
        } finally {shared.lease.release();}
        return Map.copyOf(result);
    }
    private static String label(Vertex vertex) {
        var area=vertex.area();return vertex.key().sector().x()+","+vertex.key().sector().z()+"/"+area.tile().x()+","+area.tile().z()+":"+area.component();
    }
    private Node contact(SurfaceAnchor point,int budget,BooleanSupplier mayContinue,int[] spent) {
        var prior=contacts.get(point);if(prior!=null)return prior;
        var tile=PedestrianRegion.Tile.at(point);
        PedestrianRegionCache.Lookup lookup;
        if(prepareTerrain)lookup=regions.topology(geometry,tile,budget,mayContinue);
        else {
            var ready=regions.completed(geometry,tile);
            if(ready==null || !ready.compiled()) {needsTopology=true;spent[0]++;return null;}
            lookup=new PedestrianRegionCache.Lookup(ready,1,false);
        }
        spent[0]+=lookup.work();
        dependencies.put(tile,geometry.regionalRevision().orElseThrow().at(tile.x(),tile.z()));
        if(lookup.limited()) {finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"SECTOR_ENDPOINT_LIMIT",Set.of());return null;}
        if(lookup.region()==null)return null;
        int component=lookup.region().component(point);
        if(component<0) {
            if(!geometry.knowsSupport(point)||!geometry.clearanceKnown(point)) {
                missingTargets.addAll(geometry.missingGeometry(point));missingTargets.add(point.support());
            }
            return new Node(tile,-1);
        }
        var node=new Node(tile,component);contacts.put(point,node);return node;
    }
    private Vertex vertex(Node node,PedestrianSectorCache.Image image) {
        var area=image.area(node);
        if(area==null) {finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"SECTOR_COMPONENT_IMAGE_CHANGED",Set.of());return null;}
        return new Vertex(image.key,area);
    }
    private long goalDistance(PedestrianSectorCache.Sector at) {
        if(goalMinX>goalMaxX)return 0;
        long side=PedestrianSectorCache.SIDE*PedestrianRegion.SIDE;
        return Math.max(0L,Math.max((long)goalMinX-(at.x()+1)*side+1,at.x()*side-goalMaxX))
                +Math.max(0L,Math.max((long)goalMinZ-(at.z()+1)*side+1,at.z()*side-goalMaxZ));
    }
    private long heuristic(Vertex vertex) {return goalDistance(vertex.key().sector());}
    int advance(int budget,BooleanSupplier mayContinue) {
        int spent=0;needsTopology=false;
        PedestrianSectorGoals.Entry locked=null;
        try {
        while(spent<budget && result==null && !needsTopology && mayContinue.getAsBoolean()) {
            if(seedImages!=null) {
                spent++;
                if(seedImages.hasNext()) {
                    var image=seedImages.next();seedImages.remove();seedBytes-=image.weight();
                    if(PedestrianSectorCache.matches(image.key,geometry))retain(image);
                } else {seedImages=null;seedBytes=0;}
                continue;
            }
            if(shared!=null && locked==null) {
                if(!shared.lease.tryAcquire()) {
                    if(!prepareTerrain) {needsTopology=true;spent++;break;}
                    throw shared.lease.pending();
                }
                locked=shared;
                if(!shared.matches(geometry)) {
                    locked.lease.release();locked=null;shared=null;meeting=null;scan=-1;reverseGeneration=-1;
                } else {
                    reverse=shared.distances;
                    for(var image:shared.images.values())retain(image);
                    spent+=shared.focus(source.key().sector(),budget-spent);
                    if(spent>=budget || !mayContinue.getAsBoolean())break;
                }
            }
            if(source==null) {
                if(!geometry.bounds().contains(start.support())) {finish(PedestrianRouteResult.Status.NO_PATH,"ENDPOINT_OUTSIDE_KNOWN_WORLD",Set.of());break;}
                int[] used={0};var node=contact(start,budget-spent,mayContinue,used);spent+=used[0];
                if(node==null)break;
                if(node.component()<0) {finish(missingTargets.isEmpty()?PedestrianRouteResult.Status.NO_PATH:PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,"SECTOR_START_NOT_AVAILABLE",missingTargets);break;}
                origin=node;if(spent>=budget)break;
                used[0]=0;var image=image(PedestrianSectorCache.Sector.at(node.tile()),budget-spent,mayContinue,used);spent+=used[0];
                if(image==null)break;
                source=vertex(node,image);if(result!=null)break;
                forward.put(source,0);forwardOrder.add(source);left.add(new Open(source,0,0));continue;
            }
            if(meeting!=null) {
                spent+=reconstruct(budget-spent,mayContinue);continue;
            }
            // Inspect the already prepared tail before acquiring a cold goal.
            // A ready alternative must not wait for an earlier expensive image.
            if(readyCursor<targets.size()) {
                int index=readyCursor++;spent++;var target=targets.get(index);
                var sector=PedestrianSectorCache.Sector.at(PedestrianRegion.Tile.at(target));
                var ready=images.get(sector);if(ready==null)ready=regions.sectors.peek(geometry,sector);
                if(ready==null)continue;
                var graph=regions.completed(geometry,PedestrianRegion.Tile.at(target));
                var node=graph!=null&&graph.component(target)>=0?new Node(graph.tile,graph.component(target)):ready.planeContact(target);
                if(node==null)continue;
                retain(ready);var goal=vertex(node,ready);if(result!=null)break;
                goals.computeIfAbsent(goal,ignored->new ArrayList<>()).add(target);
                contacts.put(target,node);finishedTargets.set(index);targetsFinished++;
                if(goal.equals(source))meeting=source;
                continue;
            }
            if((prepareTurn || goals.isEmpty()) && targetsFinished<targets.size()) {
                prepareTurn=false;
                int index=finishedTargets.nextClearBit(targetCursor);
                if(index>=targets.size())index=finishedTargets.nextClearBit(0);
                targetCursor=(index+1)%targets.size();spent++;var target=targets.get(index);
                if(!geometry.bounds().contains(target.support())) {finishedTargets.set(index);targetsFinished++;continue;}
                int quantum=Math.min(256,budget-spent);if(quantum<1)continue;
                int[] used={0};var node=contact(target,quantum,mayContinue,used);spent+=used[0];quantum-=used[0];
                if(node==null)continue;
                if(node.component()<0) {finishedTargets.set(index);targetsFinished++;continue;}
                if(quantum<1)continue;
                used[0]=0;var image=image(PedestrianSectorCache.Sector.at(node.tile()),quantum,mayContinue,used);spent+=used[0];
                if(image==null)continue;
                var goal=vertex(node,image);if(result!=null)break;
                boolean added=!goals.containsKey(goal);
                goals.computeIfAbsent(goal,ignored->new ArrayList<>()).add(target);finishedTargets.set(index);targetsFinished++;
                if(added && shared!=null) {
                    if(locked!=null) {locked.lease.release();locked=null;}
                    shared=null;reverseGeneration=-1;scan=-1;
                }
                if(goal.equals(source))meeting=source;
                continue;
            }
            if(shared==null) {
                if(goals.isEmpty()) {exhausted(true);continue;}
                shared=regions.sectors.goals.acquire(geometry,goals,images);continue;
            }
            if(expanding==null) {
                if(scan>=0 || reverseGeneration!=shared.generation) {
                    if(scan<0) {scan=0;scanLimit=forwardOrder.size();reverseGeneration=shared.generation;}
                    if(scan<scanLimit) {spent++;var node=forwardOrder.get(scan++);if(reverse.containsKey(node))meeting=node;continue;}
                    scan=-1;
                }
                spent++;clean(left,forward);
                if(left.isEmpty()) {if(targetsFinished<targets.size())prepareTurn=true;else exhausted(false);continue;}
                if(shared.complete()) {if(targetsFinished<targets.size())prepareTurn=true;else exhausted(true);continue;}
                var unknown=bestUnknown();
                // A capacity-stopped reverse field cannot advance its lower
                // bound. Keeping that frozen value in this comparison would
                // veto a reachable knowledge gap while the forward search
                // floods more expensive known areas indefinitely.
                long activeBound=shared.capacityLimited?left.peek().estimate():Math.min(left.peek().estimate(),shared.lowerBound());
                if(targetsFinished==targets.size()&&unknown.isPresent()&&unknown.orElseThrow().cost()<activeBound) {await(unknown.orElseThrow());continue;}
                if(!shared.capacityLimited && shared.lowerBound()<=left.peek().estimate()) {
                    spent+=shared.advance(budget-spent,mayContinue,this::image);
                    if(result!=null)break;
                    continue;
                }
                backwards=false;expanding=left.remove();
                var image=images.get(expanding.vertex().key().sector());
                exits=image.exits.getOrDefault(expanding.vertex().area(),List.of());exit=0;
                for(var gap:image.gaps(expanding.vertex().area(),false))uncertainties.add(new Unknown(gap,false,expanding.distance()+unknownDistance(gap,false)));
                continue;
            }
            if(exit==exits.size()) {spent++;expanded++;expanding=null;exits=null;continue;}
            var portal=exits.get(exit);var node=backwards?portal.from():portal.to();
            int[] used={0};var image=image(PedestrianSectorCache.Sector.at(node.tile()),budget-spent,mayContinue,used);spent+=used[0];
            if(image==null)break;
            if(spent>=budget)break;
            spent++;exit++;var neighbour=vertex(node,image);if(result!=null)break;
            var own=forward;var entering=previous.get(expanding.vertex());
            var anchor=entering==null?start:entering.portal().entrance();
            int distance=Math.toIntExact(expanding.distance()+1L+anchor.manhattanDistance(portal.exit()));
            if(own.getOrDefault(neighbour,Integer.MAX_VALUE)>distance) {
                if(!own.containsKey(neighbour))forwardOrder.add(neighbour);
                own.put(neighbour,distance);
                previous.put(neighbour,new Link(expanding.vertex(),portal));
                left.add(new Open(neighbour,distance,distance+heuristic(neighbour)));
            }
            if((backwards?forward:reverse).containsKey(neighbour))meeting=neighbour;
        }
        return spent;
        } catch(io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease.Pending pending) {
            spent+=pending.takeWork(); throw pending;
        } finally {
            if(result==null && meeting==null) {
                if(shared==null || shared==locked)lastUnknown=bestUnknown().orElse(null);
            }
            work+=spent;if(targetsFinished<targets.size())prepareTurn=true;if(locked!=null)locked.lease.release();
        }
    }
    Optional<BlockPosition> surveyAhead() {
        if(result!=null || lastUnknown==null)return Optional.empty();
        return lastUnknown.gap().missing(geometry,lastUnknown.reverse()).stream().min(Comparator.comparingLong(start.support()::manhattanDistance));
    }
    private Optional<Unknown> bestUnknown() {
        Unknown best=null;long cost=Long.MAX_VALUE;
        for(var candidate:uncertainties)if(candidate.cost()<cost) {best=candidate;cost=candidate.cost();}
        if(shared!=null)for(var candidate:shared.unknown) {
            long value=candidate.cost()+unknownDistance(candidate.gap(),true);
            if(value<cost) {best=candidate;cost=value;}
        }
        return best==null?Optional.empty():Optional.of(best.cost()==cost?best:new Unknown(best.gap(),best.reverse(),cost));
    }
    private void retain(PedestrianSectorCache.Image image) {
        if(images.putIfAbsent(image.key.sector(),image)==null) {
            dependencies.putAll(image.dependencies());preparedTiles.addAll(image.preparedRegions);retainedBytes+=image.weight();
            if(dependencies.size()>PedestrianGeometryRevision.MAX_REGIONS)finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"SECTOR_DEPENDENCY_LIMIT",Set.of());
        }
    }
    private long unknownDistance(PedestrianRegionFrontiers.Gap gap,boolean reverse) {
        var sector=PedestrianSectorCache.Sector.at(PedestrianRegion.Tile.at(gap.candidate()));
        if(reverse)return start.manhattanDistance(gap.candidate());
        return goalDistance(sector);
    }
    private static void clean(PriorityQueue<Open> queue,Map<Vertex,Integer> distances) {
        while(!queue.isEmpty() && distances.getOrDefault(queue.peek().vertex(),-1)!=queue.peek().distance())queue.remove();
    }
    private void await(Unknown unknown) {
        var missing=unknown.gap().missing(geometry,unknown.reverse());
        if(missing.isEmpty())finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"SECTOR_FRONTIER_EVIDENCE_CHANGED",Set.of());
        else finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,"SECTOR_REACHABLE_TRANSITION_NEEDS_GEOMETRY",missing);
    }
    private void exhausted(boolean backwards) {
        var gap=(backwards && shared!=null ? shared.unknown:uncertainties).stream().filter(value->value.reverse()==backwards).min(Comparator.comparingLong(Unknown::cost));
        if(gap.isPresent())await(gap.orElseThrow());
        else if(!missingTargets.isEmpty())finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,"SECTOR_TARGET_NEEDS_GEOMETRY",missingTargets);
        else {
            var members=new HashSet<PedestrianReachability.Node>();
            for(var vertex:(backwards?reverse:forward).keySet()) {
                var image=images.get(vertex.key().sector());
                image.areas.forEach((node,area)-> {if(area.equals(vertex.area()))members.add(new PedestrianReachability.Node(node.tile(),node.component()));});
            }
            var revision=geometry.regionalRevision().orElseThrow();
            regions.reachability.remember(members,backwards,new PedestrianRegionDependencies(geometry.bounds(),revision.scope(),revision.geometryScope(),dependencies));
            finish(PedestrianRouteResult.Status.NO_PATH,backwards?"CLOSED_REVERSE_SECTOR_AREAS":"CLOSED_FORWARD_SECTOR_AREAS",Set.of());
        }
    }
    private void finish(PedestrianRouteResult.Status status,String reason,Set<BlockPosition> missing) {
        result=new Result(status,List.of(),selectedTarget,Set.copyOf(missing),reason);
    }
    private int reconstruct(int budget,BooleanSupplier mayContinue) {
        int spent=0;
        if(crossings==null) {
            if(before==null) {
                before=new ArrayList<>();after=new ArrayList<>();combined=new ArrayList<>();rewind=meeting;
                frozenRight=shared==null?new PedestrianSectorGoals.Witness(meeting,null,null,goals.get(meeting).getFirst()):shared.witnesses.get(meeting);
                // The immutable witness can be joined over many later grants
                // without holding or copying a live shared calculation.
                shared=null;
            }
            while(spent<budget && unwindPhase<4 && mayContinue.getAsBoolean()) {
                spent++;
                if(unwindPhase==0) {
                    var link=previous.get(rewind);
                    if(link==null)unwindPhase++;else {before.add(link.portal());rewind=link.adjacent();}
                } else if(unwindPhase==1) {
                    if(frozenRight.portal()!=null) {after.add(frozenRight.portal());frozenRight=frozenRight.tail();}
                    else {
                        var candidates=goals.get(frozenRight.vertex());
                        if(candidates==null)throw new IllegalStateException("sector witness lost its declared goal");
                        selectedTarget=frozenRight.anchor();
                        unwindPhase++;combineIndex=before.size()-1;
                    }
                } else if(unwindPhase==2) {
                    if(combineIndex>=0)combined.add(before.get(combineIndex--));else {unwindPhase++;combineIndex=0;}
                } else {
                    if(combineIndex<after.size())combined.add(after.get(combineIndex++));else unwindPhase++;
                }
            }
            if(unwindPhase<4)return spent;
            crossings=List.copyOf(combined);joinFrom=origin;
        }
        while(spent<budget && result==null && mayContinue.getAsBoolean()) {
            var destination=crossing<crossings.size()?crossings.get(crossing).from():contacts.get(selectedTarget);
            var image=images.get(PedestrianSectorCache.Sector.at(joinFrom.tile()));
            if(join==null)join=new Join(image,joinFrom,destination);
            spent+=join.advance(budget-spent,mayContinue);
            if(join.result==null)break;
            route.addAll(join.result);join=null;
            if(crossing==crossings.size()) {
                result=new Result(PedestrianRouteResult.Status.FOUND,List.copyOf(route),selectedTarget,Set.of(),"SECTOR_PORTAL_WITNESS");break;
            }
            var portal=crossings.get(crossing++);route.add(portal);joinFrom=portal.to();
        }
        return spent;
    }
    private static final class Join {
        final PedestrianSectorCache.Image image;final Node from,to,area;
        final ArrayDeque<Node> queue=new ArrayDeque<>();final Map<Node,Portal> next=new HashMap<>();
        Node expanding,unwinding;Iterator<Portal> edges;List<Portal> result;
        final List<Portal> path=new ArrayList<>();
        Join(PedestrianSectorCache.Image image,Node from,Node to) {
            this.image=image;this.from=from;this.to=to;area=image.area(from);
            if(!Objects.equals(area,image.area(to)))throw new IllegalStateException("sector witness tried to join different mutual areas");
            queue.add(to);next.put(to,null);
        }
        int advance(int budget,BooleanSupplier mayContinue) {
            int work=0;
            while(work<budget && result==null && mayContinue.getAsBoolean()) {
                work++;
                if(unwinding!=null) {
                    if(unwinding.equals(to))result=List.copyOf(path);
                    else {var edge=next.get(unwinding);path.add(edge);unwinding=edge.to();}
                    continue;
                }
                if(next.containsKey(from)) {unwinding=from;continue;}
                if(edges!=null) {
                    if(edges.hasNext()) {var portal=edges.next();if(area.equals(image.area(portal.from()))&&!next.containsKey(portal.from())) {next.put(portal.from(),portal);queue.addLast(portal.from());}}
                    else edges=null;
                } else {
                    if(queue.isEmpty())throw new IllegalStateException("mutual sector area lost its directed witness");
                    expanding=queue.removeFirst();edges=image.edges(expanding,true).iterator();
                }
            }
            return work;
        }
    }
}

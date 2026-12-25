package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.jgrapht.alg.util.UnionFind;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.Node;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.Portal;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Shared, reconstructible upper connectivity. Images contain component witnesses,
 * never cells, a captured world, task state or permission to execute movement. */
final class PedestrianSectorCache {
    static final int SIDE = 4;
    private static final int MAX_BUILDERS = 8, MAX_COMPONENTS = 16_384, MAX_PORTALS = 65_536;
    private static final int MAX_BYTES = 32 << 20, MAX_RECENT_IMAGES = 4096;
    record Sector(int x, int z) implements Comparable<Sector> {
        static Sector at(PedestrianRegion.Tile tile) { return new Sector(Math.floorDiv(tile.x(), SIDE), Math.floorDiv(tile.z(), SIDE)); }
        boolean contains(PedestrianRegion.Tile tile) { return equals(at(tile)); }
        public int compareTo(Sector other) { int c = Integer.compare(x, other.x); return c != 0 ? c : Integer.compare(z, other.z); }
    }
    record Key(Object scope, Object baseline, WorldBounds bounds, Sector sector, List<Object> facts) { }
    record Lookup(Image image, int work, boolean limited, boolean needsTopology) { }
    private record Pair(Node from, Node to) { }
    static final class Image {
        final Key key;
        final Map<Node, Node> areas;
        final Map<Node, List<Portal>> outgoing, incoming;
        final Map<Node, List<PedestrianRegionFrontiers.Gap>> unknownOut, unknownIn;
        final List<Node> representatives;
        final Map<Node,List<Portal>> exits, entrances;
        final int portals;
        final Set<PedestrianRegion.Tile> preparedRegions;
        final Map<PedestrianRegion.Tile,Integer> planes;
        Image(Key key, Map<Node, Node> areas, Map<Node, List<Portal>> outgoing, Map<Node, List<Portal>> incoming,
                Map<Node, List<PedestrianRegionFrontiers.Gap>> unknownOut, Map<Node, List<PedestrianRegionFrontiers.Gap>> unknownIn, int portals, Set<PedestrianRegion.Tile> preparedRegions, Map<PedestrianRegion.Tile,Integer> planes) {
            this.key = key; this.planes=Map.copyOf(planes); this.preparedRegions=Set.copyOf(preparedRegions); this.areas = java.util.Collections.unmodifiableMap(new HashMap<>(areas)); this.outgoing = freeze(outgoing); this.incoming = freeze(incoming);
            this.unknownOut = freeze(unknownOut); this.unknownIn = freeze(unknownIn); this.portals = portals;
            representatives = areas.values().stream().distinct().sorted().toList();
            exits=upperEdges(this.outgoing,false);entrances=upperEdges(this.incoming,true);
        }
        private Map<Node,List<Portal>> upperEdges(Map<Node,List<Portal>> source,boolean reverse) {
            var result=new HashMap<Node,List<Portal>>();
            source.forEach((node,links)-> {
                var area=areas.get(node);if(area==null)return;
                for(var portal:links)if(!area.equals(areas.get(reverse?portal.from():portal.to())))
                    result.computeIfAbsent(area,ignored->new ArrayList<>()).add(portal);
            });
            return freeze(result);
        }
        private static <K,V> Map<K,List<V>> freeze(Map<K,List<V>> source) {
            // Edge lists are derived by visiting these maps. A salted immutable map would pick
            // a different equal-length witness in every process.
            var result = new HashMap<K,List<V>>(); source.forEach((k,v) -> result.put(k,List.copyOf(v))); return java.util.Collections.unmodifiableMap(result);
        }
        Node planeContact(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor point) {
            var tile=PedestrianRegion.Tile.at(point);var y=planes.get(tile);return y!=null&&y==point.y()?new Node(tile,0):null;
        }
        Node area(Node member) { return areas.get(member); }
        List<Portal> edges(Node member, boolean reverse) { return (reverse ? incoming : outgoing).getOrDefault(member, List.of()); }
        List<PedestrianRegionFrontiers.Gap> gaps(Node area, boolean reverse) {
            return (reverse ? unknownIn : unknownOut).getOrDefault(area, List.of());
        }
        int weight() { return 512 + 32 * key.facts().size() + 112 * areas.size() + 192 * portals
                + 128 * (unknownOut.values().stream().mapToInt(List::size).sum() + unknownIn.values().stream().mapToInt(List::size).sum()); }
        Map<PedestrianRegion.Tile,Object> dependencies() {
            var result = new LinkedHashMap<PedestrianRegion.Tile,Object>(); int i = 0;
            for (int x = -1; x <= SIDE; x++) for (int z = -1; z <= SIDE; z++)
                result.put(new PedestrianRegion.Tile(key.sector().x()*SIDE+x,key.sector().z()*SIDE+z),key.facts().get(i++));
            return result;
        }
    }
    final PedestrianSectorGoals goals=new PedestrianSectorGoals();
    private final PedestrianRegionCache regions;
    private record Slot(Object scope,Object baseline,WorldBounds bounds,Sector sector) {
        Slot(Key key) {this(key.scope(),key.baseline(),key.bounds(),key.sector());}
    }
    private final java.util.concurrent.atomic.LongAdder evictions=new java.util.concurrent.atomic.LongAdder();
    private final Cache<Key,Image> ready;
    // Exact weak directory reuses images still owned by active searches/fields
    // after strong-cache pressure, without increasing strong graph retention.
    private final Cache<Key,Image> liveImages=CacheBuilder.newBuilder().maximumSize(MAX_RECENT_IMAGES).weakValues().build();
    // Bounded approximate miss classification only; retain no retired fact payload.
    private final Cache<Slot,Integer> lastKeys=CacheBuilder.newBuilder().maximumSize(MAX_RECENT_IMAGES).build();
    private final LinkedHashMap<Key,Entry> building = new LinkedHashMap<>();
    private final int maximumBytes;
    private long hits, builds, work, busy, limited, weakHits, changedVersions, repeatedBuilds, firstBuilds, unavailableDiscards;
    private volatile long publications;
    long publications() { return publications; }
    PedestrianSectorCache(PedestrianRegionCache regions) {this(regions,MAX_BYTES);}
    PedestrianSectorCache(PedestrianRegionCache regions,int maximumBytes) {
        if(maximumBytes<1)throw new IllegalArgumentException("positive sector image allowance required");
        this.regions=regions;this.maximumBytes=maximumBytes;
        ready=CacheBuilder.newBuilder().maximumWeight(maximumBytes)
                .weigher((Key key,Image image)->Math.max(8192,image.weight()))
                .removalListener((com.google.common.cache.RemovalNotification<Key,Image> removal)-> {
                    if(removal.getCause()==com.google.common.cache.RemovalCause.SIZE)evictions.increment();
                }).build();
    }
    static Key key(PedestrianRouteGeometry geometry, Sector sector) {
        var revision = geometry.regionalRevision().orElseThrow(); var facts = new ArrayList<Object>((SIDE+2)*(SIDE+2));
        for (int x = -1; x <= SIDE; x++) for (int z = -1; z <= SIDE; z++)
            facts.add(revision.at(sector.x()*SIDE+x,sector.z()*SIDE+z));
        return new Key(revision.geometryScope(),revision.baseline(),geometry.bounds(),sector,List.copyOf(facts));
    }
    static boolean matches(Key key,PedestrianRouteGeometry geometry) {
        var revision=geometry.regionalRevision().orElseThrow();
        if(!key.scope().equals(revision.geometryScope()) || key.baseline()!=revision.baseline() || !key.bounds().equals(geometry.bounds()))return false;
        int i=0;
        for(int x=-1;x<=SIDE;x++)for(int z=-1;z<=SIDE;z++)
            if(!key.facts().get(i++).equals(revision.at(key.sector().x()*SIDE+x,key.sector().z()*SIDE+z)))return false;
        return true;
    }
    Lookup lookup(PedestrianRouteGeometry geometry, Sector sector, int budget, BooleanSupplier mayContinue) {
        return lookup(geometry, sector, budget, mayContinue, true);
    }
    /** Compile an optional upper image from existing regional proofs only.
     * Missing topology is an accelerator miss, never a terrain request. */
    Lookup prepared(PedestrianRouteGeometry geometry, Sector sector, int budget, BooleanSupplier mayContinue) {
        return lookup(geometry, sector, budget, mayContinue, false);
    }
    private Lookup lookup(PedestrianRouteGeometry geometry, Sector sector, int budget, BooleanSupplier mayContinue, boolean prepareTerrain) {
        if (budget < 1) return new Lookup(null,0,false,false);
        var key = key(geometry,sector); Entry entry; Key producer; boolean helping;
        synchronized(this) {
            var image = ready.getIfPresent(key);
            if(image != null) { hits++; return new Lookup(image,1,false,false); }
            image=liveImages.getIfPresent(key);
            if(image!=null) {weakHits++;ready.put(key,image);return new Lookup(image,1,false,false);}
            entry = building.get(key); producer = key; helping = false;
            if(entry == null) {
                if(building.size() >= MAX_BUILDERS) {
                    if(!prepareTerrain)return new Lookup(null,1,false,true);
                    var first = building.firstEntry(); producer = first.getKey(); entry = first.getValue(); helping = true;
                }
                else {
                    var previous=lastKeys.getIfPresent(new Slot(key));
                    if(previous==null)firstBuilds++;else if(previous==key.hashCode())repeatedBuilds++;else changedVersions++;
                    lastKeys.put(new Slot(key),key.hashCode());
                    entry = new Entry(new Build(key,geometry)); building.put(key,entry); builds++;
                }
            }
        }
        Lookup result;
        try { result = entry.advance(budget,mayContinue,prepareTerrain); }
        catch(SharedPreparationLease.Pending pending) { synchronized(this) {work+=pending.reportedWork();} throw pending; }
        synchronized(this) {
            work += result.work();
            // A cache-only miss has no producer that will fill its prerequisites.
            // Do not let it occupy one of the bounded shared builder slots forever.
            if(result.needsTopology() && entry.lease.tryAcquire()) {
                try {
                    if(entry.build!=null && entry.build.needsTopology && building.remove(producer,entry)) {
                        entry.abandoned=true;unavailableDiscards++;
                    }
                } finally {entry.lease.release();}
            }
            if((result.image()!=null || result.limited()) && building.remove(producer,entry)) {
                if(result.image()!=null) {liveImages.put(producer,result.image());ready.put(producer,result.image());publications++;} else limited++;
            }
        }
        return helping ? new Lookup(null,result.work(),false,result.needsTopology()) : result;
    }
    Image peek(PedestrianRouteGeometry geometry,Sector sector) {
        var key=key(geometry,sector);var image=ready.getIfPresent(key);return image!=null?image:liveImages.getIfPresent(key);
    }
    boolean completed(PedestrianRouteGeometry geometry,PedestrianRegion.Tile tile) {return peek(geometry,Sector.at(tile))!=null;}
    private final class Entry {
        final SharedPreparationLease lease = new SharedPreparationLease();
        Build build; Image image; boolean limited, abandoned;
        Entry(Build build) { this.build = build; }
        Lookup advance(int budget,BooleanSupplier mayContinue,boolean prepareTerrain) {
            if(!lease.tryAcquire()) {
                synchronized(PedestrianSectorCache.this) { busy++; }
                if(!prepareTerrain)return new Lookup(null,1,false,true);
                throw lease.pending();
            }
            try {
                if(abandoned)return new Lookup(null,1,false,true);
                if(image!=null || limited) return new Lookup(image,1,limited,false);
                int spent=build.advance(budget,mayContinue,prepareTerrain); image=build.result; limited=build.limited;
                boolean missing=build.needsTopology;
                if(image!=null || limited) build=null;
                return new Lookup(image,spent,limited,missing);
            } finally { lease.release(); }
        }
    }
    private final class Build {
        final Key key; final PedestrianRouteGeometry geometry;
        final List<PedestrianRegion.Tile> tiles = new ArrayList<>();
        final Map<PedestrianRegion.Tile,PedestrianRegion> graphs = new HashMap<>();
        final Map<PedestrianRegion.Tile,Integer> planes=new HashMap<>();
        final Map<PedestrianRegion.Tile,Integer> masks = new HashMap<>();
        final List<Node> nodes = new ArrayList<>();
        final Map<Node,List<Portal>> outgoing = new HashMap<>(), incoming = new HashMap<>();
        final Map<Node,List<PedestrianRegionFrontiers.Gap>> unknownOut = new HashMap<>(), unknownIn = new HashMap<>();
        final Map<Pair,Portal> representatives = new LinkedHashMap<>();

        int phase,tileIndex,component,direction,edge,frontierDirection,portals;
        UnionFind<Node> groups; Iterator<Node> membership; Iterator<Portal> joining;
        final Map<Node,Node> leaders=new HashMap<>();
        final Map<Node,Node> areas = new HashMap<>();
        Map<Node,List<PedestrianRegionFrontiers.Gap>> areaUnknownOut = new HashMap<>(), areaUnknownIn = new HashMap<>();
        PedestrianRegionFrontiers.Cursor frontier;
        PedestrianRegionFrontiers.Result boundaryProof;
        boolean boundaryFallback;
        Image result; boolean limited, needsTopology, prepareTerrain;
        Build(Key key,PedestrianRouteGeometry geometry) {
            this.key=key;this.geometry=geometry;
            for(int x=0;x<SIDE;x++)for(int z=0;z<SIDE;z++) {
                var tile=new PedestrianRegion.Tile(key.sector().x()*SIDE+x,key.sector().z()*SIDE+z);
                if(intersects(tile))tiles.add(tile);
            }
        }
        boolean intersects(PedestrianRegion.Tile tile) {
            var b=geometry.bounds();long x=(long)tile.x()*16,z=(long)tile.z()*16;
            return x<b.maxXExclusive() && x+16>b.minX() && z<b.maxZExclusive() && z+16>b.minZ();
        }
        PedestrianRegion graph(PedestrianRegion.Tile tile,int budget,BooleanSupplier mayContinue,int[] spent) {
            var graph=graphs.get(tile);if(graph!=null)return graph;
            if (!prepareTerrain) {
                spent[0]++;
                graph=regions.completed(geometry,tile);
                if(graph==null || !graph.compiled()) {needsTopology=true;return null;}
                graphs.put(tile,graph);if(graph.certifiedPlane())planes.put(tile,graph.surface(0).y());return graph;
            }
            var next=regions.topology(geometry,tile,budget,mayContinue);spent[0]+=next.work();limited|=next.limited();
            if(next.region()!=null) {graphs.put(tile,next.region());if(next.region().certifiedPlane())planes.put(tile,next.region().surface(0).y());}return next.region();
        }
        void add(Portal portal) {
            var pair=new Pair(portal.from(),portal.to());var prior=representatives.get(pair);
            if(prior!=null) {if(midpoint(portal)<midpoint(prior))representatives.put(pair,portal);return;}
            if(++portals>MAX_PORTALS) {limited=true;return;}
            representatives.put(pair,portal);
        }
        private void nextBoundaryDirection() {
            direction++;component=edge=0;boundaryProof=null;frontier=null;boundaryFallback=false;
        }
        int midpoint(Portal portal) {
            return Math.abs(Math.floorMod(portal.exit().x(),16)*2-15)+Math.abs(Math.floorMod(portal.exit().z(),16)*2-15);
        }
        int advance(int budget,BooleanSupplier mayContinue,boolean prepareTerrain) {
            this.prepareTerrain=prepareTerrain;needsTopology=false;
            int spent=0;
            try {
            while(spent<budget && result==null && !limited && mayContinue.getAsBoolean()) {
                if(phase<=2 && tileIndex==tiles.size()) {phase++;tileIndex=component=direction=edge=frontierDirection=0;continue;}
                if(phase==0) {
                    var tile=tiles.get(tileIndex);int[] used={0};var graph=graph(tile,budget-spent,mayContinue,used);spent+=used[0];
                    if(graph==null || spent>=budget)break;
                    if(component==graph.componentCount()) {tileIndex++;component=0;continue;}
                    spent++; masks.merge(tile,graph.boundaryMask(component), (a,b)->a|b);
                    var node=new Node(tile,component++);nodes.add(node);
                    if(nodes.size()>MAX_COMPONENTS)limited=true;
                } else if(phase==1) {
                    var graph=graphs.get(tiles.get(tileIndex));
                    if(component==graph.componentCount()) {component=0;tileIndex++;continue;}
                    var links=graph.transitions(component);
                    if(links==null)throw new IllegalStateException("upper connectivity requires compiled regional arcs");
                    if(edge<links.size()) {spent++;var link=links.get(edge++);add(new Portal(graph.surface(link.from()),graph.surface(link.to()),component,graph.componentAt(link.to())));continue;}
                    if(frontier==null)frontier=regions.frontiers.cursor(geometry,graph,component,frontierDirection==1);
                    PedestrianRegionFrontiers.Lookup next;
                    if(prepareTerrain)next=frontier.advance(budget-spent,mayContinue);
                    else {next=new PedestrianRegionFrontiers.Lookup(frontier.completed(),1,false);if(next.result()==null)needsTopology=true;}
                    spent+=next.work();limited|=next.limited();
                    if(next.result()==null)break;
                    if(!next.result().gaps().isEmpty())(frontierDirection==0?unknownOut:unknownIn).put(new Node(graph.tile,component),next.result().gaps());
                    frontier=null;
                    if(++frontierDirection==2) {frontierDirection=0;component++;edge=0;}
                } else if(phase==2) {
                    var from=graphs.get(tiles.get(tileIndex));
                    if(direction==8) {tileIndex++;direction=component=edge=0;continue;}
                    int d=direction%4;boolean reverse=direction>=4;
                    var tile=new PedestrianRegion.Tile(from.tile.x()+(d==0?1:d==2?-1:0),from.tile.z()+(d==1?1:d==3?-1:0));
                    if(!intersects(tile) || (masks.getOrDefault(from.tile,0)&PedestrianRegion.boundaryBit(d))==0) {
                        spent++;nextBoundaryDirection();continue;
                    }
                    if (!boundaryFallback) {
                        if (component==from.componentCount()) {spent++;nextBoundaryDirection();continue;}
                        if (boundaryProof==null) {
                            if(frontier==null)frontier=regions.frontiers.cursor(geometry,from,component,reverse);
                            PedestrianRegionFrontiers.Lookup proof;
                            if(prepareTerrain)proof=frontier.advance(budget-spent,mayContinue);
                            else {proof=new PedestrianRegionFrontiers.Lookup(frontier.completed(),1,false);if(proof.result()==null)needsTopology=true;}
                            spent+=proof.work();limited|=proof.limited();
                            if(proof.result()==null)break;
                            boundaryProof=proof.result();frontier=null;
                            if(!boundaryProof.complete()) {boundaryFallback=true;edge=0;continue;}
                        }
                        if(spent>=budget)break;
                        var crossings=boundaryProof.crossings().get(d);
                        if(edge==crossings.size()) {spent++;component++;edge=0;boundaryProof=null;continue;}
                        int[] used={0};var other=graph(tile,budget-spent,mayContinue,used);spent+=used[0];
                        if(other==null || spent>=budget)break;
                        spent++;var crossing=crossings.get(edge++);
                        int otherComponent=other.component(crossing.neighbor());
                        if(otherComponent<0) {boundaryFallback=true;edge=0;continue;}
                        add(reverse ? new Portal(crossing.neighbor(),crossing.reached(),otherComponent,component)
                                : new Portal(crossing.reached(),crossing.neighbor(),component,otherComponent));
                    } else {
                        // A truncated or unmappable component proof cannot stand
                        // for a complete boundary. Keep the existing full producer.
                        int[] used={0};var other=graph(tile,budget-spent,mayContinue,used);spent+=used[0];
                        if(other==null || spent>=budget)break;
                        PedestrianBoundaryCache.Lookup links;
                        if(prepareTerrain)links=regions.boundary(geometry,reverse?other:from,reverse?from:other,budget-spent,mayContinue);
                        else {links=new PedestrianBoundaryCache.Lookup(regions.completedBoundary(geometry,reverse?other:from,reverse?from:other),1);if(links.portals()==null)needsTopology=true;}
                        spent+=links.work();
                        if(links.portals()==null)break;
                        if(edge<links.portals().size()) {if(spent>=budget)break;spent++;add(links.portals().get(edge++));}
                        else nextBoundaryDirection();
                    }
                } else if(phase==3) {
                    spent++;
                    if(groups==null) {groups=new UnionFind<>(Set.of());membership=nodes.iterator();}
                    if(membership.hasNext())groups.addElement(membership.next());
                    else {joining=representatives.values().iterator();phase++;}
                } else if(phase==4) {
                    spent++;
                    if(joining.hasNext()) {
                        var p=joining.next();
                        outgoing.computeIfAbsent(p.from(),ignored->new ArrayList<>()).add(p);
                        incoming.computeIfAbsent(p.to(),ignored->new ArrayList<>()).add(p);
                        if(key.sector().contains(p.from().tile())&&key.sector().contains(p.to().tile())
                                &&representatives.containsKey(new Pair(p.to(),p.from())))groups.union(p.from(),p.to());
                    } else {membership=nodes.iterator();phase++;}
                } else if(phase==5) {
                    spent++;
                    if(membership.hasNext()) {
                        var node=membership.next();leaders.merge(groups.find(node),node,(a,b)->a.compareTo(b)<=0?a:b);
                    } else {membership=nodes.iterator();phase++;}
                } else if(phase==6) {
                    spent++;
                    if(membership.hasNext()) {
                        var node=membership.next();var area=leaders.get(groups.find(node));areas.put(node,area);
                        var out=unknownOut.get(node);if(out!=null)areaUnknownOut.computeIfAbsent(area,ignored->new ArrayList<>()).addAll(out);
                        var in=unknownIn.get(node);if(in!=null)areaUnknownIn.computeIfAbsent(area,ignored->new ArrayList<>()).addAll(in);
                    } else result=new Image(key,areas,outgoing,incoming,areaUnknownOut,areaUnknownIn,portals,graphs.keySet(),planes);
                }
            }
            return spent;
            } catch(SharedPreparationLease.Pending pending) {throw pending.addWork(spent);}
        }
    }
    synchronized void forget(Object scope) {
        goals.forget(scope);
        ready.asMap().keySet().removeIf(key->key.scope().equals(scope));building.keySet().removeIf(key->key.scope().equals(scope));
        liveImages.asMap().keySet().removeIf(key->key.scope().equals(scope));lastKeys.asMap().keySet().removeIf(key->key.scope().equals(scope));
    }
    synchronized void clear() {
        goals.clear();ready.invalidateAll();liveImages.invalidateAll();lastKeys.invalidateAll();building.clear();evictions.reset();
        hits=builds=work=busy=limited=weakHits=changedVersions=repeatedBuilds=firstBuilds=unavailableDiscards=0;publications++;
    }
    synchronized Map<String,Long> diagnostic() {
        var result=new LinkedHashMap<String,Long>(goals.diagnostic());
        result.putAll(Map.of("sectorEntries",ready.size(),"sectorBuilders",(long)building.size(),"sectorHits",hits,"sectorBuilds",builds,
                "sectorPreparationWork",work,"sectorBusy",busy,"sectorLimited",limited,"sectorMaximumBytes",(long)maximumBytes));
        result.putAll(Map.of("sectorEvictions",evictions.sum(),"sectorWeakHits",weakHits,"sectorChangedVersionBuilds",changedVersions,
                "sectorRepeatedBuilds",repeatedBuilds,"sectorFirstBuilds",firstBuilds,"sectorWeakEntries",liveImages.size()));
        result.put("sectorUnavailableDiscards",unavailableDiscards);
        return Map.copyOf(result);
    }
}

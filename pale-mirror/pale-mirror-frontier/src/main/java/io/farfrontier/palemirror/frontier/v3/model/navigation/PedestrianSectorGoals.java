package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianSectorSearch.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.Portal;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

/** Shared goal-side calculation, not a second route/actor owner. Any compatible
 * reader can continue its saved expansion under the ordinary CPU grant. Entries
 * retain compact images only; the current reader supplies immutable geometry. */
final class PedestrianSectorGoals {
    private static final int MAX_FIELDS=16, MAX_VARIANTS=4, MAX_VERTICES=8192, MAX_IMAGE_BYTES=4 << 20;
    record Witness(Vertex vertex,Portal portal,Witness tail,SurfaceAnchor anchor) { }
    private record Key(Map<Vertex,SurfaceAnchor> roots) { }
    @FunctionalInterface interface Images {
        PedestrianSectorCache.Image load(PedestrianSectorCache.Sector sector,int budget,BooleanSupplier mayContinue,int[] spent);
    }
    private final LinkedHashMap<Entry,Key> entries=new LinkedHashMap<>(16,.75f,true);
    private final LongAdder hits=new LongAdder(),builds=new LongAdder(),work=new LongAdder(),checks=new LongAdder(),memoHits=new LongAdder(),checkedKeys=new LongAdder();
    Entry acquire(PedestrianRouteGeometry geometry,Map<Vertex,List<SurfaceAnchor>> goals,Map<PedestrianSectorCache.Sector,PedestrianSectorCache.Image> images) {
        var roots=new LinkedHashMap<Vertex,SurfaceAnchor>();
        goals.forEach((vertex,points)->roots.put(vertex,points.stream().min(Comparator.comparingInt(SurfaceAnchor::x)
                .thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y)).orElseThrow()));
        var key=new Key(java.util.Collections.unmodifiableMap(roots));List<Entry> candidates;
        synchronized(this) {candidates=entries.entrySet().stream().filter(row->row.getValue().equals(key)).map(Map.Entry::getKey).toList();}
        for(var candidate:candidates)if(candidate.matches(geometry)) {
            synchronized(this) {if(entries.containsKey(candidate)) {entries.get(candidate);hits.increment();return candidate;}}
        }
        Entry entry;
        synchronized(this) {
            // A simultaneous first reader may have published while the exact
            // compatible variants were inspected outside the admission lock.
            for(var row:entries.entrySet())if(row.getValue().equals(key)&&row.getKey().matches(geometry)) {
                hits.increment();return row.getKey();
            }
            entry=new Entry(key.roots(),images);builds.increment();
            if(candidates.size()>=MAX_VARIANTS)entries.remove(candidates.getFirst());
            while(entries.size()>=MAX_FIELDS)entries.pollFirstEntry();
            entries.put(entry,key);
        }
        return entry;
    }
    final class Entry {
        final SharedPreparationLease lease=new SharedPreparationLease();
        final Map<Vertex,Integer> distances=new HashMap<>();
        final Map<Vertex,Witness> witnesses=new HashMap<>();
        final PriorityQueue<Open> queue=new PriorityQueue<>(PedestrianSectorSearch.ORDER);
        final List<Unknown> unknown=new ArrayList<>();
        final Map<PedestrianSectorCache.Sector,PedestrianSectorCache.Image> images=new LinkedHashMap<>();
        private volatile List<PedestrianSectorCache.Key> proof=List.of();
        Open expanding;List<Portal> exits;int exit;
        PedestrianSectorCache.Sector focus;
        long generation;int imageBytes;boolean capacityLimited;
        Entry(Map<Vertex,SurfaceAnchor> roots,Map<PedestrianSectorCache.Sector,PedestrianSectorCache.Image> available) {
            roots.forEach((root,anchor)-> {distances.put(root,0);witnesses.put(root,new Witness(root,null,null,anchor));queue.add(new Open(root,0,0));images.put(root.key().sector(),available.get(root.key().sector()));});
            imageBytes=images.values().stream().mapToInt(PedestrianSectorCache.Image::weight).sum();
            capacityLimited=imageBytes>MAX_IMAGE_BYTES;publish();
        }
        void publish() {proof=images.values().stream().map(image->image.key).toList();}
        private record Compatibility(java.lang.ref.WeakReference<PedestrianGeometryRevision> revision,
                io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds,List<PedestrianSectorCache.Key> proof,boolean matches) { }
        private volatile Compatibility compatibility;
        boolean matches(PedestrianRouteGeometry geometry) {
            checks.increment();var revision=geometry.regionalRevision().orElseThrow();var snapshot=proof;
            var prior=compatibility;
            if(prior!=null&&prior.revision().get()==revision&&prior.proof()==snapshot&&prior.bounds().equals(geometry.bounds())) {
                memoHits.increment();return prior.matches();
            }
            boolean matches=true;
            for(var key:snapshot) {checkedKeys.increment();if(!PedestrianSectorCache.matches(key,geometry)) {matches=false;break;}}
            // The exact immutable revision and footprint authorize this result.
            // Keep the revision weak: validation must not pin a world snapshot.
            compatibility=new Compatibility(new java.lang.ref.WeakReference<>(revision),geometry.bounds(),snapshot,matches);
            return matches;
        }
        boolean complete() {return expanding==null && queue.isEmpty() && !capacityLimited;}
        long lowerBound() {return expanding!=null?expanding.estimate():queue.isEmpty()?Long.MAX_VALUE:queue.peek().estimate();}
        private Open guided(Vertex vertex,int distance) {
            var anchor=witnesses.get(vertex).anchor();long side=PedestrianSectorCache.SIDE*PedestrianRegion.SIDE;
            long h=focus==null?0:Math.max(0,Math.max(focus.x()*side-anchor.x(),anchor.x()-(focus.x()+1)*side+1))
                    +Math.max(0,Math.max(focus.z()*side-anchor.z(),anchor.z()-(focus.z()+1)*side+1));
            return new Open(vertex,distance,distance+h);
        }
        int focus(PedestrianSectorCache.Sector origin,int budget) {
            if(origin.equals(focus)||queue.size()+1>budget)return 0;
            int spent=queue.size()+1;focus=origin;
            var pending=new ArrayList<>(queue);queue.clear();
            for(var open:pending)queue.add(guided(open.vertex(),open.distance()));
            if(expanding!=null)expanding=guided(expanding.vertex(),expanding.distance());
            return spent;
        }
        int advance(int budget,BooleanSupplier mayContinue,Images loader) {
            int spent=0;
            try {
                while(spent<budget && mayContinue.getAsBoolean()) {
                    if(expanding==null) {
                        spent++;
                        while(!queue.isEmpty() && distances.getOrDefault(queue.peek().vertex(),-1)!=queue.peek().distance())queue.remove();
                        if(queue.isEmpty())break;
                        expanding=queue.remove();var image=images.get(expanding.vertex().key().sector());
                        exits=image.entrances.getOrDefault(expanding.vertex().area(),List.of());exit=0;
                        for(var gap:image.gaps(expanding.vertex().area(),true))unknown.add(new Unknown(gap,true,expanding.distance()));
                    }
                    if(spent>=budget || !mayContinue.getAsBoolean())break;
                    if(exit==exits.size()) {spent++;expanding=null;exits=null;generation++;break;}
                    var portal=exits.get(exit);var node=portal.from();var sector=PedestrianSectorCache.Sector.at(node.tile());
                    var image=images.get(sector);
                    if(image==null) {
                        int[] used={0};image=loader.load(sector,budget-spent,mayContinue,used);spent+=used[0];
                        if(image==null)break;
                        // A live field also retains images evicted from the image
                        // cache. Bound that independent ownership; reaching it is
                        // no closure proof, and the private forward search proceeds.
                        if(image.weight()>MAX_IMAGE_BYTES-imageBytes) {capacityLimited=true;break;}
                        images.put(sector,image);imageBytes+=image.weight();publish();
                    }
                    if(spent>=budget)break;
                    spent++;exit++;var area=image.area(node);
                    if(area==null)throw new IllegalStateException("shared upper search lost a prepared component");
                    var vertex=new Vertex(image.key,area);
                    int distance=Math.toIntExact(expanding.distance()+1L+portal.entrance().manhattanDistance(witnesses.get(expanding.vertex()).anchor()));
                    if(distances.getOrDefault(vertex,Integer.MAX_VALUE)>distance) {
                        if(!distances.containsKey(vertex)&&distances.size()>=MAX_VERTICES) {capacityLimited=true;continue;}
                        distances.put(vertex,distance);witnesses.put(vertex,new Witness(vertex,portal,witnesses.get(expanding.vertex()),portal.exit()));
                        queue.add(guided(vertex,distance));generation++;
                    }
                }
                return spent;
            } catch(SharedPreparationLease.Pending pending) {
                work.add(pending.reportedWork()); throw pending.addWork(spent);
            } finally {work.add(spent);}
        }
    }
    synchronized void clear() {entries.clear();hits.reset();builds.reset();work.reset();checks.reset();memoHits.reset();checkedKeys.reset();}
    synchronized void forget(Object scope) {entries.keySet().removeIf(entry->entry.proof.stream().anyMatch(key->key.scope().equals(scope)));}
    synchronized Map<String,Long> diagnostic() {
        return Map.of("sectorGoalFields",(long)entries.size(),"sectorGoalHits",hits.sum(),"sectorGoalBuilds",builds.sum(),"sectorGoalWork",work.sum(),"sectorValidationChecks",checks.sum(),"sectorValidationMemoHits",memoHits.sum(),
            "sectorValidatedKeys",checkedKeys.sum());
    }
}

package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianReachability.Node;
import java.util.*;

/** Bounded operator evidence from already retained graphs. No geometry reads,
 * scope admission or calculations; built on the calculation lane on request. */
final class PedestrianSearchInspection {
    private static final int MAX_REGIONS = 8, MAX_NODES = 256, MAX_ARCS = 128, MAX_PORTALS = 256;
    static Map<String, Object> capture(PedestrianRouteGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets,
            Map<PedestrianRegion.Tile, PedestrianRegion> regions, Map<Node, Integer> forward, Map<Node, Integer> reverse,
            Node destination, Node meeting, Map<String, Object> forwardHead, Map<String, Object> reverseHead,
            Node expanding, PedestrianRegionCache cache, long work) {
        var f = byTile(forward); var r = byTile(reverse);
        var common = f.keySet().stream().filter(r::containsKey).sorted(Comparator
                .comparingLong((PedestrianRegion.Tile tile) -> near(tile, start, targets.getFirst())).thenComparing(Comparator.naturalOrder())).toList();
        var overlaps = common.stream().limit(MAX_REGIONS).map(tile -> Map.of("tile", tile,
                "forwardComponents", f.get(tile), "reverseComponents", r.get(tile))).toList();
        var selected = new LinkedHashSet<PedestrianRegion.Tile>(); selected.add(PedestrianRegion.Tile.at(start));
        targets.stream().limit(MAX_REGIONS).map(PedestrianRegion.Tile::at).forEach(selected::add);
        if (expanding != null) selected.add(expanding.tile());
        if (forwardHead.get("node") instanceof Node node) selected.add(node.tile());
        if (reverseHead.get("node") instanceof Node node) selected.add(node.tile());
        selected.addAll(common.subList(0, Math.min(MAX_REGIONS, common.size())));
        var chosen = selected.stream().limit(MAX_REGIONS).toList();
        var images = chosen.stream().map(tile -> region(tile, regions.get(tile))).toList();
        var seams = new ArrayList<Map<String, Object>>(); int left = MAX_PORTALS;
        for (var tile : chosen) {
            var from = regions.get(tile); if (from == null) continue;
            for (int d = 0; d < 4; d++) {
                var other = new PedestrianRegion.Tile(tile.x() + (d == 0 ? 1 : d == 2 ? -1 : 0), tile.z() + (d == 1 ? 1 : d == 3 ? -1 : 0));
                var to = regions.get(other);
                if (to == null) { seams.add(Map.of("from",tile,"to",other,"state","NEIGHBOR_NOT_RETAINED")); continue; }
                var observed = cache.inspectBoundary(geometry, from, to);
                int count = Math.min(left, observed.portals().size()); left -= count;
                seams.add(Map.of("from", tile, "to", other, "state", observed.state(),
                        "portals", List.copyOf(observed.portals().subList(0,count)), "omittedPortals", observed.portals().size()-count));
            }
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("state", "CAPTURED"); result.put("work",work); result.put("start",start);
        result.put("geometryScopeIdentity",geometry.regionalRevision().map(value -> System.identityHashCode(value.geometryScope())).orElse(System.identityHashCode(geometry)));
        result.put("baselineIdentity",geometry.regionalRevision().map(value -> System.identityHashCode(value.baseline())).orElse(System.identityHashCode(geometry.version())));
        result.put("targets",List.copyOf(targets.subList(0,Math.min(32,targets.size())))); result.put("targetCount",targets.size());
        result.put("bounds",geometry.bounds()); result.put("departureSupport",geometry.departureSupport().stream().toList());
        result.put("profile",geometry.regionalRevision().flatMap(PedestrianGeometryRevision::bodyProfile).stream().toList());
        result.put("sourceComponent",component(regions.get(PedestrianRegion.Tile.at(start)),start));
        result.put("origin",endpoint(regions.get(PedestrianRegion.Tile.at(start)),start));
        result.put("goalContacts",targets.stream().limit(8).map(point -> endpoint(regions.get(PedestrianRegion.Tile.at(point)),point)).toList());
        result.put("destination",destination == null ? List.of() : List.of(destination));
        result.put("bestMeeting",meeting == null ? List.of() : List.of(meeting));
        result.put("forwardHead",forwardHead); result.put("reverseHead",reverseHead);
        result.put("exactNodeIntersection",forward.keySet().stream().filter(reverse::containsKey).count());
        result.put("overlappingTileCount",common.size()); result.put("overlappingTiles",overlaps);
        result.put("nodeColumns",List.of("x","y","z","component"));
        result.put("componentBoundColumns",List.of("nodes","minX","maxX","minY","maxY","minZ","maxZ","boundaryMask"));
        result.put("arcColumns",List.of("fromComponent","toComponent","fromNode","toNode"));
        result.put("regions",images); result.put("omittedSelectedRegions",selected.size()-chosen.size()); result.put("seams",List.copyOf(seams));
        return Map.copyOf(result);
    }
    private static Map<String,Object> endpoint(PedestrianRegion region,SurfaceAnchor point) {
        if(region==null)return Map.of("support",point,"state","NOT_RETAINED");
        int at=region.topologyIndex(point);
        if(at<0)return Map.of("support",point,"state","NOT_A_RETAINED_NODE");
        var incoming=region.incoming(at);
        return Map.of("support",point,"component",region.componentAt(at),
                "column",region.surfaces(Math.floorMod(point.x(),16),Math.floorMod(point.z(),16)),
                "outgoing",region.outgoing(at).stream().map(region::surface).toList(),
                "incoming",incoming==null?List.of():incoming.stream().map(region::surface).toList(),
                "incomingCompiled",incoming!=null);
    }
    private static int component(PedestrianRegion region, SurfaceAnchor at) { return region == null ? -1 : region.component(at); }
    private static long near(PedestrianRegion.Tile tile, SurfaceAnchor start, SurfaceAnchor goal) {
        var a=PedestrianRegion.Tile.at(start);var b=PedestrianRegion.Tile.at(goal);
        return Math.abs((long)tile.x()-a.x())+Math.abs((long)tile.z()-a.z())+Math.abs((long)tile.x()-b.x())+Math.abs((long)tile.z()-b.z());
    }
    private static Map<PedestrianRegion.Tile, Set<Integer>> byTile(Map<Node,Integer> nodes) {
        var result=new HashMap<PedestrianRegion.Tile,Set<Integer>>();
        nodes.keySet().forEach(node->result.computeIfAbsent(node.tile(),ignored->new TreeSet<>()).add(node.component()));return result;
    }
    private static Map<String,Object> region(PedestrianRegion.Tile tile, PedestrianRegion region) {
        if(region==null)return Map.of("tile",tile,"state","NOT_RETAINED");
        var cells=new ArrayList<int[]>();var components=new TreeMap<Integer,int[]>();
        for(int i=0;i<region.size();i++) {
            var p=region.surface(i);int id=region.componentAt(i);
            if(i<MAX_NODES)cells.add(new int[]{p.x(),p.y(),p.z(),id});
            var row=components.computeIfAbsent(id,ignored->new int[]{0,p.x(),p.x(),p.y(),p.y(),p.z(),p.z(),region.boundaryMask(id)});
            row[0]++;row[1]=Math.min(row[1],p.x());row[2]=Math.max(row[2],p.x());row[3]=Math.min(row[3],p.y());row[4]=Math.max(row[4],p.y());row[5]=Math.min(row[5],p.z());row[6]=Math.max(row[6],p.z());
        }
        var arcs=new ArrayList<int[]>();int arcCount=0;boolean compiled=true;
        for(int id:components.keySet()) {
            var links=region.transitions(id);if(links==null){compiled=false;continue;}arcCount+=links.size();
            for(int i=0;i<links.size()&&arcs.size()<MAX_ARCS;i++) {var edge=links.get(i);arcs.add(new int[]{id,region.componentAt(edge.to()),edge.from(),edge.to()});}
        }
        var brief = new TreeMap<Integer,int[]>();
        components.entrySet().stream().limit(64).forEach(entry -> brief.put(entry.getKey(),entry.getValue()));
        return Map.of("tile",tile,"state","RETAINED","nodeCount",region.size(),"nodes",List.copyOf(cells),"omittedNodes",Math.max(0,region.size()-cells.size()),
                "componentBounds",Map.copyOf(brief),"omittedComponents",components.size()-brief.size(),"arcs",List.copyOf(arcs),"arcsCompiled",compiled,"omittedArcs",arcCount-arcs.size());
    }
    private PedestrianSearchInspection() { }
}

package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import java.util.*;
/** Semantic interaction volume, not support/path knowledge. Actual envelope/reachability is checked by navigation. */
public final class StorageInteractionStations {
    public static final int MAX_STATIONS=4096;
    private record Envelope(List<SurfaceAnchor> stations, ServiceAccessBoundary boundary) { }
    // Reach and ordering are translation invariant. Sort this fixed physical
    // envelope once, rather than sorting every container on each computing lane.
    private static final List<SurfaceAnchor> OFFSETS = offsets();
    // Pure coordinate geometry is safe to share across worlds and workers. The
    // bounded library cache coalesces concurrent loads; no terrain or authority is cached.
    private static final LoadingCache<BlockPosition, Envelope> CACHE = CacheBuilder.newBuilder().maximumSize(1024)
            .build(new CacheLoader<BlockPosition, Envelope>() {
                @Override public Envelope load(BlockPosition container) {
                    var stations = OFFSETS.stream().map(point -> new SurfaceAnchor(container.offset(point.x(),point.y(),point.z())))
                            .filter(point -> BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(point,container)).toList();
                    return new Envelope(stations, new ServiceAccessBoundary(Set.copyOf(stations)));
                }
            });
    public static ServiceAccessBoundary boundary(BlockPosition container) { return CACHE.getUnchecked(Objects.requireNonNull(container)).boundary(); }
    public static List<SurfaceAnchor> potential(BlockPosition container) { return CACHE.getUnchecked(Objects.requireNonNull(container)).stations(); }
    /** Prefer the declared semantic contact without inventing reach or support.
     * The route selector must still validate it and may use every fallback. */
    public static List<SurfaceAnchor> potential(BlockPosition container, SurfaceAnchor declared) {
        Objects.requireNonNull(declared);
        var points = potential(container);
        if (!points.contains(declared) || points.getFirst().equals(declared)) return points;
        var ordered = new ArrayList<SurfaceAnchor>(points.size()); ordered.add(declared);
        points.stream().filter(point -> !point.equals(declared)).forEach(ordered::add);
        return List.copyOf(ordered);
    }
    private static List<SurfaceAnchor> offsets() {
        var result=new ArrayList<SurfaceAnchor>();var origin=new BlockPosition(0,0,0);
        var reach=BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN;
        int radius=Math.ceilDiv(reach.radiusMilli(),1000),vertical=Math.ceilDiv(reach.radiusMilli()+reach.eyeAboveSupportMilli(),1000);
        for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++)for(int dy=-vertical;dy<=vertical;dy++) {
            var station=new SurfaceAnchor(origin.offset(dx,dy,dz));
            if(reach.contains(station,origin))result.add(station);
        }
        if(result.size()>MAX_STATIONS)throw new IllegalArgumentException("unbounded storage interaction envelope");
        result.sort(Comparator.comparingLong((SurfaceAnchor point)->Math.abs((long)point.x())+Math.abs((long)point.z()))
                .thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z));
        return List.copyOf(result);
    }
    private StorageInteractionStations(){}
}

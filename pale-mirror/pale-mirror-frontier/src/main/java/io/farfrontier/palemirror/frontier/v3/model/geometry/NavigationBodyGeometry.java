package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;

/** Shared fractional contact/body-volume policy. No path search, task selection or block-name rules. */
public final class NavigationBodyGeometry {
    public enum Clearance { CLEAR, BLOCKED, UNKNOWN }
    @FunctionalInterface
    public interface ClearanceQuery {
        Clearance at(double x, double feetY, double z);
    }
    private NavigationBodyGeometry() { }

    /** Necessary height condition only. It does not grant a contact, clearance
     * or a traversable edge; those checks still follow for a possible pair. */
    public static boolean contactHeightsMayJoin(NavigationCollisionView view, UnitNavigationProfile profile,
                                                SurfaceAnchor from, SurfaceAnchor to) {
        var origin = view.cell(from.support()); var target = view.cell(to.support());
        if (origin.isEmpty() || target.isEmpty() || !origin.orElseThrow().supportSafe() || !target.orElseThrow().supportSafe()) return false;
        for (var first : origin.orElseThrow().shape().boxes()) for (var second : target.orElseThrow().shape().boxes()) {
            double rise = (to.y() + second.maxY()) - (from.y() + first.maxY());
            if (rise <= profile.maximumAscent() + 1e-7 && -rise <= profile.dropBlocks() + 1e-7) return true;
        }
        return false;
    }

    /** Exact missing reads from the same clearance calculation, not an invented survey radius. */
    public static Set<BlockPosition> missing(NavigationCollisionView view, SurfaceAnchor support, UnitNavigationProfile profile) {
        var missing = new LinkedHashSet<BlockPosition>();
        boolean known = known(position -> {
            var cell = view.cell(position); if (cell.isEmpty()) missing.add(position); return cell;
        }, support, profile);
        return known ? Set.of() : Set.copyOf(missing);
    }

    public static boolean known(NavigationCollisionView view, SurfaceAnchor support, UnitNavigationProfile profile) {
        return known(view, support, profile, (x, y, z) -> clearance(view, profile, x, y, z));
    }
    /** A captured immutable planner view may share exact standing-volume facts
     * between knowledge and contact checks. Physical readers use the direct overload. */
    public static boolean known(NavigationCollisionView view, SurfaceAnchor support, UnitNavigationProfile profile,
                                ClearanceQuery clearances) {
        var source = view.cell(support.support()); if (source.isEmpty()) return false;
        boolean unknown = false;
        var offsets = internalPoseOffsets(profile);
        for (double x : offsets) for (double z : offsets)
            for (var box : source.orElseThrow().shape().boxes()) if (box.covers(x, z)) {
                var result = clearances.at(support.x() + x, support.y() + box.maxY(), support.z() + z);
                if (result == Clearance.CLEAR) return true;
                if (result == Clearance.UNKNOWN) unknown = true;
            }
        if (!source.orElseThrow().shape().equals(NavigationShape.FULL))
            for (double x : EDGE_OFFSETS) for (double z : EDGE_OFFSETS)
                for (var box : source.orElseThrow().shape().boxes()) if (footprintOverlaps(box, x, z, profile.width()/2)) {
                    var result = clearances.at(support.x()+x, support.y()+box.maxY(), support.z()+z);
                    if (result == Clearance.CLEAR) return true;
                    if (result == Clearance.UNKNOWN) unknown = true;
                }
        return !unknown;
    }
    /** Identical connected strategic contact selection for cached planners and
     * uncached knowledge evaluation. Missing alternatives cannot create contacts. */
    public static List<NavigationContact> travelContacts(NavigationCollisionView view, SurfaceAnchor support,
            UnitNavigationProfile profile, ClearanceQuery clearances) {
        var result = new ArrayList<NavigationContact>();
        var offsets = internalPoseOffsets(profile);
        for (double x : offsets) for (double z : offsets)
            result.addAll(contacts(view, support, profile, x, z, clearances));
        if (result.isEmpty()) result.addAll(edgeContacts(view, support, profile, clearances));
        if (!result.isEmpty()) {
            var reference = result.getFirst();
            result.removeIf(contact -> !contact.equals(reference) && !mutuallyTraversable(view, profile, reference, contact));
        }
        return List.copyOf(result);
    }
    public static List<NavigationContact> transitionContacts(NavigationCollisionView view, SurfaceAnchor support,
            UnitNavigationProfile profile, List<NavigationContact> regular, ClearanceQuery clearances) {
        if (regular.isEmpty()) return regular;
        var reference = regular.getFirst(); var expanded = new ArrayList<>(regular);
        for (var contact : edgeContacts(view, support, profile, clearances))
            if (!expanded.contains(contact) && mutuallyTraversable(view, profile, reference, contact)) expanded.add(contact);
        return List.copyOf(expanded);
    }
    public static Set<BlockPosition> missingDeparture(NavigationCollisionView source, UnitNavigationProfile profile,
            NavigationContact actual, SurfaceAnchor target) {
        var missing = new LinkedHashSet<BlockPosition>();
        NavigationCollisionView view = position -> {
            var cell = source.cell(position); if (cell.isEmpty() && missing.size() < 512) missing.add(position); return cell;
        };
        ClearanceQuery clearances = (x, y, z) -> clearance(view, profile, x, y, z);
        var contacts = travelContacts(view, target, profile, clearances);
        for (var next : contacts) if (traversable(view, profile, actual, next)) return Set.of();
        return Set.copyOf(missing);
    }

    public static boolean regularHeightsMayJoin(UnitNavigationProfile profile, List<NavigationContact> first, List<NavigationContact> second) {
        for (var a : first) for (var b : second) {
            double rise = b.feetY() - a.feetY();
            if (rise <= profile.maximumAscent() + 1e-7 && -rise <= profile.dropBlocks() + 1e-7) return true;
        }
        return false;
    }

    /** Replays refused geometry against an uncached recording view. Cached
     * negative contacts/volumes cannot hide missing swept-volume reads. */
    public static Set<BlockPosition> missingTransition(NavigationCollisionView source, UnitNavigationProfile profile,
            SurfaceAnchor from, SurfaceAnchor to) {
        var missing = new LinkedHashSet<BlockPosition>();
        NavigationCollisionView view = position -> {
            var cell = source.cell(position);
            if (cell.isEmpty() && missing.size() < 512) missing.add(position);
            return cell;
        };
        ClearanceQuery clearances = (x, y, z) -> clearance(view, profile, x, y, z);
        var first = travelContacts(view, from, profile, clearances); var second = travelContacts(view, to, profile, clearances);
        for (var a : first) for (var b : second) if (traversable(view, profile, a, b)) return Set.of();
        if (regularHeightsMayJoin(profile, first, second)) return Set.copyOf(missing);
        var expandedFirst = transitionContacts(view, from, profile, first, clearances);
        var expandedSecond = transitionContacts(view, to, profile, second, clearances);
        for (var a : expandedFirst) for (var b : expandedSecond) if (traversable(view, profile, a, b)) return Set.of();
        return Set.copyOf(missing);
    }

    // Internal callers cannot mutate this single ordinary-body pose. The public
    // array-producing API continues to return a fresh array to its callers.
    private static final double[] CENTRE_POSE = {.5};
    private static double[] internalPoseOffsets(UnitNavigationProfile profile) {
        return profile.width() <= 1 ? CENTRE_POSE : poseOffsets(profile);
    }
    public static double[] poseOffsets(UnitNavigationProfile profile) {
        double overhang = Math.max(0, (profile.width() - 1) / 2);
        double shift = Math.min(.499999, overhang + .000001);
        return overhang == 0 ? new double[]{.5} : new double[]{.5, .5 - shift, .5 + shift};
    }

    public static List<NavigationContact> contacts(NavigationCollisionView view, SurfaceAnchor support,
                                                    UnitNavigationProfile profile, double offsetX, double offsetZ) {
        return contacts(view, support, profile, offsetX, offsetZ, (x, y, z) -> clearance(view, profile, x, y, z));
    }
    public static List<NavigationContact> contacts(NavigationCollisionView view, SurfaceAnchor support,
            UnitNavigationProfile profile, double offsetX, double offsetZ, ClearanceQuery clearances) {
        var cell = view.cell(support.support());
        if (cell.isEmpty() || !cell.orElseThrow().supportSafe()) return List.of();
        var boxes = cell.orElseThrow().shape().boxes();
        if (boxes.size() == 1) {
            var box = boxes.getFirst();
            if (!footprintOverlaps(box, offsetX, offsetZ, profile.width() / 2)) return List.of();
            double top = support.y() + box.maxY();
            var contact = new NavigationContact(support, support.x() + offsetX, top, support.z() + offsetZ);
            return clearances.at(contact.x(), top, contact.z()) == Clearance.CLEAR ? List.of(contact) : List.of();
        }
        if (boxes.isEmpty()) return List.of();
        // The bounded shape catalogue needs sorted distinct heights, not a
        // boxed tree and an entry allocation for every overlapping box.
        double[] levels = new double[boxes.size()]; int count = 0;
        for (var box : boxes)
            if (footprintOverlaps(box, offsetX, offsetZ, profile.width() / 2)) levels[count++] = support.y() + box.maxY();
        Arrays.sort(levels, 0, count);
        var result = new ArrayList<NavigationContact>();
        for (int index = count - 1; index >= 0; index--) {
            double top = levels[index];
            if (index + 1 < count && Double.compare(top, levels[index + 1]) == 0) continue;
            var contact = new NavigationContact(support, support.x() + offsetX, top, support.z() + offsetZ);
            if (clearances.at(contact.x(), top, contact.z()) == Clearance.CLEAR) result.add(contact);
        }
        return List.copyOf(result);
    }
    /** A wide body's support need not be in its centre column. Preserve its
     * exact horizontal pose while checking every column under the footprint. */
    public static List<NavigationContact> contactsAt(NavigationCollisionView view,
            java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> surfaces,
            UnitNavigationProfile profile, double x, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) throw new IllegalArgumentException("non-finite body footprint");
        double half = profile.width() / 2;
        int minX = (int) Math.floor(x - half + 1e-7), maxX = (int) Math.floor(x + half - 1e-7);
        int minZ = (int) Math.floor(z - half + 1e-7), maxZ = (int) Math.floor(z + half - 1e-7);
        var found = new ArrayList<NavigationContact>();
        for (int cx = minX; cx <= maxX; cx++) for (int cz = minZ; cz <= maxZ; cz++)
            for (var support : surfaces.apply(cx, cz)) found.addAll(contacts(view, support, profile, x - cx, z - cz));
        return List.copyOf(found);
    }
    /** A forecast resolves near its predicted height, not on the highest roof.
     * Downward projection cannot cross solid/wet space into an unrelated cave.
     * Upward refinement may leave a coarse marker inside terrain; it is not a
     * physical body moving through that terrain. Saved real poses use contactsAt. */
    public static List<NavigationContact> surfaceContactsAt(NavigationCollisionView view,
            java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> surfaces,
            UnitNavigationProfile profile, double x, double z, double forecastFeetY) {
        if (!Double.isFinite(forecastFeetY)) throw new IllegalArgumentException("non-finite forecast height");
        return contactsAt(view, surfaces, profile, x, z).stream()
                .filter(contact -> contact.feetY() >= forecastFeetY || sweep(view, profile,
                        x, forecastFeetY, z, x, contact.feetY(), z))
                .sorted(Comparator.comparingDouble(contact -> Math.abs(contact.feetY()-forecastFeetY))).toList();
    }
    /** Height under a physical footprint, not a zero-width ray. On a corner
     * stair the centre ray can miss the upper quarter touched by the body. */
    public static OptionalDouble supportTop(NavigationShape shape, double offsetX, double offsetZ, double width) {
        if (!Double.isFinite(offsetX) || !Double.isFinite(offsetZ) || !Double.isFinite(width) || width <= 0)
            throw new IllegalArgumentException("invalid physical support footprint");
        return shape.boxes().stream().filter(box -> footprintOverlaps(box, offsetX, offsetZ, width / 2)).mapToDouble(NavigationShape.Box::maxY).max();
    }

    /** At most 24 extra poses, and only for a partial support whose centre failed.
     * Boundary centres deliberately permit a partially supported footprint, just
     * as the native contact observer does. Clearance and swept edges stay exact. */
    public static List<NavigationContact> edgeContacts(NavigationCollisionView view, SurfaceAnchor support, UnitNavigationProfile profile) {
        return edgeContacts(view, support, profile, (x, y, z) -> clearance(view, profile, x, y, z));
    }
    public static List<NavigationContact> edgeContacts(NavigationCollisionView view, SurfaceAnchor support,
            UnitNavigationProfile profile, ClearanceQuery clearances) {
        var cell = view.cell(support.support());
        if (cell.isEmpty() || cell.orElseThrow().shape().equals(NavigationShape.FULL)) return List.of();
        var result = new ArrayList<NavigationContact>();
        for (double x : EDGE_OFFSETS) for (double z : EDGE_OFFSETS) {
            if (x == .5 && z == .5) continue;
            result.addAll(contacts(view, support, profile, x, z, clearances));
        }
        return List.copyOf(result);
    }
    private static final double[] EDGE_OFFSETS = {.5, 0, 1, .25, .75};
    /** Validate an explicitly observed pose; never select a side of a divided voxel. */
    public static boolean supports(NavigationCollisionView view, UnitNavigationProfile profile, NavigationContact contact) {
        var support=contact.support();var cell=view.cell(support.support());
        if(cell.isEmpty() || !cell.orElseThrow().supportSafe())return false;
        double x=contact.x()-support.x(),z=contact.z()-support.z();
        return cell.orElseThrow().shape().boxes().stream().anyMatch(box->
                footprintOverlaps(box,x,z,profile.width()/2)
                        && Math.abs(support.y()+box.maxY()-contact.feetY())<=1e-7)
                && clearance(view,profile,contact.x(),contact.feetY(),contact.z())==Clearance.CLEAR;
    }
    private static boolean footprintOverlaps(NavigationShape.Box box, double x, double z, double half) {
        return x + half > box.minX() + 1e-7 && x - half < box.maxX() - 1e-7
                && z + half > box.minZ() + 1e-7 && z - half < box.maxZ() - 1e-7;
    }

    public static Clearance clearance(NavigationCollisionView view, UnitNavigationProfile profile,
                                      double x, double feetY, double z) {
        return clearance(view,profile,x,feetY,z,NavigationCell::dry);
    }
    /** Medium permission is independent of collision shapes and never grants
     * a supporting surface. Walking retains its ordinary dry-only policy. */
    public static Clearance clearance(NavigationCollisionView view, UnitNavigationProfile profile,
            double x, double feetY, double z, java.util.function.Predicate<NavigationCell> medium) {
        double half = profile.width() / 2, top = feetY + profile.height();
        // A known overlap is decisive even if another halo cell is unknown.
        // Buried supports normally fail in this first body cell; do not scan
        // dozens of neighbours before rediscovering that same obstruction.
        int firstX = floor(x), firstY = floor(feetY), firstZ = floor(z);
        var first = view.cell(firstX, firstY, firstZ);
        if (first.isPresent() && overlaps(first.orElseThrow(), medium, x - half - firstX, feetY - firstY,
                z - half - firstZ, x + half - firstX, top - firstY, z + half - firstZ))
            return Clearance.BLOCKED;
        boolean unknown = false;
        // One-cell halo includes protruding collision boxes; provider bounds are explicit.
        for (int bx = floor(x - half) - 1; bx <= floor(x + half - 1e-7) + 1; bx++)
            for (int bz = floor(z - half) - 1; bz <= floor(z + half - 1e-7) + 1; bz++)
                for (int by = floor(feetY) - 1; by <= floor(top - 1e-7) + 1; by++) {
                    var cell = bx == firstX && by == firstY && bz == firstZ
                            ? first : view.cell(bx, by, bz);
                    if (cell.isEmpty()) { unknown = true; continue; }
                    if (overlaps(cell.orElseThrow(), medium, x - half - bx, feetY - by, z - half - bz,
                            x + half - bx, top - by, z + half - bz)) return Clearance.BLOCKED;
                }
        return unknown ? Clearance.UNKNOWN : Clearance.CLEAR;
    }

    private static boolean overlaps(NavigationCell cell, java.util.function.Predicate<NavigationCell> medium,
                                    double x0, double y0, double z0,
                                    double x1, double y1, double z1) {
        if (!medium.test(cell) && NavigationShape.FULL.boxes().getFirst().overlaps(x0, y0, z0, x1, y1, z1)) return true;
        var boxes = cell.shape().boxes();
        for (int shape = 0; shape < boxes.size(); shape++)
            if (boxes.get(shape).overlaps(x0, y0, z0, x1, y1, z1)) return true;
        return false;
    }

    public static boolean traversable(NavigationCollisionView view, UnitNavigationProfile profile,
                                      NavigationContact from, NavigationContact to) {
        double rise = to.feetY() - from.feetY();
        if (rise > profile.maximumAscent() + 1e-7 || -rise > profile.dropBlocks() + 1e-7) return false;
        // A horizontal swept body at the upper contact plus vertical ascent/descent.
        // Boxes give exact continuous collision checks, not sparse samples that can miss a thin wall.
        double top = Math.max(from.feetY(), to.feetY());
        // A zero-height endpoint sweep is contained in the horizontal swept box,
        // including its complete query halo. Do not read that same volume twice.
        return (from.feetY() == top || sweep(view, profile, from.x(), from.feetY(), from.z(), from.x(), top, from.z()))
                && sweep(view, profile, from.x(), top, from.z(), to.x(), top, to.z())
                && (to.feetY() == top || sweep(view, profile, to.x(), top, to.z(), to.x(), to.feetY(), to.z()));
    }
    /** Equal-height traversal has one symmetric swept box. Different heights
     * retain both directions: permitted ascent and descent can differ. */
    public static boolean mutuallyTraversable(NavigationCollisionView view, UnitNavigationProfile profile,
                                               NavigationContact first, NavigationContact second) {
        return traversable(view, profile, first, second)
                && (first.feetY() == second.feetY() || traversable(view, profile, second, first));
    }
    /** Gravity, not a walking choice: a body in the air comes down through any height that Minecraft
     * lets it fall unharmed. A jump alone peaks above the one block a resident would willingly step down. */
    public static final int HARMLESS_FALL_BLOCKS = 3;

    /** Vertical gravity continuation from a spatial pose, without inventing a source contact. */
    public static boolean canDescend(NavigationCollisionView view, UnitNavigationProfile profile,
                                    double x, double feetY, double z, NavigationContact landing) {
        double drop = feetY - landing.feetY();
        return landing.x() == x && landing.z() == z && drop > 0 && drop <= HARMLESS_FALL_BLOCKS + 1e-7
                && sweep(view, profile, x, feetY, z, landing.x(), landing.feetY(), landing.z());
    }

    private static boolean sweep(NavigationCollisionView view, UnitNavigationProfile profile,
            double x0, double y0, double z0, double x1, double y1, double z1) {
        return sweep(view,profile,x0,y0,z0,x1,y1,z1,NavigationCell::dry);
    }
    /** Collision-only sweep for an explicitly permitted medium. Does not
     * classify a pose as standing or prove a semantic arrival. */
    public static boolean sweep(NavigationCollisionView view, UnitNavigationProfile profile,
            double x0, double y0, double z0, double x1, double y1, double z1,
            java.util.function.Predicate<NavigationCell> medium) {
        // Exact for axis-aligned edges; a shifted pose pair uses a conservative
        // enclosing sweep. It may reject a tight diagonal but never tunnels through a wall.
        double half = profile.width() / 2;
        double minX = Math.min(x0, x1) - half, maxX = Math.max(x0, x1) + half;
        double minY = Math.min(y0, y1), maxY = Math.max(y0, y1) + profile.height();
        double minZ = Math.min(z0, z1) - half, maxZ = Math.max(z0, z1) + half;
        for (int x = floor(minX) - 1; x <= floor(maxX - 1e-7) + 1; x++)
            for (int z = floor(minZ) - 1; z <= floor(maxZ - 1e-7) + 1; z++)
                for (int y = floor(minY) - 1; y <= floor(maxY - 1e-7) + 1; y++) {
                    var cell = view.cell(x, y, z);
                    if (cell.isEmpty()) return false;
                    var value = cell.orElseThrow();
                    if (!medium.test(value) && NavigationShape.FULL.boxes().getFirst().overlaps(
                            minX-x, minY-y, minZ-z, maxX-x, maxY-y, maxZ-z)) return false;
                    var boxes = value.shape().boxes();
                    for (int shape = 0; shape < boxes.size(); shape++)
                        if (boxes.get(shape).overlaps(minX-x, minY-y, minZ-z, maxX-x, maxY-y, maxZ-z)) return false;
                }
        return true;
    }
    private static int floor(double value) { return (int) Math.floor(value); }
}

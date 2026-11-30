package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.Objects;

/** Learned need for local geometry, not a claim that a coarse sector is disconnected.
 * Retained by the existing geometry owner, independent of a mission or body grant. */
public record PassageRefinementArea(String geography, WorldBounds area, UnitNavigationProfile observedProfile,
        SurfaceAnchor attemptedFrom, SurfaceAnchor attemptedTo, long learnedAtTick) {
    public PassageRefinementArea {
        Objects.requireNonNull(geography); Objects.requireNonNull(area); Objects.requireNonNull(observedProfile);
        Objects.requireNonNull(attemptedFrom); Objects.requireNonNull(attemptedTo);
        if (learnedAtTick < 0 || geography.isBlank() || area.width() > 128 || area.depth() > 128
                || !area.contains(attemptedFrom.support()) || !area.contains(attemptedTo.support()))
            throw new IllegalArgumentException("local refinement needs its bounded observed attempt");
    }
    public static boolean intersects(WorldBounds area, TravelCorridor.Point a, TravelCorridor.Point b) {
        double enter = 0, exit = 1, dx = b.x() - a.x(), dz = b.z() - a.z();
        if (dx == 0) { if (a.x() < area.minX() || a.x() >= area.maxXExclusive()) return false; }
        else { double low = (area.minX() - a.x()) / dx, high = (area.maxXExclusive() - a.x()) / dx;
            enter = Math.max(enter, Math.min(low, high)); exit = Math.min(exit, Math.max(low, high)); }
        if (dz == 0) { if (a.z() < area.minZ() || a.z() >= area.maxZExclusive()) return false; }
        else { double low = (area.minZ() - a.z()) / dz, high = (area.maxZExclusive() - a.z()) / dz;
            enter = Math.max(enter, Math.min(low, high)); exit = Math.min(exit, Math.max(low, high)); }
        return enter <= exit && enter <= 1 && exit >= 0;
    }
    public record Crossing(double enter, double exit, PassageRefinementArea passage) { }
    /** Slab intersection of the advisory centre line; no detailed world reads. */
    public java.util.Optional<Crossing> crossing(TravelCorridor corridor) {
        if (!geography.equals(corridor.geography())) return java.util.Optional.empty();
        double work = 0; Crossing first = null;
        for (int index = 0; index + 1 < corridor.points().size(); index++) {
            var a = corridor.points().get(index); var b = corridor.points().get(index + 1);
            double enter = 0, exit = 1;
            double[] origin = {a.x(), a.z()}, delta = {b.x() - a.x(), b.z() - a.z()};
            double[] low = {area.minX(), area.minZ()}, high = {area.maxXExclusive(), area.maxZExclusive()};
            for (int axis = 0; axis < 2; axis++) {
                if (delta[axis] == 0) { if (origin[axis] < low[axis] || origin[axis] >= high[axis]) { enter = 1; exit = 0; break; } }
                else {
                    double start = (low[axis] - origin[axis]) / delta[axis], end = (high[axis] - origin[axis]) / delta[axis];
                    enter = Math.max(enter, Math.min(start, end)); exit = Math.min(exit, Math.max(start, end));
                }
            }
            double cost = corridor.costs().get(index);
            if (enter <= exit && enter <= 1 && exit >= 0) {
                double from = work + Math.max(0, enter) * cost, to = work + Math.min(1, exit) * cost;
                if (first == null) first = new Crossing(from, to, this);
                else if (from <= first.exit() + 1e-7) first = new Crossing(first.enter(), to, this);
                else break;
            }
            work += cost;
        }
        return java.util.Optional.ofNullable(first);
    }
}

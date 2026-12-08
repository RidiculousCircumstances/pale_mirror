package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A narrow certificate for progress of the deliveries captured by a proposal.
 * Moving an admitted pickup into its own courier is not a new economic need.
 * PLACE, cancellation and unrelated custody changes require fresh planning. */
public final class ProductionPlanningProgress {
    public enum Result { UNCHANGED, PICKUP_PROGRESS, MATERIAL_CHANGED, DELIVERY_CHANGED, CUSTODY_CHANGED }
    private record Portion(SubjectId account, SubjectId lot) { }
    private ProductionPlanningProgress() { }

    /** A completed/replaced manufacture consumes a release prefix. Its old
     * witness cannot be re-netted into another next order. Fuel and attendance
     * revisions of the same untransformed operation do not consume a prefix. */
    public static boolean manufactureCompleted(Collection<ProductionStationOwnerState> before, Collection<ProductionStationOwnerState> after) {
        var current = new HashMap<CanonicalOwnerId, ProductionStationOwnerState>();
        after.forEach(station -> current.put(station.owner(), station));
        for (var station : before) {
            var next = current.get(station.owner()); if (next == null) return true;
            var old = station.machine().operation().orElse(null); var now = next.machine().operation().orElse(null);
            if (old != null && !old.transformed() && (now == null || !old.id().equals(now.id()) || now.transformed())) return true;
            if (old == null && now != null && now.transformed()) return true;
            if (old == null && now == null && station.revision() != next.revision()) return true;
        }
        return false;
    }
    public static Result compare(FungibleResourceLedger before, Collection<LogisticsJob> jobs,
            FungibleResourceLedger after, Collection<LogisticsJob> current) {
        if (!before.lots().equals(after.lots()) || !before.claims().equals(after.claims())) return Result.MATERIAL_CHANGED;
        var old = deliveries(jobs); var next = deliveries(current);
        if (!old.keySet().equals(next.keySet())) return Result.DELIVERY_CHANGED;
        for (var entry : old.entrySet()) {
            var a = entry.getValue(); var b = next.get(entry.getKey());
            if (!a.economicUse().equals(b.economicUse()) || !a.admission().equals(b.admission())
                    || !place(a).equals(place(b))) return Result.DELIVERY_CHANGED;
        }
        if (before.accounts().equals(after.accounts())) return Result.UNCHANGED;
        var delta = new HashMap<Portion, Integer>();
        var ids = new HashSet<>(before.accounts().keySet()); ids.addAll(after.accounts().keySet());
        for (var id : ids) {
            var a = before.accounts().get(id); var b = after.accounts().get(id);
            if (Objects.equals(a, b)) continue;
            if (a != null && b != null && (!a.custody().equals(b.custody()) || !a.actorPresentation().equals(b.actorPresentation())))
                return Result.CUSTODY_CHANGED;
            if (!(a == null ? Map.of() : a.claimQuantities()).equals(b == null ? Map.of() : b.claimQuantities()))
                return Result.CUSTODY_CHANGED;
            if (a != null) a.lotQuantities().forEach((lot, quantity) -> delta.merge(new Portion(id, lot), -quantity, Integer::sum));
            if (b != null) b.lotQuantities().forEach((lot, quantity) -> delta.merge(new Portion(id, lot), quantity, Integer::sum));
        }
        delta.values().removeIf(value -> value == 0);
        for (var job : old.values()) {
            var delivery = place(job);
            var hand = after.accounts().get(delivery.sourceAccountId());
            if (hand != null && !hand.custody().equals(delivery.sourceCustody())) return Result.CUSTODY_CHANGED;
            var capacity = new LinkedHashMap<Portion, Integer>();
            if (job.pendingPickup()) for (var stop : ((LogisticsJob.Materials) job.cargo()).trip().pendingStops()) {
                var take = (ActorContainerItemOrder.Portion.Fungible) stop.portion();
                if (take.claimId().isPresent()) return Result.CUSTODY_CHANGED;
                var source = before.accounts().get(take.sourceAccountId());
                if (source == null || !source.custody().equals(take.sourceCustody())) return Result.CUSTODY_CHANGED;
                take.lotQuantities().forEach((lot, count) -> capacity.merge(new Portion(take.sourceAccountId(), lot), count, Math::addExact));
            }
            for (var lot : delivery.lotQuantities().entrySet()) {
                var held = new Portion(delivery.sourceAccountId(), lot.getKey());
                int gained = delta.getOrDefault(held, 0);
                if (gained < 0 || gained > lot.getValue()) return Result.CUSTODY_CHANGED;
                if (gained == 0) continue;
                int remaining = gained;
                for (var source : capacity.entrySet()) {
                    if (!source.getKey().lot().equals(lot.getKey())) continue;
                    int moved = Math.min(remaining, Math.min(source.getValue(), -delta.getOrDefault(source.getKey(), 0)));
                    if (moved <= 0) continue;
                    delta.merge(source.getKey(), moved, Integer::sum); remaining -= moved;
                }
                if (remaining != 0) return Result.CUSTODY_CHANGED;
                delta.remove(held);
            }
        }
        return delta.values().stream().allMatch(value -> value == 0) ? Result.PICKUP_PROGRESS : Result.CUSTODY_CHANGED;
    }
    private static Map<SubjectId, LogisticsJob> deliveries(Collection<LogisticsJob> jobs) {
        var result = new TreeMap<SubjectId, LogisticsJob>();
        for (var job : jobs) if (job.economicUse().filter(use -> job.pendingDestination(use.producer(), use.destination(), use.item())).isPresent())
            result.put(job.id(), job);
        return result;
    }
    private static ActorContainerItemOrder.Portion.Fungible place(LogisticsJob job) {
        return (ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) job.cargo()).trip().place().portion();
    }
}

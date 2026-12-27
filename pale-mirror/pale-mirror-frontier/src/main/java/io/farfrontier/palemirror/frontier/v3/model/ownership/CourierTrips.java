package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpointComposition;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;

/** What else a courier can take along. Every open request competes for the trip by the walk it would add;
 * its reason stays with the requester. The offer is advice in the ordinary form of a single delivery:
 * {@link LogisticsReview} admits it by the same checks as the first one. */
public final class CourierTrips {
    private CourierTrips() { }

    public record Offer(LogisticsJob job, CargoDeliveryNeed need) { }

    /** Asked between two stops, while the courier stands still and holds no stock access. */
    public static Optional<Offer> along(DeliveryWorkSelection.Input input, LogisticsJob job, SurfaceAnchor at, UnitNavigationProfile profile) {
        int stops = input.geometry().bootstrap().ruleset().labour().commonWork().map(value -> value.tripDeliveries()).orElse(1);
        if (job.others().size() + 1 >= Math.min(stops, CourierRoute.MAXIMUM_DELIVERIES)
                || job.phase() != LogisticsJob.Phase.TO_SOURCE && job.phase() != LogisticsJob.Phase.TO_DESTINATION
                || job.cargo() instanceof LogisticsJob.Equipment item && item.pending().isPresent()) return Optional.empty();
        var pocket = pocket(input.stock(), job);
        if (pocket.isEmpty()) return Optional.empty();
        var planned = CourierRoute.plan(at, job.legs(), job.servedFirst());
        var committed = input.owner().deliveries();
        var occupied = DeliveryWorkSelection.occupiedSlots(input.equipment());
        var found = new ArrayList<Candidate>();
        for (var declared : input.needs()) {
            var need = declared.remainingAfter(committed, input.stock().allocations()).orElse(null);
            if (need == null) continue;
            for (var ends : ends(input, need)) {
                boolean tool = need.payload() instanceof CargoDeliveryNeed.Equipment;
                var leg = new CourierRoute.Leg(ends.pickup().station(), ends.receiving().station(), false, tool);
                // Going there separately begins where this trip ends, or here for another free courier.
                long alone = Math.min(at.manhattanDistance(leg.source()), planned.end().manhattanDistance(leg.source()))
                        + leg.source().manhattanDistance(leg.destination());
                var legs = job.legs(); legs.add(leg);
                long added = CourierRoute.plan(at, legs, job.servedFirst()).distance() - planned.distance();
                // A stop is on the way when it saves at least half of the separate walk; a longer detour
                // would mostly delay the deliveries already begun.
                if (added * 2 <= alone) found.add(new Candidate(need, ends, added, alone - added));
            }
        }
        found.sort(Comparator.<Candidate>comparingInt(value -> -value.need().priority().ordinal())
                .thenComparing(Comparator.comparingLong(Candidate::saved).reversed())
                .thenComparing(value -> DeliveryWorkSelection.RequestOrder.of(value.need()))
                .thenComparing(value -> value.ends().pickup().containerId()).thenComparing(value -> value.ends().receiving().containerId()));
        for (var candidate : found) {
            var ends = candidate.ends(); var need = candidate.need();
            var known = ShipmentEndpointComposition.knowledge(input.geometry(), List.of(ends.pickup(), ends.receiving())).forProfile(profile);
            if (!DeliveryWorkSelection.supported(known, ends.pickup().station())
                    || !DeliveryWorkSelection.supported(known, ends.receiving().station())) continue;
            var cargo = need.payload() instanceof CargoDeliveryNeed.Material material
                    ? materials(input, job, need, material, ends, pocket.orElseThrow(), occupied)
                    : Optional.<LogisticsJob.Cargo>of(new LogisticsJob.Equipment(((CargoDeliveryNeed.Equipment) need.payload()).item(),
                            ends.pickup(), ends.receiving(), Optional.empty(), Optional.empty()));
            if (cargo.isPresent()) return Optional.of(new Offer(new LogisticsJob(job.admission(), need.requester(), need.id(), cargo.orElseThrow(),
                    LogisticsJob.Phase.TO_SOURCE, job.returnTo(), Optional.empty(), job.transition(), Optional.empty(), need.obligation()), need));
        }
        return Optional.empty();
    }

    private record Ends(ShipmentEndpoint pickup, ShipmentEndpoint receiving) { }
    private record Candidate(CargoDeliveryNeed need, Ends ends, long added, long saved) { }

    private static List<Ends> ends(DeliveryWorkSelection.Input input, CargoDeliveryNeed need) {
        if (need.payload() instanceof CargoDeliveryNeed.Equipment exact) {
            var item = input.equipment().stream().filter(value -> value.owner().equals(exact.item())).findFirst().orElse(null);
            if (item == null || item.reservation().isPresent() || item.nativePending() || item.retired()
                    || !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot)) return List.of();
            return switch (need.route()) {
                case CargoDeliveryNeed.Relocate move when slot.containerId().equals(move.pickup().containerId()) -> List.of(new Ends(move.pickup(), move.receiving()));
                case CargoDeliveryNeed.Collect collect when slot.containerId().equals(collect.pickup().containerId()) ->
                        toolStores(input, need, item.item().itemKind()).stream().map(store -> new Ends(collect.pickup(), store)).toList();
                default -> List.of();
            };
        }
        var material = (CargoDeliveryNeed.Material) need.payload();
        return switch (need.route()) {
            case CargoDeliveryNeed.Supply supply -> DeliveryWorkSelection.supplySources(input, material.kind()).stream()
                    .map(source -> new Ends(source.endpoint(), supply.receiving())).distinct().toList();
            case CargoDeliveryNeed.Relocate move -> List.of(new Ends(move.pickup(), move.receiving()));
            case CargoDeliveryNeed.Collect collect -> stores(input, material.kind()).stream().map(store -> new Ends(collect.pickup(), store)).toList();
            case CargoDeliveryNeed.Drain drain -> stores(input, material.kind()).stream().map(store -> new Ends(drain.pickup(), store)).toList();
        };
    }
    private static List<ShipmentEndpoint> toolStores(DeliveryWorkSelection.Input input, CargoDeliveryNeed need, String kind) {
        var yards = DeliveryWorkSelection.toolYards(input, need.payload(), kind);
        return yards.isEmpty() ? stores(input, kind) : input.sources().values().stream().map(ResourceStockGenesis.Source::container)
                .filter(store -> yards.contains(store.id())).<ShipmentEndpoint>map(store -> store.storage().orElseThrow().endpoint()).toList();
    }
    private static List<ShipmentEndpoint> stores(DeliveryWorkSelection.Input input, String kind) {
        return input.sources().values().stream().map(ResourceStockGenesis.Source::container)
                .filter(store -> LocalBufferDeliveries.isWarehouse(store, input.buffers())
                        && ResourceStorageSelection.permits(store, input.owner().owner().subject(), kind, Set.of(ResourceStorageRole.WAREHOUSE)))
                .<ShipmentEndpoint>map(store -> store.storage().orElseThrow().endpoint()).toList();
    }

    private static Optional<LogisticsJob.Cargo> materials(DeliveryWorkSelection.Input input, LogisticsJob job, CargoDeliveryNeed need,
            CargoDeliveryNeed.Material material, Ends ends, ActorItemSlot.Pocket pocket, Map<SubjectId, Set<Integer>> occupied) {
        var allocations = input.stock().allocations();
        var purpose = allocations.purpose(need.requester(), ends.receiving().custody(), material.kind());
        long permitted = allocations.pickupLimit(ends.pickup().custody(), material.kind(), purpose);
        int room = ends.receiving() instanceof ShipmentEndpoint.ProductionPort ? Integer.MAX_VALUE
                : DeliveryWorkSelection.coldRoom(input, occupied, ends.receiving(), material.kind()).orElse(Integer.MAX_VALUE);
        int limit = (int) Math.min(Math.min(material.quantity(), room), permitted);
        if (limit <= 0) return Optional.empty();
        var offered = DeliveryWorkSelection.offered(input, ends.pickup(), material.kind(), limit);
        if (offered.isEmpty()) return Optional.empty();
        var account = new SubjectId("custody:courier-" + job.actor().value().replace(':', '-') + "-" + job.admission().operation().sequence()
                + "-stop-" + (job.transition() + 1));
        // An order raises its revision when its contact changes. Loads of one trip keep far apart revisions,
        // so that each remains a different instruction.
        long revision = (job.transition() + 1) << 20;
        return Optional.of(new LogisticsJob.Materials(LogisticsJob.trip(job.id(), job.actor(), account, pocket, material.kind(),
                offered.orElseThrow().portion(), ends.pickup(), ends.receiving(), ends.pickup().station(), ends.receiving().station(), revision)));
    }

    /** A pocket neither filled now nor promised to another load of this trip. */
    private static Optional<ActorItemSlot.Pocket> pocket(ResourceStockState stock, LogisticsJob job) {
        var used = new HashSet<Object>();
        ActorCarriedResources.accounts(stock.resources(), job.actor()).forEach(account -> account.actorPresentation().ifPresent(used::add));
        for (var delivery : job.deliveries())
            if (delivery.cargo() instanceof LogisticsJob.Materials material) used.add(material.trip().take().actorSlot());
        for (int i = 0; i < 8; i++) if (!used.contains(new ActorItemSlot.Pocket(i))) return Optional.of(new ActorItemSlot.Pocket(i));
        return Optional.empty();
    }
}

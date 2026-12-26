package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Leaves a small finished lot at its station while the settlement can wait for it: while the store holds
 * a day of its use, or one more such lot for goods whose use is not known.
 * The goods stay owned and countable there; only the walk for them is postponed. */
final class OutputCollection {
    /** Once a day even a small lot is brought in, during the first part of the shift. */
    private static final int DAILY_ROUND_DIVISOR = 6;
    private OutputCollection() { }

    static List<CargoDeliveryNeed> worthwhile(FrontierRuleset rules, List<CargoDeliveryNeed> needs, Map<String, Integer> stored,
            Map<String, Long> dayUse, Collection<CargoDeliveryNeed> previous, Collection<LogisticsJob> couriers, long tick) {
        var lots = rules.goodsTrade().supplyPlanning().collectionLots();
        if (lots.isEmpty()) return needs;
        var schedule = SettlementDailySchedule.from(rules.residentLife());
        boolean round = schedule.windowAt(tick) == SettlementDailySchedule.Window.WORK
                && Math.floorMod(tick, (long) rules.residentLife().dayTicks()) < rules.residentLife().workTicks() / DAILY_ROUND_DIVISOR;
        return needs.stream().filter(need -> {
            if (!(need.route() instanceof CargoDeliveryNeed.Collect collect) || !(need.payload() instanceof CargoDeliveryNeed.Material material)
                    || !(collect.pickup() instanceof ShipmentEndpoint.ProductionPort port)
                    || port.port() != ActorContainerItemOrder.StationPort.OUTPUT) return true;
            var lot = lots.get(material.kind());
            return lot == null || round || material.quantity() >= lot || need.priority() != CargoDeliveryNeed.Priority.ROUTINE
                    || stored.getOrDefault(material.kind(), 0) < dayUse.getOrDefault(material.kind(), (long) lot)
                    // A request once made stands until its goods are gone, so nobody turns back halfway.
                    || previous.stream().anyMatch(old -> old.id().equals(need.id()))
                    || couriers.stream().anyMatch(job -> job.requester().equals(need.requester()) && job.request().equals(need.id()));
        }).toList();
    }
}

package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Optional;

/** Production owns all three station-work admissions. With no pending station
 * task none can execute, irrespective of stock, market or route calculations. */
final class ProductionWorkAvailability {
    static boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
        return BakeryJobAdmission.availableWork(state, resident, tick)
                || EquipmentJobAdmission.availableWork(state, resident, tick) || StockJobAdmission.availableWork(state, resident, tick);
    }
    private static boolean pending(FrontierWorldState state, SubjectId home) {
        return state.strategicPlans().tasksOwnedBy(home).stream().anyMatch(task -> task.ownerId().equals(home)
                && task.kind() == StrategicTaskKind.PRODUCE_AT_STATION && task.status() == StrategicTaskStatus.PENDING);
    }
    static Optional<ResidentWorkAvailabilityPort.Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
        if (pending(state, resident.settlementId())) return Optional.empty();
        return Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, tick,
                false, java.util.Optional.empty(), (current, now) -> !pending(current, resident.settlementId())));
    }
    private ProductionWorkAvailability() { }
}

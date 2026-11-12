package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Production owns all three station-work admissions. A missing task or even
 * the absence of raw input proves refusal without market or route discovery. */
final class ProductionWorkAvailability {
    static boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
        return BakeryJobAdmission.availableWork(state, resident, tick)
                || EquipmentJobAdmission.availableWork(state, resident, tick) || StockJobAdmission.availableWork(state, resident, tick);
    }
    private static boolean pending(FrontierWorldState state, SubjectId home) {
        return state.strategicPlans().tasksOwnedBy(home).stream().anyMatch(task -> task.ownerId().equals(home)
                && task.kind() == StrategicTaskKind.PRODUCE_AT_STATION && task.status() == StrategicTaskStatus.PENDING);
    }
    /** Productive stock is a conservative superset of immediately usable input:
     * it includes station ports, retained claims and carried stock. If even that
     * lacks an ingredient for every recipe, none of this family's admissions
     * can work. Alternatives deliberately overestimate supply: this is a cheap
     * necessary condition, not another recipe-allocation solver on the writer.
     * Company own-account baking must be included without mixing legal titles. */
    private static boolean materialsAbsent(FrontierWorldState state, SubjectId home) {
        var recipes = state.bootstrap().ruleset().production().recipes();
        var kinds = recipes.stream().flatMap(recipe -> recipe.ingredients().stream())
                .flatMap(input -> input.acceptedItems().stream()).collect(java.util.stream.Collectors.toSet());
        var owners = new HashSet<SubjectId>(); owners.add(home);
        state.companies().companies().values().stream().filter(company -> company.settlementId().equals(home)
                && company.purpose() == CompanyPurpose.WORKS).forEach(company -> owners.add(company.id()));
        for (var owner : owners) {
            var quantities = new HashMap<String, Integer>();
            for (var kind : kinds) quantities.put(kind, (int) Math.min(64, ProductiveResourceStock.held(state.inventory(), owner, kind)));
            if (recipes.stream().anyMatch(recipe -> recipe.ingredients().stream().allMatch(input -> input.acceptedItems().stream()
                    .mapToLong(kind -> quantities.getOrDefault(kind, 0)).sum() >= input.quantity()))) return false;
        }
        return true;
    }
    private static boolean unavailableWithoutDiscovery(FrontierWorldState state, SubjectId home) {
        return !pending(state, home) || materialsAbsent(state, home);
    }
    static Optional<ResidentWorkAvailabilityPort.Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
        if (!unavailableWithoutDiscovery(state, resident.settlementId())) return Optional.empty();
        return Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, tick,
                false, java.util.Optional.empty(), (current, now) -> unavailableWithoutDiscovery(current, resident.settlementId())));
    }
    private ProductionWorkAvailability() { }
}

package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Facts a finished production calculation still relies on when its owner adopts it.
 * Ordinary stock movement is not one of them: current stock is projected afterwards. */
public record ProductionAdmissionFacts(ProductionSourceCatalog catalog, List<ResidentProfile> living, Object weapons,
        List<ProductionStationSpec> stationDeclarations, List<ResourceConsumptionCommitment> consumptions) {
    public static final String READY = "READY";

    /** The first changed premise, or READY when the calculation may be adopted. */
    public String gate(ProductionAdmissionFacts other, ProductionSourceCatalog.SourceUse sourceUse) {
        var sourceFailure = catalog.retentionFailure(other.catalog, sourceUse);
        if (sourceFailure.isPresent()) return "SOURCE_DECLARATION_CHANGED/" + sourceFailure.orElseThrow();
        for (var worker : living) {
            var current = other.living.stream().filter(value -> value.id().equals(worker.id())).findFirst();
            if (current.isEmpty() || worker.capabilities().entrySet().stream().anyMatch(entry -> current.orElseThrow().capability(entry.getKey()) < entry.getValue()))
                return "RESIDENT_CAPACITY_CHANGED";
        }
        if (!weapons.equals(other.weapons)) return "GUARD_POLICY_CHANGED";
        if (!other.stationDeclarations.containsAll(stationDeclarations)) return "STATION_DECLARATION_CHANGED";
        if (!consumptions.equals(other.consumptions)) return "CONSUMPTION_INTENT_CHANGED";
        return READY;
    }
}

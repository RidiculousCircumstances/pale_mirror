package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import java.util.*;

/** Medical policy feeds the shared manufacturing and staffing allocator. It issues no jobs. */
public final class OwnedClinicalDemand {
    private OwnedClinicalDemand() { }
    public static long bandages(ClinicalRules rules, ClinicalOwnerState clinical, List<ResidentProfile> living, ResourceStockState stock) {
        if (!clinical.owner().subject().equals(stock.owner().subject()) || !clinical.owner().world().equals(stock.owner().world()))
            throw new IllegalArgumentException("clinical demand has another settlement's stock");
        long needs = living.stream().map(person -> clinical.wounds().get(person.id())).filter(Objects::nonNull)
                .mapToLong(wound -> Math.ceilDiv(wound.untreated(), rules.coverageUnits())).sum();
        long pockets = living.stream().flatMap(person -> ActorCarriedResources.accounts(stock.resources(), person.id()).stream()).filter(account -> account.claimQuantities().isEmpty())
                .flatMap(account -> account.lotQuantities().entrySet().stream()).filter(entry -> {
                    var lot = stock.resources().lots().get(entry.getKey()); return lot.itemKind().equals(rules.bandage()) && lot.economicOwnerId().equals(clinical.owner().subject());
                }).mapToLong(Map.Entry::getValue).sum();
        return Math.max(0, Math.addExact(needs, Math.ceilDiv((long) living.size() * rules.firstAidPermille(), 1000)) - pockets);
    }
    public static Set<SubjectId> patients(ClinicalOwnerState clinical) {
        return clinical.session().map(value -> Set.of(value.patient())).orElse(Set.of());
    }
}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.world.item.ItemStack;
import java.util.Optional;

/** Read-only old-producer slot handoff. It may compare an immutable postimage, never project current resource facts. */
final class FrontierV3ProductionOutputSlots {
    private FrontierV3ProductionOutputSlots() { }
    static Optional<ProductionOutputAdmission> retained(FrontierWorldState state,SubjectId container) {
        var record=state.inventory().containers().get(container);
        return record==null?Optional.empty():record.productionStation().flatMap(station->Optional.ofNullable(state.productionStations().machines().get(station.id())))
                .flatMap(ProductionStations.Machine::outputAdmission);
    }
    static Optional<ProductionOutputAdmission> retained(FrontierWorldState state,SubjectId container,int slot) {
        return retained(state,container).filter(value->value.request().item().custody().equals(new InventoryCustody.ContainerSlot(container,slot)));
    }
    static boolean matches(ItemStack actual,ProductionOutputAdmission retained) {
        return FrontierV3ExactItemPresentation.exactMatch(actual,retained.request().item()) && FrontierV3OwnedExactAddress.declared(actual)
                && FrontierV3OwnedExactAddress.read(actual).equals(retained.target());
    }
}

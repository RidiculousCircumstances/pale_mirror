package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Shared security input for staffing and recruitment; captures no routes or assignments. */
final class FrontierV3GuardEquipmentAvailability {
    record Stock(EquipmentContainerMove.Storage storage, ExactEquipmentState state, GuardStaffingAvailability.Weapon weapon) { }
    static Optional<List<Stock>> capture(ServerLevel level, FrontierRuleset rules, FrontierV3SecurityOwners.Bindings bindings,
            SettlementEconomyState economy, GuardRecruitmentState security) {
        SubjectId home = economy.owner().subject();
        var stock = new ArrayList<Stock>();
        for (var item : bindings.homeEquipment(home)) {
            if (rules.tools().find(item.seed.item().itemKind()).filter(GuardEquipment.RECRUITMENT_REQUIREMENTS::supports).isEmpty()) continue;
            if (item.failed()) throw new IllegalStateException("guard equipment owner stopped: " + item.owner);
            if (item.state().isEmpty()) return Optional.empty();
            var current = item.state().orElseThrow();
            var eligible = GuardStaffingAvailability.recruitable(rules, security, economy.pending(), current, true, bindings.resources().containsKey(home));
            if (eligible.isEmpty()) continue;
            var source = item.warehouse().orElse(null); if (source == null) continue;
            if (!(current.item().custody() instanceof InventoryCustody.ContainerSlot slot)) continue;
            if (present(level, bindings, home, source, slot, current)) stock.add(new Stock(source, current, eligible.orElseThrow()));
        }
        stock.sort(Comparator.comparing(value -> value.weapon().item()));
        return Optional.of(List.copyOf(stock));
    }
    /** A loaded chest must really hold the weapon. A chest saved away from every player is answered by its books,
     * as for any other trade's tools; otherwise a town nobody visits would never appoint a guard. */
    private static boolean present(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings, SubjectId home,
            EquipmentContainerMove.Storage source, InventoryCustody.ContainerSlot slot, ExactEquipmentState current) {
        var at = source.surface().position(); var position = new BlockPos(at.x(), at.y(), at.z());
        if (!FrontierV3LoadedWorld.ready(level, position)) {
            var stock = bindings.resources().get(home);
            return stock != null && stock.state().map(value -> value.sources().containers().get(slot.containerId()))
                    .filter(saved -> saved.permitsCold()).isPresent();
        }
        var container = FrontierV3FixedContainerProviders.inspect(level, position, source.container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
        return container != null && slot.slot() < container.inventory().getContainerSize()
                && FrontierV3ExactItemPresentation.exactMatch(container.inventory().getItem(slot.slot()), current.item());
    }
    private FrontierV3GuardEquipmentAvailability() { }
}

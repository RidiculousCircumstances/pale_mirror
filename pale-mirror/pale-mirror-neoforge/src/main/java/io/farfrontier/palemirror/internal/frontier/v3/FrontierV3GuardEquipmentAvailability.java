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
        for (var item : bindings.equipment().values()) if (item.seed.item().economicOwnerId().equals(home)) {
            if (rules.tools().find(item.seed.item().itemKind()).filter(GuardEquipment.RECRUITMENT_REQUIREMENTS::supports).isEmpty()) continue;
            if (item.failed()) throw new IllegalStateException("guard equipment owner stopped: " + item.owner);
            if (item.state().isEmpty()) return Optional.empty();
            var current = item.state().orElseThrow();
            var eligible = GuardStaffingAvailability.recruitable(rules, security, economy.pending(), current, true, bindings.resources().containsKey(home));
            if (eligible.isEmpty()) continue;
            var source = item.warehouse().orElse(null); if (source == null) continue;
            if (!(current.item().custody() instanceof InventoryCustody.ContainerSlot slot)) continue;
            var position = source.surface().position();
            var container = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), source.container())
                    .filter(FrontierV3PhysicalContainer::declared).orElse(null);
            boolean present = container != null && slot.slot() < container.inventory().getContainerSize()
                    && FrontierV3ExactItemPresentation.exactMatch(container.inventory().getItem(slot.slot()), current.item());
            if (present) stock.add(new Stock(source, current, eligible.orElseThrow()));
        }
        stock.sort(Comparator.comparing(value -> value.weapon().item()));
        return Optional.of(List.copyOf(stock));
    }
    private FrontierV3GuardEquipmentAvailability() { }
}

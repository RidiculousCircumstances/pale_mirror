package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentState;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolDefinition;
import java.util.*;

/** One continuous asset per equipment owner. Positive and negative changes
 * of condition are distinct from transfers between the same two owners. */
final class ToolHistory {
    private static final class Account {
        final ExactEquipmentState opening;
        ExactEquipmentState last;
        long worn;
        long restored;
        long held;
        long spent;
        final ToolDefinition rule;
        long noServiceWear;
        long previous;
        long firstUse = -1;
        long firstRepair = -1;

        Account(ExactEquipmentState initial, ToolCatalog catalog) {
            opening = last = initial;
            rule = catalog.require(initial.item().itemKind());
        }

        // Remaining wear is a physical budget. The individual operation,
        // ability, contact and permission still gate every use.
        int serviceWear(ExactEquipmentState state) {
            return state.currentItem().map(stack -> rule.usableWear(stack.condition(), 1)).orElse(0);
        }

        void advance(long now) {
            long elapsed = Math.subtractExact(now, previous);
            if (elapsed < 0) throw new IllegalStateException("tool accounting went backwards");
            if (last.reservation().isPresent()) held += elapsed;
            if (last.currentItem().filter(item -> item.condition().usable()).isEmpty()) spent += elapsed;
            if (serviceWear(last) == 0) noServiceWear += elapsed;
            previous = now;
        }

        void accept(long now, ExactEquipmentState next) {
            if (last.revision() == next.revision()) {
                if (!last.equals(next)) throw new IllegalStateException("item contents changed at one revision");
                return;
            }
            advance(now);
            if (last.revision() > next.revision() || !last.owner().equals(next.owner())
                    || !last.item().id().equals(next.item().id()) || !last.item().itemKind().equals(next.item().itemKind())
                    || !last.item().economicOwnerId().equals(next.item().economicOwnerId()))
                throw new IllegalStateException("workshop tool lost identity or ownership");
            int change = next.item().condition().damage() - last.item().condition().damage();
            if (change > 0) {
                var use = next.lastWork().orElseThrow(() -> new IllegalStateException("unattributed wear"));
                if (!use.use().before().equals(last.item()) || !use.use().after().equals(next.item()) || change != use.use().wear())
                    throw new IllegalStateException("wear did not close against the work receipt");
                worn += change;
                if (firstUse < 0) firstUse = now;
            } else if (change < 0) {
                restored -= change;
                if (firstRepair < 0) firstRepair = now;
            }
            last = next;
        }
    }

    private final TreeMap<SubjectId, Account> tools = new TreeMap<>();

    ToolHistory(List<ExactEquipmentState> declared, ToolCatalog catalog) {
        for (var tool : declared)
            if (tools.putIfAbsent(tool.owner().subject(), new Account(tool, catalog)) != null)
                throw new IllegalArgumentException("duplicate tool opening");
    }

    void observe(Map<SubjectId, ExactEquipmentState> next, long now) {
        if (!tools.keySet().equals(next.keySet())) throw new UnsupportedOperationException("tool cohort changed");
        tools.forEach((key, state) -> state.accept(now, next.get(key)));
    }

    String csv(long boundary) {
        var rows = new StringBuilder("town,id,kind,openingDamage,wear,repaired,closingDamage,maximum,heldTicks,unusableTicks,firstWork,firstRepair,revision,retired,openClaim,maintenanceReserve,openingServiceWear,closingServiceWear,zeroServiceWearTicks\n");
        for (var entry : tools.entrySet()) {
            var account = entry.getValue();
            var end = account.last;
            var initial = account.opening.item();
            var item = end.item();
            if (initial.condition().damage() + account.worn - account.restored != item.condition().damage())
                throw new IllegalStateException("unbalanced machine tool " + entry.getKey());
            long span = boundary - account.previous;
            if (span < 0) throw new IllegalStateException("tool covered less than this window");
            long held = account.held + (end.reservation().isPresent() ? span : 0L);
            long spent = account.spent + (end.currentItem().filter(value -> value.condition().usable()).isEmpty() ? span : 0L);
            rows.append(initial.economicOwnerId().value()).append(',').append(initial.id().value()).append(',')
                    .append(initial.itemKind()).append(',').append(initial.condition().damage()).append(',')
                    .append(account.worn).append(',').append(account.restored).append(',').append(item.condition().damage())
                    .append(',').append(item.condition().maximumDamage()).append(',').append(held).append(',').append(spent)
                    .append(',').append(account.firstUse).append(',').append(account.firstRepair).append(',')
                    .append(end.revision()).append(',').append(end.retired()).append(',').append(end.reservation().isPresent())
                    .append(',').append(account.rule.maintenanceReserve()).append(',').append(account.serviceWear(account.opening))
                    .append(',').append(account.serviceWear(end))
                    .append(',').append(account.noServiceWear + (account.serviceWear(end) == 0 ? span : 0L)).append('\n');
        }
        return rows.toString();
    }
}

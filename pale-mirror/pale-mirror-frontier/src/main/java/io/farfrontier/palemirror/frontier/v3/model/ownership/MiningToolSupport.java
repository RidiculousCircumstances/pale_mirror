package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Derived backing of the original exact-tool promises. A retained worker may
 * use spare wear of an equivalent tool, without reallocating other cuts. */
public final class MiningToolSupport {
    private final Map<SubjectId, ExactItemStack> known = new HashMap<>();
    private final Map<SubjectId, Long> available = new HashMap<>();
    private final Map<MiningProductionWitness.Key, Map<SubjectId, Long>> cuts = new HashMap<>();
    private final Map<SubjectId, Long> required = new HashMap<>();

    public MiningToolSupport(ExtractionOwnerState owner, ResourceStockState stock, FrontierRuleset rules,
            List<ExactEquipmentState> equipment) {
        var requests = MiningProductionRequests.read(stock, owner);
        var relevant = new HashSet<SubjectId>();
        requests.forEach(request -> ((MiningProductionWitness) request.witness()).cuts().values().forEach(cut -> relevant.add(cut.tool())));
        owner.jobs().values().forEach(job -> relevant.add(job.toolClaim().target().subject()));
        var eligible = new HashMap<SubjectId, ExactItemStack>();
        for (var value : equipment) {
            var item = value.lastItem(); known.put(item.id(), item);
            if (!relevant.contains(item.id())) continue;
            if (value.currentItem().isPresent() && item.economicOwnerId().equals(owner.owner().subject())
                    && (item.custody() instanceof InventoryCustody.Actor || item.custody() instanceof InventoryCustody.ContainerSlot slot
                        && stock.sources().containers().containsKey(slot.containerId()))
                    && value.reservation().map(loan -> loan.operation().producer().equals(owner.owner())).orElse(true)) eligible.put(item.id(), item);
        }
        var pending = new HashMap<MiningProductionWitness.Key, SubjectId>();
        var pendingWear = new HashMap<SubjectId, Long>();
        for (var job : owner.jobs().values()) {
            if (job.work().isEmpty() || switch (job.phase()) {
                case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_FACE, WORK, EFFECT, ACKNOWLEDGE -> false;
                default -> true;
            }) continue;
            var work = job.work().orElseThrow(); pending.put(new MiningProductionWitness.Key(work.site(), work.cell()), job.toolClaim().target().subject());
            // The prepared effect already names its actual tool. Project wear
            // only while its before-image is current, never twice after ACK.
            if (work.execution().isPresent()) {
                var use = work.execution().orElseThrow().tool();
                if (use.before().equals(eligible.get(use.before().id()))) eligible.put(use.before().id(), use.after());
            } else pendingWear.merge(job.toolClaim().target().subject(), (long) work.extraction().definition().toolRequirement().wear(), Math::addExact);
        }
        eligible.forEach((id, item) -> available.put(id, Math.max(0L, item.condition().remaining()
                - rules.tools().require(item.itemKind()).maintenanceReserve())));
        pendingWear.forEach((id, wear) -> available.merge(id, -wear, Math::addExact));
        for (var request : requests) {
            var quote = (MiningProductionWitness) request.witness(); var seen = new HashSet<MiningProductionWitness.Key>();
            for (var target : quote.prefix(request.quantity())) {
                if (MiningProductionRequests.produced(target.key(), quote.cuts().get(target.key()), owner, stock)) continue;
                for (var key : target.required()) {
                    var cut = quote.cuts().get(key);
                    if (!seen.add(key) || MiningProductionRequests.produced(key, cut, owner, stock)
                            || MiningProductionRequests.clearedPrerequisite(key, owner)) continue;
                    if (pending.containsKey(key)) { required.putIfAbsent(pending.get(key), 0L); continue; }
                    long wear = cut.material().toolRequirement().wear();
                    cuts.computeIfAbsent(key, ignored -> new HashMap<>()).merge(cut.tool(), wear, Math::addExact);
                    required.merge(cut.tool(), wear, Math::addExact);
                }
            }
        }
    }
    public boolean impaired() { return required.entrySet().stream().anyMatch(entry -> entry.getValue() > available.getOrDefault(entry.getKey(), 0L)); }
    public boolean allows(MiningProductionWitness.Key key, MiningProductionWitness.Cut cut, ExactItemStack held) {
        var quoted = known.get(cut.tool());
        long spend = cut.material().toolRequirement().wear();
        if (quoted == null || !quoted.itemKind().equals(held.itemKind()) || available.getOrDefault(held.id(), 0L) < spend || !cuts.containsKey(key)) return false;
        // Singleton exact-tool pools: a deficit in a lost B must never pay
        // for consuming A's promised wear. Compare each pool independently.
        for (var entry : required.entrySet()) {
            var tool = entry.getKey(); long free = available.getOrDefault(tool, 0L);
            long afterFree = free - (tool.equals(held.id()) ? spend : 0);
            long afterClaim = entry.getValue() - cuts.get(key).getOrDefault(tool, 0L);
            if (Math.max(0, afterClaim - afterFree) > Math.max(0, entry.getValue() - free)) return false;
        }
        return true;
    }
}

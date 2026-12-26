package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode;
import io.farfrontier.palemirror.frontier.v3.model.work.*;
import java.util.*;

/** Declares the cells still open in each field as common work. A farmer who has finished one field keeps the hoe
 * and takes the next offer. Declaring an offer claims no cell; cell selection still admits every single one. */
final class FieldWorkOffers {
    private FieldWorkOffers() { }

    /** The field this farmer should go on to, or nothing when no other field needs these hands and this tool. */
    static Optional<SubjectId> next(CultivationOwnerState state, FrontierRuleset rules, ResourceStockState stock, CultivationJob job,
            ExactEquipmentState tool, ResidentProfile profile, SurfaceAnchor at, boolean harvestDemand, long tick) {
        var choice = rules.labour().commonWork().orElse(null);
        if (choice == null || tool == null || tool.retired() || job.equipment().isEmpty() || job.work().isPresent() || job.stock().isPresent()
                || job.delivery().isPresent() || job.toolRequest().isPresent() || job.release().isPresent()) return Optional.empty();
        var crop = state.fields().declarations().get(job.site()).kind();
        var offers = new ArrayList<WorkOffer>();
        for (var field : state.fields().declarations().values()) {
            if (field.id().equals(job.site()) || !field.settlementId().equals(state.owner().subject())
                    || !FieldEquipment.requirements(field.kind()).serviceable(rules.tools(), tool.item())) continue;
            // Demand was read for the current crop. Another crop is entered only for the soil and seed work it always allows.
            boolean harvest = harvestDemand && field.kind() == crop && CultivationProductionRequests.harvestAvailable(state, stock, field.id());
            offer(state, field, job, tool, at, harvest, choice.fieldShare(), tick).ifPresent(offers::add);
        }
        var farmer = new WorkCandidate(job.actor(), at, Map.of(ResidentWorkKind.AGRICULTURE, 1),
                Map.of(HumanCapability.AGRICULTURE, profile.capability(HumanCapability.AGRICULTURE)), Optional.of(tool.item().itemKind()), Optional.empty(),
                ResidentWalkingPace.read(rules, profile, LocomotionMode.WALK).blocksPerTick());
        return WorkBoard.assign(offers, List.of(farmer), tick, choice).stream().map(value -> value.offer().id()).findFirst();
    }

    private static Optional<WorkOffer> offer(CultivationOwnerState state, ResourceSiteDeclaration field, CultivationJob job, ExactEquipmentState tool,
            SurfaceAnchor at, boolean harvest, int share, long tick) {
        var phase = state.fields().site(field.id()).phase();
        if (phase == ResourceSitePhase.CONFLICT || phase == ResourceSitePhase.DESTROYED || state.pending().isPresent()) return Optional.empty();
        var cycle = state.fields().cycle(field.id());
        var occupied = new HashSet<ResourceFieldLayout.CellId>();
        int farmers = 0;
        for (var other : state.jobs().values()) {
            if (!other.site().equals(field.id()) || other.actor().equals(job.actor()) || leaving(other)) continue;
            farmers++;
            other.work().ifPresent(work -> occupied.add(work.target().cellId()));
        }
        int open = 0;
        SurfaceAnchor nearest = null;
        for (var cell : cycle.layout().cells()) {
            if (occupied.contains(cell.id()) || state.fields().hasPendingCellMutation(field.id(), cell.id())
                    || !FieldWorkDemand.allowed(cycle, cell.id(), harvest)) continue;
            open++;
            if (nearest == null || at.manhattanDistance(cell.workstation()) < at.manhattanDistance(nearest)) nearest = cell.workstation();
        }
        // Every farmer already there has a share of these cells.
        int left = open - farmers * share;
        if (left <= 0) return Optional.empty();
        return Optional.of(new WorkOffer(field.id(), ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, nearest, left, Math.min(left, share),
                Optional.of(new WorkOffer.Tool(tool.item().itemKind(), job.toolReturn().endpoint().station())), OptionalLong.empty(), tick));
    }

    private static boolean leaving(CultivationJob job) {
        return switch (job.phase()) {
            case TO_RETURN_TOOL, RETURN_TOOL, RELEASE_TOOL, CLEARING, RELEASING -> true;
            default -> false;
        };
    }
}

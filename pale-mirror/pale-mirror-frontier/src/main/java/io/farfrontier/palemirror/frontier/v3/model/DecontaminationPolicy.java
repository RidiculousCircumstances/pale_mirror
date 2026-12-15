package io.farfrontier.palemirror.frontier.v3.model;

import java.util.Comparator;
import java.util.Optional;

/** Shared resource identity and read-only eligibility rules for decontamination. */
public final class DecontaminationPolicy {
    public static final String REAGENT = "minecraft:glowstone_dust";
    private DecontaminationPolicy() { }

    public static Optional<StrategicTask> pendingTask(StrategicPlanState plans) {
        return plans.tasks().values().stream().filter(task -> task.kind() == StrategicTaskKind.DECONTAMINATE_INFECTION_CELL
                && task.status() == StrategicTaskStatus.PENDING).min(Comparator.comparing(StrategicTask::id));
    }

    public static boolean nearby(FrontierRuleset ruleset, SettlementStructure facility, InfectionCell cell) {
        BlockPosition position = cell.originAtY(facility.anchor().y());
        long dx = position.x() - facility.anchor().x(), dz = position.z() - facility.anchor().z();
        int radius = ruleset.spatial().decontaminationResponseRadius();
        return dx * dx + dz * dz <= (long) radius * radius;
    }
}

package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Objects;

/** One durable exact-farmer crop receipt: observed in HOT or semantically completed by bounded COLD work. */
public record ResourceSiteHarvestProgressed(SubjectId jobId, int completedCropSlots,
                                            long layoutRevision, ResourceFieldLayout.CellId cellId,
                                            ResourceFieldCycle.WorkOutcome outcome,
                                            ScheduleId coldScheduleId, long coldDueAt) implements FrontierPayload {
    public ResourceSiteHarvestProgressed {
        Objects.requireNonNull(jobId, "resource-site harvest progress job");
        if (!jobId.value().startsWith("job:site-harvest-") || completedCropSlots < 1
                || completedCropSlots > ResourceFieldLayout.MAX_CELLS) {
            throw new IllegalArgumentException("resource-site harvest progress is invalid");
        }
        if (layoutRevision < 1) throw new IllegalArgumentException("resource-site harvest progress has no field layout revision");
        Objects.requireNonNull(cellId, "resource-site harvest progress cell");
        Objects.requireNonNull(outcome, "resource-site harvest progress outcome");
        coldScheduleId = Objects.requireNonNull(coldScheduleId, "resource-site harvest progress COLD schedule");
        if (coldDueAt < 0L) {
            throw new IllegalArgumentException("resource-site harvest progress has invalid COLD schedule evidence");
        }
    }

    @Override public String type() { return "frontier.resource_site_harvest_progressed"; }
}

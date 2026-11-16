package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Mining supplies its meanings to the existing shared recorder. Equipment,
 * cargo, physical motion and resource adoption use their existing producers. */
public final class MiningActivityTrace {
    private MiningActivityTrace() { }
    public static void state(ActivityTrace.Scope scope, ExtractionOwnerState state, long tick) {
        if (!ActivityTrace.enabled(scope)) return;
        ActivityTrace.record(scope, null, "mines", ActivityTrace.Kind.STATE, state.pending().isPresent() ? "LAND_PENDING" : "CURRENT", "", "mines", tick, state.revision(), "",
                Map.of("sources", state.sources().size(), "jobs", state.jobs().size(), "coldSources", state.sources().values().stream().filter(source -> source.surface().filter(MiningSurface::cold).isPresent()).count()));
        for (var job : state.jobs().values()) {
            var facts = new TreeMap<String, Object>(); job.goal().ifPresent(value -> facts.put("goal", value.toString()));
            job.work().ifPresent(work -> { facts.put("source", work.site().value()); facts.put("cell", work.cell()); facts.put("generation", work.sourceRevision()); facts.put("block", work.extraction().definition().before().kind()); });
            ActivityTrace.record(scope, job.admission().successor(), "job", ActivityTrace.Kind.STATE, job.phase().name(), "", "job", tick, state.revision(), "", facts);
            job.work().ifPresent(work -> ActivityTrace.record(scope, job.admission().successor(), "labour", ActivityTrace.Kind.SAMPLE,
                    work.progress().running() ? "RUNNING" : "WAITING", "", "work", tick, state.revision(), "",
                    Map.of("required", work.progress().requiredMilliWork(), "completed", work.progress().completedMilliWork(), "activeUntil", work.progress().activeUntilTick())));
        }
    }
    public static void applied(ActivityTrace.Scope scope, MiningJob job, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        var work = job.work().orElseThrow(); var completion = work.completed().orElseThrow();
        ActivityTrace.record(scope, job.admission().successor(), "mining-effect", ActivityTrace.Kind.EVENT, "EXTRACTED", "OWNER_APPLIED", completion.effect().intent().toString(), job.changedAt(), revision,
                completion.effect().nativeResult().isPresent() ? "HOT" : "COLD", Map.of("source", work.site().value(), "cell", work.cell(), "generation", work.sourceRevision(),
                        "item", completion.output().output().itemKind(), "quantity", completion.output().output().quantity(), "position", work.extraction().target().toString()));
    }
}

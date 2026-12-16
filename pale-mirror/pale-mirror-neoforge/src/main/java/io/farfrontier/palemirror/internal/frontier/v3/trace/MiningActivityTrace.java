package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Mining supplies its meanings to the existing shared recorder. Equipment,
 * cargo, physical motion and resource adoption use their existing producers. */
public final class MiningActivityTrace {
    private MiningActivityTrace() { }
    public static void decision(ActivityTrace.Scope scope, ExtractionOwnerState state, MiningWorkReview.Input input, String result) {
        if (!ActivityTrace.enabled(scope)) return;
        var job = input.expected().or(() -> input.offer()).orElse(null);
        var facts = new TreeMap<String, Object>();
        facts.put("ordinaryWork", input.ordinaryWork()); facts.put("staffing", input.economy().permissions().permits(io.farfrontier.palemirror.frontier.v3.model.ResidentWorkKind.EXTRACTION, input.actor()));
        facts.put("authorityAlive", input.authority().alive()); facts.put("authorityBusy", input.authority().current().isPresent()); facts.put("authorityPending", input.authority().pending().isPresent());
        facts.put("toolPending", input.tool().nativePending()); facts.put("toolRetired", input.tool().retired()); facts.put("toolReserved", input.tool().reservation().isPresent());
        facts.put("toolRevision", input.tool().revision()); facts.put("stockRevision", input.stock().revision()); facts.put("transferUnavailable", input.transferUnavailable());
        facts.put("hasOffer", input.offer().isPresent()); facts.put("arrival", input.arrival().isPresent()); facts.put("coldActor", input.coldActor().isPresent());
        if (job != null) { facts.put("expectedAuthorityGeneration", job.admission().expectedGeneration()); facts.put("authorityGeneration", input.authority().generation()); }
        ActivityTrace.record(scope, job == null ? null : job.admission().successor(), "mining-decision", ActivityTrace.Kind.DECISION, result,
                "ACTUAL_REVIEW_INPUT", input.actor().value(), input.tick(), state.revision(), input.coldActor().isPresent() ? "COLD" : "UNOBSERVED", facts);
    }
    public static void state(ActivityTrace.Scope scope, ExtractionOwnerState state, long tick) {
        if (!ActivityTrace.enabled(scope)) return;
        ActivityTrace.record(scope, null, "mines", ActivityTrace.Kind.STATE, state.pending().isPresent() ? "LAND_PENDING" : "CURRENT", "", "mines", tick, state.revision(), "",
                Map.of("sources", state.sources().size(), "jobs", state.jobs().size(), "coldSources", state.sources().values().stream().filter(source -> source.surface().filter(MiningSurface::cold).isPresent()).count()));
        for (var job : state.jobs().values()) {
            var facts = new TreeMap<String, Object>(); job.goal().ifPresent(value -> facts.put("goal", value.toString()));
            job.work().ifPresent(work -> { facts.put("source", work.site().value()); facts.put("cell", work.cell()); facts.put("targetCell", work.targetCell()); facts.put("generation", work.sourceRevision()); facts.put("block",
                work.extraction().definition().before().kind()); });
            job.work().flatMap(MiningJob.Work::sourceUse).ifPresent(use -> { facts.put("sourceRequest", use.id().value()); facts.put("sourceProcess", use.process()); });
            ActivityTrace.record(scope, job.admission().successor(), "job", ActivityTrace.Kind.STATE, job.phase().name(), "", "job", tick, state.revision(), "", facts);
            job.work().ifPresent(work -> ActivityTrace.record(scope, job.admission().successor(), "labour", ActivityTrace.Kind.SAMPLE,
                    work.progress().running() ? "RUNNING" : "WAITING", "", "work", tick, state.revision(), "",
                    Map.of("required", work.progress().requiredMilliWork(), "completed", work.progress().completedMilliWork(), "activeUntil", work.progress().activeUntilTick())));
        }
    }
    public static void applied(ActivityTrace.Scope scope, MiningJob job, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        var work = job.work().orElseThrow(); var completion = work.completed().orElseThrow();
        var facts = new LinkedHashMap<String, Object>();
        facts.put("workResultKey", completion.result().resultKey());
        facts.put("source", work.site().value()); facts.put("cell", work.cell()); facts.put("targetCell", work.targetCell()); facts.put("generation", work.sourceRevision());
        facts.put("position", work.extraction().target().toString());
        work.sourceUse().ifPresent(use -> { facts.put("sourceRequest", use.id().value()); facts.put("sourceProcess", use.process()); });
        completion.output().ifPresent(output -> { facts.put("item", output.output().itemKind()); facts.put("quantity", output.output().quantity()); facts.put("resourceOperation", output.operation().toString()); facts.put("lot",
            output.part().id().toString()); });
        ActivityTrace.record(scope, job.admission().successor(), "mining-effect", ActivityTrace.Kind.EVENT,
                completion.output().isPresent() ? "EXTRACTED" : "CLEARED", "OWNER_APPLIED", completion.effect().intent().toString(), job.changedAt(), revision,
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners.workMode(completion.effect()), facts);
    }
}

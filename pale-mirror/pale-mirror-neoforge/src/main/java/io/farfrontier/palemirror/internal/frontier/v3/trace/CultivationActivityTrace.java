package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** The field owner supplies field meanings; shared recording knows no farming phases. */
public final class CultivationActivityTrace {
    private CultivationActivityTrace() { }
    public static void state(ActivityTrace.Scope scope, CultivationOwnerState state, long tick) {
        if (!ActivityTrace.enabled(scope)) return;
        ActivityTrace.record(scope, null, "fields", ActivityTrace.Kind.STATE, state.pending().isPresent() ? "LAND_PENDING" : "CURRENT", "", "fields", tick, state.revision(), "",
                Map.of("fields", state.fields().declarations().size(), "jobs", state.jobs().size(), "coldSources", state.surfaces().values().stream().filter(CultivationSurface::cold).count()));
        for (var job : state.jobs().values()) {
            var facts = new TreeMap<String, Object>(); facts.put("site", job.site().value());
            job.goal().ifPresent(value -> facts.put("goal", value.toString()));
            job.work().ifPresent(value -> { facts.put("cell", value.target().cellId().toString()); facts.put("generation", value.target().generation()); facts.put("outcome", value.outcome().name()); });
            ActivityTrace.record(scope, job.admission().successor(), "job", ActivityTrace.Kind.STATE, job.phase().name(), "", "job", tick, state.revision(), "", facts);
            job.work().ifPresent(value -> ActivityTrace.record(scope, job.admission().successor(), "labour", ActivityTrace.Kind.SAMPLE,
                    value.progress().running() ? "RUNNING" : "WAITING", "", "work", tick, state.revision(), "",
                    Map.of("required", value.progress().requiredMilliWork(), "completed", value.progress().completedMilliWork(), "activeUntil", value.progress().activeUntilTick())));
        }
    }
    public static void decision(ActivityTrace.Scope scope, CultivationOwnerState state, CultivationWorkReview.Input input, String result) {
        if (!ActivityTrace.enabled(scope)) return;
        var job = input.expected().or(() -> input.offer()).orElse(null);
        var execution = job == null ? input.authority().current().map(ResidentAuthorityState.Grant::execution).orElse(null) : job.admission().successor();
        String reason = !input.ordinaryWork() ? "ORDINARY_WORK_NOT_PERMITTED" : !input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor()) ? "NO_STAFFING_PERMISSION"
                : input.tool().nativePending() ? "TOOL_PENDING" : input.stock().pending().containsKey(state.owner()) ? "STOCK_PENDING"
                : input.authority().pending().isPresent() ? "AUTHORITY_PENDING" : "REVIEWED";
        ActivityTrace.record(scope, execution, "field-decision", ActivityTrace.Kind.DECISION, result, "INPUT:" + reason, input.actor().value(), input.tick(), state.revision(),
                input.coldActor().isPresent() ? "COLD" : input.arrival().isPresent() ? "HOT" : "UNOBSERVED",
                Map.of("ordinaryWork", input.ordinaryWork(), "staffing", input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor()),
                        "authorityPermits", execution != null && input.authority().permitsActuation(execution), "arrival", input.arrival().isPresent(), "stockRevision", input.stock().revision(),
                        "toolRevision", input.tool().revision(), "transferUnavailable", input.transferUnavailable()));
    }
    public static void applied(ActivityTrace.Scope scope, CultivationJob job, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        var work = job.work().orElseThrow(); var completion = work.completed().orElseThrow();
        ActivityTrace.record(scope, job.admission().successor(), "field-effect", ActivityTrace.Kind.EVENT, work.outcome().name(), "OWNER_APPLIED", work.intent().toString(), job.changedAt(), revision,
                completion.effect().nativeResult().isPresent() ? "HOT" : "COLD", Map.of("site", job.site().value(), "cell", work.target().cellId().toString(),
                        "generation", work.target().generation(), "crop", work.cell().crop().toString(), "outputQuantity", completion.output().map(value -> value.part().quantity()).orElse(0)));
    }
}

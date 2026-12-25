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
                Map.of("fields", state.fields().declarations().size(), "jobs", state.jobs().size(), "coldSources", state.surfaces().values().stream().filter(CultivationSurface::cold).count(), "produced", state.produced()));
        for (var job : state.jobs().values()) {
            var facts = new TreeMap<String, Object>(); facts.put("site", job.site().value()); facts.put("phaseSince", job.changedAt());
            job.goal().ifPresent(value -> facts.put("goal", value.toString()));
            job.stock().ifPresent(use -> facts.put("stockStage", use.request().getClass().getSimpleName()));
            job.delivery().ifPresent(order -> {
                if (order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                    facts.put("load", portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
            });
            job.work().ifPresent(value -> { facts.put("cell", value.target().cellId().toString()); facts.put("generation", value.target().generation()); facts.put("outcome", value.outcome().name());
                value.sourceUse().ifPresent(use -> { facts.put("sourceRequest", use.id().value()); facts.put("sourceProcess", use.process()); }); });
            ActivityTrace.record(scope, job.admission().successor(), "job", ActivityTrace.Kind.STATE, job.phase().name(), "", "job", tick, state.revision(), "", facts);
            job.work().ifPresent(value -> ActivityTrace.record(scope, job.admission().successor(), "labour", ActivityTrace.Kind.SAMPLE,
                    value.progress().running() ? "RUNNING" : "WAITING", "", "work", tick, state.revision(), "",
                    Map.of("required", value.progress().requiredMilliWork(), "completed", value.progress().completedMilliWork(), "activeUntil", value.progress().activeUntilTick(), "evaluatedAt", value.progress().evaluatedAtTick(),
                        "rate", value.progress().ratePermille())));
        }
    }
    public static void decision(ActivityTrace.Scope scope, CultivationOwnerState state, CultivationWorkReview.Input input, String result, java.util.Optional<OwnerAdmissionDecision> admission, Optional<OwnerPreparationOrigin> origin) {
        if (!ActivityTrace.enabled(scope)) return;
        var job = input.expected().or(() -> input.offer()).orElse(null);
        var execution = job == null ? input.authority().current().map(ResidentAuthorityState.Grant::execution).orElse(null) : job.admission().successor();
        String reason = admission.isPresent() ? admission.orElseThrow().reason() : !input.ordinaryWork() ? "ORDINARY_WORK_NOT_PERMITTED" : !input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor()) ? "NO_STAFFING_PERMISSION"
                : input.equipment().filter(ExactEquipmentState::nativePending).isPresent() ? "TOOL_PENDING" : input.stock().pending().containsKey(state.owner()) ? "STOCK_PENDING"
                : input.authority().pending().isPresent() ? "AUTHORITY_PENDING" : "REVIEWED";
        var facts = new TreeMap<String, Object>();
        facts.put("jobPhase", job == null ? "OFFER" : job.phase().name());
        admission.ifPresent(value -> facts.put("admission", OwnerAdmissionTrace.facts(value)));
        origin.ifPresent(value -> {
            facts.put("selectionKey", value.selectionKey()); facts.put("preparationKey", value.attempt().resultKey());
            facts.put("resultKey", "field-admission-review:" + execution);
        });
        input.equipment().ifPresent(value -> facts.put("toolId", value.owner().subject().value()));
        facts.put("equipmentRequired", input.equipment().isPresent());
        if (job != null) facts.put("site", job.site().value());
        facts.put("selectedCell", input.selection().isPresent()); facts.put("returnDestination", input.toolReturn().isPresent());
        facts.put("ordinaryWork", input.ordinaryWork()); facts.put("staffing", input.economy().permissions().permits(ResidentWorkKind.AGRICULTURE, input.actor()));
        facts.put("authorityPermits", execution != null && input.authority().permitsActuation(execution)); facts.put("arrival", input.arrival().isPresent());
        facts.put("stockRevision", input.stock().revision()); input.equipment().ifPresent(value -> facts.put("toolRevision", value.revision())); facts.put("transferUnavailable", input.transferUnavailable());
        var lease = input.stock().access().get(state.owner());
        if (lease != null) facts.put("stockHolder", lease.activity().execution().actorId().value());
        facts.put("stockVisitAvailable", CultivationWorkReview.stockVisitAvailable(state, input.stock()));
        facts.put("bodyTravelling", input.body().travel().isPresent()); facts.put("coldBody", input.coldActor().isPresent());
        facts.put("harvestDemand", input.harvestDemand());
        facts.put("harvestDeliveryQuantity", input.harvestDeliveryQuantity());
        if (job != null && job.work().isPresent()) {
            var work = job.work().orElseThrow(); var surface = state.surfaces().get(job.site());var cycle=state.fields().cycle(job.site());
            // Capture the actual retirement predicates before the owner drops
            // its target. Later staffing and equipment events cannot recover them.
            var cell = work.target().cellId();
            boolean current = work.target().current(cycle);
            facts.put("cell", cell.value());
            facts.put("operation", work.outcome().name());
            facts.put("targetCurrent", current);
            facts.put("cellUnchanged", current && work.before().equals(cycle.cell(cell)));
            facts.put("workAvailable", current && cycle.workAvailable(cell));
            facts.put("sowingIntent", cycle.sowing().cells().contains(cell));
            facts.put("unreachable", input.unreachableTarget().filter(work.target()::equals).isPresent());
            facts.put("atWorkstation", input.body().body().location().supportingSurface().equals(work.cell().workstation()));
            facts.put("coldSource", surface != null && surface.permitsCold(cycle,work.target().cellId()));
            facts.put("nativeSource", surface != null && surface.permitsNative(cycle,work.target().cellId()));
            facts.put("savedCell", surface != null && surface.saved().containsKey(work.target().cellId()));
            var progress = work.progress();
            facts.put("labourComplete", input.tick() >= progress.evaluatedAtTick()
                    && progress.completedAt(input.tick()) == progress.requiredMilliWork());
            facts.put("sourceLoadingColumns", surface == null ? -1 : surface.loading().size());
        }
        ActivityTrace.record(scope, execution, "field-decision", ActivityTrace.Kind.DECISION, result, "INPUT:" + reason, input.actor().value(), input.tick(), state.revision(),
                input.coldActor().isPresent() ? "COLD" : input.arrival().isPresent() ? "HOT" : "UNOBSERVED", facts);
    }
    public static void applied(ActivityTrace.Scope scope, CultivationJob job, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        var work = job.work().orElseThrow(); var completion = work.completed().orElseThrow();
        var facts = new TreeMap<String, Object>();
        facts.put("workResultKey", completion.result().resultKey());
        facts.put("site", job.site().value()); facts.put("cell", work.target().cellId().toString());
        facts.put("generation", work.target().generation()); facts.put("crop", work.cell().crop().toString());
        facts.put("outputQuantity", completion.output().map(value -> value.output().quantity()).orElse(0));
        work.sourceUse().ifPresent(use -> { facts.put("sourceRequest", use.id().value()); facts.put("sourceProcess", use.process()); });
        completion.output().ifPresent(value -> { facts.put("resourceOperation", value.operation().toString()); facts.put("lot", value.part().id().value()); });
        ActivityTrace.record(scope, job.admission().successor(), "field-effect", ActivityTrace.Kind.EVENT, work.outcome().name(), "OWNER_APPLIED", work.intent().toString(), job.changedAt(), revision,
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners.workMode(completion.effect()), facts);
    }
}

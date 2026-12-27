package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Only called by an explicitly requested bounded trace, at the existing100tick cadence. */
final class FrontierV3LabourSampling {
    private FrontierV3LabourSampling() { }
    static void sample(MinecraftServer server, ActivityTrace.Scope scope) {
        var host = FrontierV3PersistentHosts.get(server);
        if (host == null || !ActivityTrace.enabled(scope)) return;
        var bindings = host.diagnosticOwners().orElse(null);
        if (bindings == null) return;
        var activity = bindings.activities().get(scope.settlement());
        var household = activity == null ? null : activity.state().orElse(null);
        long tick = FrontierV3PhysicalWorld.require(server).getGameTime();
        var economy = bindings.economies().get(scope.settlement());
        if (economy != null) economy.planDelivery.get().ifPresent(delivery -> {
            if (!(delivery.condition().dependency() instanceof io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerProductionPlanDependency plan)) return;
            var facts = new TreeMap<String, Object>();
            facts.put("resultKey", plan.resultKey()); facts.put("scope", "PLAN_DELIVERY");
            facts.put("replyReady", delivery.replyReady()); facts.put("uncertain", delivery.uncertain());
            facts.put("failure", delivery.failure());
            ActivityTrace.record(scope, null, "economic-calculation", ActivityTrace.Kind.SAMPLE, delivery.phase(), "OWNER_DELIVERY_OBSERVATION",
                    plan.resultKey(), tick, -1, "OBSERVATION", facts);
        });
        var stock = bindings.resources().get(scope.settlement());
        if (stock != null) stock.state().flatMap(value -> value.allocations().plan()).ifPresent(plan -> {
            for (var request : plan.sourceRequests()) {
                ActivityTrace.record(scope, null, "labour-request", ActivityTrace.Kind.STATE, "RETAINED_PLAN", "STOCK_PROJECTION",
                        request.id().value(), -1, plan.sequence(), "BOOKKEEPING",
                        Map.of("requestKey", request.id().value(), "quantity", request.quantity(), "item", request.witness().item(),
                                "producer", request.witness().producer().subject().value(), "plan", plan.sequence(),
                                "capturedTick", request.witness().capturedAtTick()));
            }
        });
        var residents = host.residents().values().stream()
                .filter(person -> person.declaration().settlementId().equals(scope.settlement())).toList();
        ActivityTrace.record(scope, null, "labour-cohort", ActivityTrace.Kind.STATE, "ROSTER", "REGISTERED_HANDLES", "cohort", tick, -1, "DIAGNOSTIC",
                Map.of("residents", residents.size()));
        for (var resident : residents) {
            var id = resident.declaration().id();
            var authority = resident.authorityView().map(value -> value.state()).orElse(null);
            var body = resident.bodyView().map(value -> value.state()).orElse(null);
            var person = household == null ? null : household.people().get(id);
            String domain = authority == null ? "UNKNOWN" : authority.current().map(value -> value.execution().activityKind().name()).orElse("NO_CURRENT_GRANT");
            var facts = new TreeMap<String, Object>();
            facts.put("resident", id.value()); facts.put("domain", domain); facts.put("authorityKnown", authority != null);
            if (authority != null) {
                authority.lastCompleted().ifPresent(change -> facts.put("transitionKey", change.operation().toString()));
                facts.put("authorityGeneration", authority.generation());
                facts.put("continuations", authority.continuations().stream().map(value -> Map.of(
                        "obligation", value.execution().activityOwnerId().value(), "generation", value.execution().generation())).toList());
            }
            if (body != null) {
                facts.put("position", body.body().location().supportingSurface().toString());
                facts.put("bodyPhase", body.body().recovery().current().values().stream().findFirst().map(value -> value.phase().name()).orElse("COLD"));
            }
            facts.put("pending", authority != null && authority.pending().isPresent());
            facts.put("alive", authority != null && authority.alive());
            facts.put("householdObserved", person != null); facts.put("bodyObserved", body != null);
            facts.put("availabilityBasis", "VACANT_ORDINARY_LIFE_AND_BODY_GATE_NOT_FINAL_WORK_ADMISSION");
            String readiness = "UNOBSERVED";
            Boolean available = null;
            if (authority != null && authority.profile().isPresent() && body != null && person != null) {
                var admission = OrdinaryWorkReadiness.admission(host.diagnosticRules(), household, authority.profile().orElseThrow(), tick);
                readiness = admission.reason().name();
                available = admission.permitted() && authority.alive() && authority.current().isEmpty() && authority.pending().isEmpty()
                        && body.body().location().condition().status() == ActorLifeStatus.ALIVE;
            }
            facts.put("available", available); facts.put("ordinaryReadiness", readiness);
            String phase = "UNKNOWN";
            if (domain.equals("FIELD_HARVEST")) {
                var owner = bindings.cultivations().get(scope.settlement());
                var job = owner == null ? null : owner.state().map(value -> value.jobs().get(id)).orElse(null);
                if (job != null) {
                    phase = job.phase().name();
                    facts.put("jobChangedAt", job.changedAt());
                    job.work().ifPresent(work -> progress(facts, work.intent().toString(), work.progress()));
                    job.work().flatMap(work -> work.sourceUse()).ifPresent(use -> facts.put("requestKey", use.id().value()));
                }
            } else if (domain.equals("FORESTRY")) {
                var owner = bindings.forestries().get(scope.settlement());
                var job = owner == null ? null : owner.state().map(value -> value.jobs().get(id)).orElse(null);
                if (job != null) {
                    phase = job.phase().name();
                    facts.put("jobChangedAt", job.changedAt());
                    job.work().ifPresent(work -> progress(facts, work.felling().tree().toString(), work.progress()));
                    job.planting().ifPresent(planting -> progress(facts, "grove/" + planting.station(), planting.progress()));
                }
            } else if (domain.equals("EXTRACTION")) {
                var owner = bindings.extractions().get(scope.settlement());
                var job = owner == null ? null : owner.state().map(value -> value.jobs().get(id)).orElse(null);
                if (job != null) {
                    phase = job.phase().name();
                    facts.put("jobChangedAt", job.changedAt());
                    job.work().ifPresent(work -> progress(facts, work.site().value() + "/" + work.cell(), work.progress()));
                }
            } else if (domain.equals("COURIER")) {
                var owner = bindings.logistics().get(scope.settlement());
                var job = owner == null ? null : owner.state().map(value -> value.jobs().get(id)).orElse(null);
                if (job != null) {
                    phase = job.phase().name();
                    var state = owner.state().orElseThrow();
                    var execution = job.admission().successor();
                    state.stock().filter(request -> LogisticsOwnerState.access(request).activity().execution().equals(execution))
                            .ifPresent(request -> {
                                var condition = new OwnerStockRequestDependency(request, owner.owner);
                                var registered = owner.continuations.get().stream().filter(observation -> observation.execution().equals(execution)).findFirst();
                                facts.put("stockWaitKey", condition.resultKey());
                                facts.put("stockWaitOwner", request.target().toString());
                                facts.put("stockWaitRegistration", registered.map(value -> value.phase().name()).orElse("NOT_OBSERVED"));
                                stock.state().ifPresent(current -> facts.put("stockResultReady", ResourceStockResponses.ready(current, request, owner.refusedStock())));
                            });
                }
            } else if (domain.equals("MEAL") && person != null) {
                var meal = person.meal().orElse(null);
                if (meal != null) {
                    phase = meal.activity().phase().name();
                    facts.put("jobChangedAt", meal.phaseAt());
                    facts.put("obligationStartedAt", meal.activity().startedAtTick());
                    facts.put("goalRevision", meal.routeRevision());
                    facts.put("stage", meal.stage().name());
                    facts.put("mealConsumed", person.mealsConsumed());
                }
            } else if ((domain.equals("PRODUCTION") || domain.equals("EQUIPMENT_SERVICE")) && person != null) {
                var job = person.production().orElse(null);
                if (job != null) {
                    phase = job.phase().name();
                    facts.put("jobChangedAt", job.changedAt());
                    facts.put("goalRevision", job.transitionSequence());
                    facts.put("stage", job.stage().name());
                }
            }
            facts.put("phase", phase);
            facts.put("jobObserved", !phase.equals("UNKNOWN"));
            if (body != null && authority != null && authority.current().isPresent()) {
                var execution = authority.current().orElseThrow().execution();
                body.travel().filter(value -> value.grant().execution().equals(execution)).ifPresent(travel -> {
                    facts.put("routeArrivalTick", travel.journey().arrivalTick());
                    facts.put("routeDepartedTick", travel.journey().departedAtTick());
                });
            }
            ActivityTrace.record(scope, authority == null ? null : authority.current().map(value -> value.execution()).orElse(null),
                    "labour-resident", ActivityTrace.Kind.STATE, "OBSERVED", "READ_ONLY_OWNER_PUBLICATIONS", id.value(), tick,
                    authority == null ? -1 : authority.generation(), "DIAGNOSTIC", facts);
        }
    }
    private static void progress(Map<String, Object> facts, String key, WorkProgress progress) {
        facts.put("workKey", key);
        facts.put("completedMilliWork", progress.completedMilliWork());
        facts.put("requiredMilliWork", progress.requiredMilliWork());
    }
}

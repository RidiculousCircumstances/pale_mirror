package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Shared authority, equipment and custody observations. No consumer's job state is inspected. */
public final class ActivityTraceOwners {
    private ActivityTraceOwners() { }
    public static void authority(UUID incarnation, ResidentAuthorityState state) {
        if (!ActivityTrace.enabled(incarnation) || state.profile().isEmpty()) return;
        var scope = new ActivityTrace.Scope(incarnation, state.owner().world(), state.profile().orElseThrow().settlementId());
        var execution = state.current().map(ResidentAuthorityState.Grant::execution).orElseGet(() -> state.lastCompleted()
                .filter(ResidentAuthorityChange.Release.class::isInstance).map(ResidentAuthorityChange.Release.class::cast).map(ResidentAuthorityChange.Release::execution).orElse(null));
        ActivityTrace.record(scope, execution, "authority", ActivityTrace.Kind.STATE, !state.alive() ? "DEAD" : state.pending().isPresent() ? "HANDOFF" : state.current().isPresent() ? "ACTIVE" : "RELEASED",
                "", state.owner().subject().value(), -1, state.generation(), "", Map.of("continuations", state.continuations().size()));
    }
    public static void equipment(UUID incarnation, ExactEquipmentState state) {
        if (!ActivityTrace.enabled(incarnation)) return;
        var scope = new ActivityTrace.Scope(incarnation, state.owner().world(), state.lastItem().economicOwnerId());
        var execution = state.reservation().map(value -> value.activity().successor()).orElse(null);
        ActivityTrace.record(scope, execution, "equipment", ActivityTrace.Kind.STATE, state.nativePending() ? "PENDING" : state.retired() ? "RETIRED" : "SETTLED",
                "", state.owner().subject().value(), -1, state.revision(), "", Map.of("custody", state.lastItem().custody().toString(),
                        "item", state.lastItem().itemKind(), "condition", state.lastItem().condition().toString(), "reserved", state.reservation().isPresent()));
    }
    /** Called only after a new accepted stock event was persisted, never on replay or duplicate receipt. */
    public static void stock(ActivityTrace.Scope scope, ResourceStockChange change, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        if (change instanceof ResourceStockChange.Closed closed && closed.observed().request() instanceof ResourceStockChange.Transfer transfer
                && transfer.order() instanceof ActorContainerItemOrder order)
            transfer(scope, transfer.access().activity().execution(), order, "OWNER_CLOSED", closed.observed().outcome().name(), "HOT", revision,
                    closed.operation().toString());
        else if (change instanceof ResourceStockColdChange.Transfer cold)
            transfer(scope, cold.access().activity().execution(), cold.order(), "OWNER_CLOSED", "APPLIED", "COLD", revision, cold.operation().toString());
        else if (change instanceof ResourceExtractionAccrued extraction)
            ActivityTrace.record(scope, extraction.access().activity().execution(), "resource", ActivityTrace.Kind.EVENT, "EXTRACTION_ACCRUED", "APPLIED",
                    extraction.operation().toString(), -1, revision, extraction.effect().nativeResult().isPresent() ? "HOT" : "COLD",
                    Map.of("item", extraction.part().itemKind(), "quantity", extraction.part().quantity(), "account", extraction.account().value()));
        else if (change instanceof ResourceStockChange.Borrow borrow)
            ActivityTrace.record(scope, borrow.activity().execution(), "stock-access", ActivityTrace.Kind.STATE, "BORROWED", "", borrow.client().toString(), -1, revision, "", Map.of());
        else if (change instanceof ResourceStockChange.Release release)
            ActivityTrace.record(scope, release.access().activity().execution(), "stock-access", ActivityTrace.Kind.STATE, "RELEASED", "", release.access().client().toString(), -1, revision, "", Map.of());
    }
    private static void transfer(ActivityTrace.Scope scope, ActorExecutionId execution, ActorContainerItemOrder order,
            String phase, String outcome, String mode, long revision, String reference) {
        int quantity = order.portion() instanceof ActorContainerItemOrder.Portion.Fungible value ? value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() : 0;
        ActivityTrace.record(scope, execution, "transfer", ActivityTrace.Kind.EVENT, phase, outcome, reference, -1, revision, mode,
                Map.of("direction", order.direction().name(), "item", order.portion().itemKind(), "quantity", quantity, "container", order.containerEndpoint().containerId().value()));
    }
}

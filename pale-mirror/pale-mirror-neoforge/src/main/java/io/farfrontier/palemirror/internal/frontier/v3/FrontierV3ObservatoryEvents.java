package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** Confirmed semantic consequences only. Inventory deltas are never production or sales. */
final class FrontierV3ObservatoryEvents {
    record Stock(ResourceStockChange change, ResourceStockState before, long revision, long tick) { }
    record Sale(TradeAgreement agreement, int quantity, long revision, long tick) { }
    private FrontierV3ObservatoryEvents() { }
    // The applied observation debits the stock. By closure an exhausted lot has disappeared.
    static boolean relevant(ResourceStockChange change) {
        return change instanceof ResourceExtractionAccrued || change instanceof StationStockCold || change instanceof ResourceStockColdChange.Consume
                || change instanceof ResourceCargoChange.Export || change instanceof ResourceCargoChange.Import
                || change instanceof ResourceCargoChange.Complete || change instanceof ResourceCargoChange.ReceiveCarried
                || change instanceof ResourceStockColdChange.Transfer transfer && supply(transfer.access(), transfer.order())
                || change instanceof ResourceStockChange.Observed observation && observation.outcome() == ResourceStockChange.Outcome.APPLIED
                    && observation.request() instanceof ResourceStockChange.Transfer transfer && supply(transfer.access(), transfer.order())
                || change instanceof ResourceStockChange.Observed observed && observed.outcome() == ResourceStockChange.Outcome.APPLIED && observed.request() instanceof ResourceStockChange.Consume
                || change instanceof ResourceStockNativeChange.Observed observed && observed.outcome() == ResourceStockChange.Outcome.APPLIED && observed.request().effect() instanceof StationStockNative;
    }
    static List<Map<String, Object>> stock(Stock event) {
        var change = event.change(); var rows = new ArrayList<Map<String, Object>>(); var town = change.target().subject();
        String id = change.target() + "/" + change.operation();
        if (change instanceof ResourceExtractionAccrued extraction) flow(rows, id, event, town, extraction.output().itemKind(), "EXTRACTION", extraction.output().quantity());
        else if (change instanceof ResourceCargoChange.Export export)
            cargo(rows, id, event, town, export.permit(), "CARGO_EXPORT");
        else if (change instanceof ResourceCargoChange.Import imported)
            cargo(rows, id, event, town, imported.permit(), "CARGO_IMPORT");
        else if (change instanceof ResourceCargoChange.Complete receipt)
            cargo(rows, id, event, town, receipt.permit(), "CARGO_RECEIVED");
        else if (change instanceof ResourceCargoChange.ReceiveCarried receipt)
            cargo(rows, id, event, town, receipt.permit(), "CARGO_RECEIVED_CARRIED");
        else if (change instanceof ResourceStockColdChange.Transfer transfer && supply(transfer.access(), transfer.order()))
            supply(rows, id, event, town, transfer.access(), transfer.order());
        else if (change instanceof ResourceStockChange.Observed observed && observed.outcome() == ResourceStockChange.Outcome.APPLIED
                && observed.request() instanceof ResourceStockChange.Transfer transfer && supply(transfer.access(), transfer.order()))
            supply(rows, id, event, town, transfer.access(), transfer.order());
        else if (change instanceof ResourceStockColdChange.Consume consume) inputs(rows, id, event, town, consume.lots(), consumption(consume.access()));
        else if (change instanceof ResourceStockChange.Observed observed && observed.outcome() == ResourceStockChange.Outcome.APPLIED
                && observed.request() instanceof ResourceStockChange.Consume consume) inputs(rows, id, event, town, consume.lots(), consumption(consume.access()));
        else {
            var use = change instanceof StationStockCold cold ? cold.use()
                    : change instanceof ResourceStockNativeChange.Observed observed && observed.outcome() == ResourceStockChange.Outcome.APPLIED
                        && observed.request().effect() instanceof StationStockNative nativeUse ? nativeUse.use() : null;
            if (use != null) {
                inputs(rows, id, event, town, use.lots(), use instanceof StationStockUse.Fuel ? "FUEL" : "PRODUCTION_INPUT");
                if (use instanceof StationStockUse.Recipe recipe) flow(rows, id, event, town, recipe.output().itemKind(), "PRODUCTION_OUTPUT", recipe.output().quantity());
                else if (use instanceof StationStockUse.Manufacture manufacture) flow(rows, id, event, town, manufacture.output().itemKind(), "PRODUCTION_OUTPUT", 1);
                // Repair consumes materials; it never manufactures a replacement tool.
            }
        }
        return List.copyOf(rows);
    }
    private static boolean supply(ResourceStockChange.Borrow access, ActorResourceItemOrder order) {
        return access.economicUse().isPresent() && order.direction() == ActorContainerItemOrder.Direction.PLACE;
    }
    private static void supply(List<Map<String, Object>> rows, String id, Stock event, SubjectId town,
            ResourceStockChange.Borrow access, ActorResourceItemOrder order) {
        var use = access.economicUse().orElseThrow();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        flow(rows, id + "/use:" + use.step().value(), event, town, portion.itemKind(), "LOCAL_SUPPLY", portion.quantity());
    }
    private static void cargo(List<Map<String, Object>> rows, String id, Stock event, SubjectId town,
            ResourceCargoPermit permit, String category) {
        flow(rows, id + "/parcel:" + permit.delivery().value(), event, town, permit.claim().itemKind(), category, permit.claim().quantity());
    }
    private static void inputs(List<Map<String, Object>> rows, String id, Stock event, SubjectId town, Map<SubjectId, Integer> lots, String category) {
        var totals = new TreeMap<String, Integer>();
        lots.forEach((lot, quantity) -> {
            var source = event.before().resources().lots().get(lot);
            if (source == null) throw new IllegalArgumentException("confirmed analytics input has no retained preimage lot");
            totals.merge(source.itemKind(), quantity, Math::addExact);
        });
        totals.forEach((kind, quantity) -> flow(rows, id, event, town, kind, category, quantity));
    }
    private static String consumption(ResourceStockChange.Borrow access) {
        return switch (access.activity().execution().activityKind()) {
            case MEAL -> "MEAL";
            case CLINICAL_CARE, MEDICAL_TREATMENT -> "MEDICINE";
            case GUARD -> "AMMUNITION";
            default -> "CONSUMPTION";
        };
    }
    private static void flow(List<Map<String, Object>> rows, String id, Stock event, SubjectId town, String item, String category, int quantity) {
        rows.add(row("id", id + "/" + category + "/" + item, "kind", "flow", "tick", event.tick(), "revision", event.revision(),
                "town", town, "item", item, "category", category, "quantity", quantity));
    }
    static Map<String, Object> transport(TransportOwnerState state, TransportJob job, String phase, long tick) {
        var manifest = job.cargo().stream().map(permit -> row("delivery", permit.delivery(), "carrier", permit.actor(),
                "item", permit.claim().itemKind(), "quantity", permit.claim().quantity(), "source", permit.source().subject(),
                "destination", permit.destination().subject(), "cargoAccount", permit.cargoAccount())).toList();
        var participants = job.group().members().stream().map(member -> row("actor", member.actorId(), "role", member.role().name(),
                "generation", job.grant(member.actorId()).execution().generation(), "releaseRequested", job.releases().containsKey(member.actorId()))).toList();
        return row("id", "transport:" + state.owner() + ":" + job.id().value() + ":" + state.revision(), "kind", "transport",
                "tick", tick, "revision", state.revision(), "town", state.owner().subject(), "mission", job.id(), "phase", phase,
                "evidence", row("request", job.requestId(), "requester", job.requester().subject(), "phase", phase, "groupPhase", job.group().phase().name(),
                        "transition", job.transition(), "roster", participants, "manifest", manifest, "itemCursor", job.item(),
                        "provisionQuantity", job.provisions().foodToLoad(), "plannedDurationTicks", job.provisions().durationTicks(),
                        "asset", job.asset().map(asset -> asset.actorId().value()).orElse(""),
                        "assetReserved", job.asset().filter(asset -> state.assets().get(asset.actorId()).missionId().filter(job.id()::equals).isPresent()).isPresent()));
    }
    static Map<String, Object> sale(Sale event) {
        var deal = event.agreement();
        return row("id", "paid:" + deal.id(), "kind", "sale", "tick", event.tick(), "revision", event.revision(),
                "seller", deal.seller().subject(), "buyer", deal.buyer().subject(), "item", deal.item(), "quantity", event.quantity(),
                "goodsUnitRaw", deal.unitPrice().raw(), "deliveryUnitRaw", 0L);
        // transportCost is an estimate used by trade policy, not an independently paid delivery invoice.
    }
}

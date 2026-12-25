import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;

import java.nio.file.*;
import java.util.*;

/** Read the existing, validated material witnesses of explicitly selected accepted plans. */
final class MaterialProgrammeProjection {
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    public static void main(String[] args) throws Exception {
        if (args.length < 3) throw new IllegalArgumentException("journal-events.tsv output.jsonl settlement:ID=planSequence ...");
        var wanted = new TreeSet<>(Arrays.asList(args).subList(2, args.length));
        if (wanted.size() > 64) throw new IllegalArgumentException("select at most 64 captured plans");
        try (var rows = Files.lines(Path.of(args[0])); var output = Files.newBufferedWriter(Path.of(args[1]), StandardOpenOption.CREATE_NEW)) {
            for (String row : (Iterable<String>) rows::iterator) {
                if (!row.startsWith("fungible-stock-")) continue;
                var fields = row.split("\t", -1);
                var change = ResourceStockCodec.event(HexFormat.of().parseHex(fields[3]));
                if (!(change instanceof ResourceAllocationChanged allocation)) continue;
                var plan = allocation.plan(); var key = plan.owner().subject().value() + '=' + plan.sequence();
                if (!wanted.remove(key)) continue;
                var result = base(plan, fields);
                if (plan.materialProgramme().isPresent()) {
                    result.put("status", "CHECKED_WITNESS");
                    result.put("programme", programme(plan.materialProgramme().orElseThrow()));
                } else result.put("status", "UNAVAILABLE_WITNESS");
                output.write(JSON.toJson(result)); output.newLine();
                if (wanted.isEmpty()) break;
            }
            for (String key : wanted) {
                output.write(JSON.toJson(Map.of("key", key, "status", "NOT_IN_CAPTURE"))); output.newLine();
            }
        }
    }
    private static Map<String, Object> base(SettlementProductionPlan plan, String[] fields) {
        return map("key", plan.owner().subject().value() + '=' + plan.sequence(), "town", plan.owner().subject().value(),
                "ownerReceipt", fields[0], "receiptSequence", Long.parseLong(fields[1]), "observedAt", fields[2],
                "plan", plan.sequence(), "targets", plan.targets(), "rawShortfalls", plan.shortfalls(),
                "steps", plan.steps().stream().map(step -> map("id", step.id().value(), "producer", step.producer().toString(),
                        "phase", step.phase().name(), "recipe", step.recipe().value(), "materials", step.materials(), "fuels", step.fuels(),
                        "heat", step.heat(), "input", step.input().toString(), "fuelPort", step.fuelPort().map(Object::toString).orElse(null))).toList());
    }
    private static Map<String, Object> programme(ProductionMaterialProgramme programme) {
        var witness = programme.witness();
        var producers = new TreeMap<String, Object>();
        programme.producers().forEach((id, producer) -> producers.put(id, switch (producer) {
            case ProductionMaterialProgramme.Source source -> map("kind", "SOURCE", "use", source.use().toString(),
                    "continuations", source.continuations().stream().map(Object::toString).sorted().toList());
            case ProductionMaterialProgramme.Station station -> map("kind", "STATION", "station", station.station().value(),
                    "recipe", station.recipe(), "maintenanceTarget", station.maintenanceTarget().map(Object::toString).orElse(null),
                    "continuingOutput", station.continuing().map(value -> value.output().value()).orElse(null));
            case ProductionMaterialProgramme.Unbound unbound -> map("kind", "UNBOUND", "reason", unbound.reason());
        }));
        return map("capturedAt", programme.capturedAtTick(), "query", programme.query().orElse(null),
                "invocation", witness.invocation(), "producers", producers,
                "events", witness.events().stream().map(MaterialProgrammeProjection::event).toList(),
                "supplies", witness.supplies().stream().map(MaterialProgrammeProjection::supply).toList(),
                "requirements", witness.requirements().stream().map(MaterialProgrammeProjection::requirement).toList(),
                "transfers", witness.transfers(),
                "heat", witness.heat().stream().map(value -> map("predecessor", value.predecessor().orElse(null),
                        "consumer", value.consumer(), "scope", value.scope(), "sourceHeat", value.sourceHeat(), "quantity", value.quantity(),
                        "availableAt", value.availableAt(), "neededAt", value.neededAt())).toList(),
                "unboundArrivals", programme.unboundArrivals(), "balance", witness.balance());
    }
    private static Map<String, Object> event(ProductionMaterialWitness.Event value) {
        return map("id", value.id(), "process", value.process(), "scope", value.scope().orElse(null), "heatScope", value.heatScope().orElse(null),
                "product", value.product(), "batches", value.batches(), "output", value.output(), "rank", value.rank(),
                "startsAt", value.startsAt(), "releasedAt", value.releasedAt());
    }
    private static Map<String, Object> supply(ProductionMaterialWitness.Supply value) {
        return map("origin", value.origin().name(), "item", value.item(), "capturedQuantity", value.capturedQuantity(),
                "availableAt", value.availableAt(), "event", value.event().orElse(null), "scope", value.scope().orElse(null));
    }
    private static Map<String, Object> requirement(ProductionMaterialWitness.Requirement value) {
        return map("use", value.use().name(), "item", value.item(), "quantity", value.quantity(), "neededAt", value.neededAt(),
                "event", value.event().orElse(null), "scope", value.scope().orElse(null));
    }
    private static Map<String, Object> map(Object... entries) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < entries.length; i += 2) result.put((String) entries[i], entries[i + 1]);
        return result;
    }
}

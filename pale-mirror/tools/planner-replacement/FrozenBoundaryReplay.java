import com.google.gson.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningEvidence;
import java.nio.file.*;
import java.util.*;

/** Exact boundary comparison even when a packet's later manifest/output was lost. */
public final class FrozenBoundaryReplay {
    public static void main(String[] args) throws Exception {
        var file = Path.of(args[0]);
        var input = ProductionChoiceJson.read(file);
        var retained = new HashSet<String>();
        collect(ProductionChoiceJson.JSON.toJsonTree(input.query()), retained);
        var rows = new ArrayList<Map<String, Object>>();
        for (int index = 1; index < args.length; index++) {
            var recorded = JsonParser.parseString(Files.readString(Path.of(args[index]))).getAsJsonObject();
            var replay = ProductionPlanningEvidence.replay(input.query(), input.workLimit(), Math.max(1, recorded.get("step").getAsInt()));
            var expected = ProductionChoiceJson.JSON.fromJson(recorded.get("result"), ProductionPlanningEvidence.resultType(input.kind()));
            rows.add(Map.of("file", Path.of(args[index]).getFileName().toString(), "step", recorded.get("step").getAsInt(),
                    "matched", ProductionChoiceJson.semantic(expected, retained).equals(ProductionChoiceJson.semantic(replay.result(), retained))
                            && replay.complete() == recorded.get("complete").getAsBoolean()));
        }
        System.out.println(ProductionChoiceJson.JSON.toJson(rows));
    }
    private static void collect(JsonElement value, Set<String> into) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) into.add(value.getAsString());
        else if (value.isJsonArray()) value.getAsJsonArray().forEach(child -> collect(child, into));
        else if (value.isJsonObject()) value.getAsJsonObject().entrySet().forEach(entry -> collect(entry.getValue(), into));
    }
}

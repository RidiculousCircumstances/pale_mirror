package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.Map;
import net.minecraft.client.Minecraft;
import io.farfrontier.palemirror.PaleMirrorMod;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3TestPilotClient.diagnostics;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3TestPilotClient.fresh;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3TestPilotClient.diagnosticWaitRequestNanos;
import io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3TestPilotClient.DiagnosticIdentity;

/** Read-only, unique semantic selection. Binding changes only the local pilot script. */
final class FrontierV3PilotSubjectBinding {
    static boolean sample(Minecraft minecraft, JsonObject action, com.google.gson.JsonArray setup, com.google.gson.JsonArray actions, com.google.gson.JsonArray frames) {
        String source = action.get("sourceActor").getAsString();
        var roster = diagnostics.get(new DiagnosticIdentity("actor", source));
        var candidates = new java.util.TreeMap<String, JsonObject>();
        if (fresh(roster) && roster.value().has("homeGuardRoster")) {
            for (var member : roster.value().getAsJsonArray("homeGuardRoster")) {
                String id = member.getAsJsonObject().get("actor").getAsString();
                var current = diagnostics.get(new DiagnosticIdentity("actor", id));
                if (fresh(current)) candidates.put(id, current.value());
            }
            String selected = FrontierV3PilotSubjectBinding.select(roster.value(), candidates, action.getAsJsonObject("expect"));
            if (selected != null) {
                var receipt = new JsonObject(); String previous = action.get("templateActor").getAsString();
                receipt.addProperty("templateActor", previous); receipt.addProperty("actorId", selected);
                receipt.add("observed", candidates.get(selected)); receipt.add("roster", roster.value().get("homeGuardRoster"));
                PaleMirrorMod.LOGGER.info("PMV3_PILOT_SUBJECT_BOUND {}", receipt);
                FrontierV3PilotSubjectBinding.bind(setup, previous, selected);
                FrontierV3PilotSubjectBinding.bind(actions, previous, selected);
                FrontierV3PilotSubjectBinding.bind(frames, previous, selected);
                return true;
            }
        }
        if (System.nanoTime() - diagnosticWaitRequestNanos >= 1_000_000_000L) {
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect actor " + source);
            if (fresh(roster) && roster.value().has("homeGuardRoster")) {
                for (var member : roster.value().getAsJsonArray("homeGuardRoster"))
                    minecraft.player.connection.sendCommand("pale_mirror v3 inspect actor " + member.getAsJsonObject().get("actor").getAsString());
            }
            diagnosticWaitRequestNanos = System.nanoTime();
        }
        if (FrontierV3TestPilotClient.elapsedWallMillis() >= action.get("timeoutMs").getAsLong()) throw new IllegalStateException("combat subject readiness failed expected=" + action.get("expect")
                + " roster=" + (roster == null ? "UNOBSERVED" : roster.value()) + " candidates=" + candidates);
        return false;
    }
    static String select(JsonObject source, Map<String, JsonObject> observed, JsonObject expected) {
        if (!source.has("homeGuardRosterTruncated") || source.get("homeGuardRosterTruncated").getAsBoolean())
            throw new IllegalStateException("combat subject roster is absent or truncated: " + source);
        var roster = source.getAsJsonArray("homeGuardRoster");
        if (roster == null || roster.size() > 16) throw new IllegalStateException("combat subject roster is invalid");
        var ids = new java.util.HashSet<String>();
        for (var row : roster) {
            String id = row.getAsJsonObject().get("actor").getAsString();
            if (!id.matches("resident:[a-z0-9_-]+") || !ids.add(id))
                throw new IllegalStateException("invalid or duplicate roster subject: " + id);
        }
        // An unread candidate must not make an ambiguous selection look unique.
        if (!observed.keySet().containsAll(ids)) return null;
        var matches = ids.stream().filter(id -> id.equals(observed.get(id).get("id").getAsString())
                && FrontierV3PilotDiagnosticMatcher.matches(observed.get(id), expected)).sorted().toList();
        if (matches.size() > 1) throw new IllegalStateException("ambiguous combat subject: " + matches);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    static void bind(JsonElement value, String previous, String selected) {
        if (value.isJsonObject()) {
            var object = value.getAsJsonObject();
            for (String key : java.util.List.copyOf(object.keySet())) {
                var child = object.get(key);
                if (exact(child, previous)) object.addProperty(key, selected); else bind(child, previous, selected);
            }
        } else if (value.isJsonArray()) {
            var array = value.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                var child = array.get(i);
                if (exact(child, previous)) array.set(i, new JsonPrimitive(selected)); else bind(child, previous, selected);
            }
        }
    }
    private static boolean exact(JsonElement value, String previous) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().equals(previous);
    }
    private FrontierV3PilotSubjectBinding() { }
}

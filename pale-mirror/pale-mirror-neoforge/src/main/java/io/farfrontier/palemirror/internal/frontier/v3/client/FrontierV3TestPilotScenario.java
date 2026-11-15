package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3DiagnosticView;

import java.util.Set;

/** Strict, side-effect-free schema boundary shared by the visible client pilot and unit tests. */
final class FrontierV3TestPilotScenario {
    private static final Set<String> ACTION_TYPES = Set.of(
            "destroy_equipment_carrier", "attempt_player_drop", "exercise_ranged_cover", "bind_combat_actor", "wait", "wait_until_block", "wait_until_player_health", "wait_until_diagnostic", "wait_until_harvest_result", "observe_harvest_semantics",
            "assert_complete_resource_site", "fast_forward", "fast_forward_to_instant",
            "release_fast_forward_hold", "command", "inspect", "inspect_client_chunks", "look", "look_nearest_entity",
            "visit_nearest_entity", "walk", "break", "place", "use_item_on", "assert_fixture", "visit", "assert_visible_block", "assert_visible_board",
            "observe_entity_motion", "observe_settlement_population", "open_container", "quick_move_from_inventory",
            "quick_move_from_container", "split_move_from_container", "move_within_container", "click_menu_button", "close_container",
            "wait_until_container_item", "interact_board", "interact_nearest_entity", "attack_nearest_entity", "assert_visible_entity");
    record Parsed(JsonArray setup, JsonArray actions, JsonArray frames) {
        int setupCount() { return setup.size(); }
        int actionCount() { return actions.size(); }
    }

    private FrontierV3TestPilotScenario() { }

    static Parsed parse(String source) {
        JsonElement parsed = JsonParser.parseString(source);
        if (!parsed.isJsonObject()) throw new IllegalArgumentException("test-pilot scenario must be an object");
        JsonObject root = parsed.getAsJsonObject();
        if (!root.has("schema") || root.get("schema").getAsInt() != 1) {
            throw new IllegalArgumentException("expected test-pilot scenario schema 1");
        }
        JsonArray setup = array(root, "setup", true);
        JsonArray actions = array(root, "actions", false);
        JsonArray frames = array(root, "frames", true);
        java.util.Set<String> causalMilestones = new java.util.HashSet<>();
        validate(setup, "setup", causalMilestones); validate(actions, "actions", causalMilestones);
        validateFrames(frames, actions.size());
        return new Parsed(setup, actions, frames);
    }

    private static JsonArray array(JsonObject root, String name, boolean optional) {
        if (!root.has(name)) {
            if (optional) return new JsonArray();
            throw new IllegalArgumentException("scenario lacks " + name + " array");
        }
        if (!root.get(name).isJsonArray()) throw new IllegalArgumentException(name + " must be an array");
        return root.getAsJsonArray(name);
    }

    private static void validate(JsonArray actions, String section, java.util.Set<String> causalMilestones) {
        for (int index = 0; index < actions.size(); index++) {
            JsonElement element = actions.get(index);
            if (!element.isJsonObject() || !element.getAsJsonObject().has("type")) {
                throw new IllegalArgumentException(section + " action " + index + " lacks type");
            }
            String type = element.getAsJsonObject().get("type").getAsString();
            if (!ACTION_TYPES.contains(type)) throw new IllegalArgumentException("unsupported test-pilot action: " + type);
            JsonObject action = element.getAsJsonObject();
            if (!validCausalMilestone(action, causalMilestones) || (type.equals("release_fast_forward_hold") && action.size() != 1) ||
                    (type.equals("command") && !validCommand(action,section)) ||
                    (type.equals("visit") && !validVisit(action)) ||
                    (type.equals("visit_nearest_entity") && !validLookNearestEntity(action)) ||
                    (type.equals("inspect") && !validDiagnosticIdentity(action)) ||
                    (type.equals("inspect_client_chunks") && (!wholeWithin(action, "radius", 0, 7)
                            || !action.has("id") || !action.get("id").isJsonPrimitive()
                            || !action.get("id").getAsJsonPrimitive().isString()
                            || !action.get("id").getAsString().matches("[a-zA-Z0-9_-]{1,64}"))) ||
                    (type.equals("wait_until_diagnostic") && (!validDiagnosticIdentity(action) || !action.has("expect")
                            || !action.get("expect").isJsonObject() || !boundedDiagnosticWait(action) || !validOptionalIncreasePath(action)
                            || !validOptionalDiagnosticPollInterval(action))) ||
                    (type.equals("wait_until_player_health") && !validPlayerHealth(action)) ||
                    (type.equals("wait_until_container_item") && !validContainerItem(action)) ||
                    (type.equals("wait_until_harvest_result") && !validHarvestResult(action)) ||
                    (type.equals("observe_harvest_semantics") && !validHarvestSemanticsObservation(action)) ||
                    (type.equals("assert_complete_resource_site") && !validCompleteResourceSite(action)) ||
                    (type.equals("exercise_ranged_cover") && (!section.equals("actions") || !positiveTimeout(action, 60_000L)
                            || !action.has("workerId") || !action.get("workerId").isJsonPrimitive()
                            || !action.get("workerId").getAsString().matches("resident:[a-z0-9_-]+"))) ||
                    (type.equals("bind_combat_actor") && (!section.equals("setup") || !validSubjectBinding(action))) ||
                    (type.equals("assert_fixture") && !validFixture(action)) ||
                    (type.equals("assert_visible_block") && (!resolvablePosition(action, "position") || !timeout(action, 120_000L))) ||
                    (type.equals("assert_visible_board") && !validVisibleBoard(action)) ||
                    (type.equals("assert_visible_entity") && !validVisibleEntity(action)) ||
                    (type.equals("observe_entity_motion") && !validMotionObservation(action)) ||
                    (type.equals("observe_settlement_population") && !validPopulationObservation(action)) ||
                    (type.equals("look_nearest_entity") && !validLookNearestEntity(action)) ||
                    (type.equals("interact_board") && !validBoardInteraction(action)) ||
                    (type.equals("interact_nearest_entity") && !validEntityInteraction(action)) ||
                    (type.equals("attack_nearest_entity") && !validEntityAttack(action)) ||
                    (type.equals("fast_forward") && !validRelativeFastForward(action)) ||
                    (type.equals("fast_forward_to_instant") && (!wholeTarget(action) || !positiveTimeout(action, 180_000L))) ||
                    (type.equals("open_container") && (!resolvablePosition(action, "position") || !timeout(action, 120_000L))) ||
                    (type.equals("click_menu_button") && !wholeWithin(action, "button", 0, 255)) ||
                    (type.equals("close_container") && action.keySet().stream()
                            .anyMatch(key -> !key.equals("type") && !key.equals("causalMilestone"))) ||
                    (type.equals("place") && (!placePosition(action) || !itemKind(action) || !timeout(action, 120_000L))) ||
                    (type.equals("use_item_on") && (!resolvablePosition(action, "position") || !itemKind(action)
                            || !wholeWithin(action, "uses", 1, 32) || !timeout(action, 120_000L) || !validUseObservation(action))) ||
                    ((type.equals("quick_move_from_inventory") || type.equals("quick_move_from_container")) && !validQuickMove(action)) ||
                    (type.equals("split_move_from_container") && !validSplitMove(action)) ||
                    (type.equals("move_within_container") && !validContainerReorder(action)) ||
                    (type.equals("destroy_equipment_carrier") && (!requiredId(action,"workerId","resident:")
                        || action.has("crossChunk") && (!action.get("crossChunk").isJsonPrimitive() || !action.get("crossChunk").getAsJsonPrimitive().isBoolean()))) ||
                    (type.equals("attempt_player_drop") && !(itemKind(action) && positiveStackCount(action,"count")
                        && action.has("mode") && Set.of("hotbar","slot","cursor").contains(action.get("mode").getAsString()))) ||
                    (type.equals("look") && !resolvablePosition(action, action.has("at") ? "at" : "position")) ||
                    (type.equals("walk") && (!position(action) || action.has("jump") && (!action.get("jump").isJsonPrimitive() || !action.get("jump").getAsJsonPrimitive().isBoolean()))) ||
                    (type.equals("break") && (!resolvablePosition(action, "position")
                            || action.has("holdTicks") && !wholeWithin(action, "holdTicks", 1, 5))) ||
                    (type.equals("wait_until_block") && !resolvablePosition(action, "position"))) {
                throw new IllegalArgumentException(section + " action " + index + " lacks required position/command");
            }
        }
    }

    private static boolean validCommand(JsonObject action,String section) {
        if(!action.has("command") || !action.get("command").isJsonPrimitive() || !action.get("command").getAsJsonPrimitive().isString())return false;
        var command=action.get("command").getAsString();
        boolean nativeInput=action.has("nativeInput") && action.get("nativeInput").isJsonPrimitive()
                && action.get("nativeInput").getAsJsonPrimitive().isBoolean() && action.get("nativeInput").getAsBoolean();
        boolean playerInput=nativeInput && command.length()<=512 && (command.matches("/gamemode (creative|spectator|survival|adventure)")
                || command.matches("/give @s [a-z0-9_.-]+:[a-z0-9_./-]+ [1-9][0-9]{0,3}")
                || command.matches("/item replace entity @s weapon[.]mainhand with [a-z0-9_.-]+:[a-z0-9_./-]+ ([1-9]|[1-5][0-9]|6[0-4])"));
        if(action.has("nativeInput") && !playerInput)return false;
        return section.equals("setup")?command.startsWith("/"):playerInput || command.matches(
                "/pale_mirror v3 building ((export|set|point|equipment|validate|preview|overlay)|layout (export|move|street|connect|validate|overview|overlay|preview)) [^\r\n]+");
    }

    /**
     * Most read-only diagnostic waits remain capped at five minutes.  A field maturation
     * admission may use ten minutes only when its exact growth stage must advance from the fresh
     * baseline diagnostic; that preserves a typed liveness oracle instead of hiding a stall.
     */
    private static boolean validPlayerHealth(JsonObject action) {
        if(!timeout(action,120_000L) || !action.has("minimum") && !action.has("maximum") && !action.has("minimumFrom") && !action.has("belowFrom"))return false;
        for(var key:java.util.List.of("captureAs","minimumFrom","belowFrom")) if(action.has(key)) {
            var value=action.get(key);
            if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                    || !value.getAsString().matches("[a-zA-Z][a-zA-Z0-9_-]{0,63}"))return false;
        }
        for(var key:java.util.List.of("minimum","maximum")) if(action.has(key)) {
            var value=action.get(key);
            if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !Double.isFinite(value.getAsDouble())
                    || value.getAsDouble()<0 || value.getAsDouble()>1024)return false;
        }
        return (!action.has("minimum") || !action.has("maximum") || action.get("minimum").getAsDouble()<=action.get("maximum").getAsDouble())
                && (!action.has("minimumFrom") || !action.has("belowFrom") || !action.get("minimumFrom").equals(action.get("belowFrom")));
    }
    private static boolean boundedDiagnosticWait(JsonObject action) {
        if (timeout(action, 300_000L)) return true;
        if (!timeout(action, 600_000L) || !action.has("view") || !action.has("id") || !action.has("expect")
                || !action.has("requireIncreaseAt")) return false;
        if (!action.get("view").isJsonPrimitive() || !action.get("id").isJsonPrimitive()
                || !action.get("requireIncreaseAt").isJsonPrimitive()) return false;
        if (!action.get("view").getAsString().equals("site")
                || !action.get("id").getAsString().matches("site:[1-9][0-9]*-wheat-field")
                || !action.get("requireIncreaseAt").getAsString().equals("growthStage")) return false;
        JsonObject expected = action.getAsJsonObject("expect");
        return expected.has("phase") && expected.get("phase").isJsonPrimitive()
                && expected.get("phase").getAsString().equals("HARVESTING")
                && expected.has("growthEpoch") && expected.get("growthEpoch").isJsonPrimitive()
                && expected.get("growthEpoch").getAsLong() > 0L;
    }

    private static boolean validRelativeFastForward(JsonObject action) {
        if (!wholeTicks(action, 24_000L) || !positiveTimeout(action, 180_000L)) return false;
        if (!action.has("expectTerminalStatus")) return !action.has("expectReasonContains");
        String status = action.get("expectTerminalStatus").getAsString();
        if (!Set.of("COMPLETED", "REJECTED").contains(status)) return false;
        return !action.has("expectReasonContains") || status.equals("REJECTED")
                && action.get("expectReasonContains").isJsonPrimitive() && !action.get("expectReasonContains").getAsString().isBlank();
    }

    private static boolean validCausalMilestone(JsonObject action, java.util.Set<String> values) {
        if (!action.has("causalMilestone")) return true;
        if (!action.get("causalMilestone").isJsonPrimitive()) return false;
        String value = action.get("causalMilestone").getAsString();
        return value.matches("[a-z][a-z0-9_]{0,63}") && values.add(value);
    }

    /**
     * A visual frame is a test-only presentation barrier, not an action.  It
     * owns no world mutation and defaults to the clean player-eye profile so
     * an incidental command/chat/HUD overlay cannot contaminate evidence.
     */
    private static void validateFrames(JsonArray frames, int actionCount) {
        java.util.Set<Integer> seenAfter = new java.util.HashSet<>();
        java.util.Set<String> seenNames = new java.util.HashSet<>();
        for (JsonElement element : frames) {
            if (!element.isJsonObject()) throw new IllegalArgumentException("frame must be an object");
            JsonObject frame = element.getAsJsonObject();
            if (!frame.has("after") || !frame.get("after").isJsonPrimitive() || !frame.get("after").getAsJsonPrimitive().isNumber()
                    || !frame.has("name") || !frame.get("name").isJsonPrimitive()) {
                throw new IllegalArgumentException("frame needs action boundary and name");
            }
            int after = frame.get("after").getAsInt(); String name = frame.get("name").getAsString();
            String presentation = frame.has("presentation") ? frame.get("presentation").getAsString() : "clean";
            if (after < 1 || after > actionCount || !seenAfter.add(after) || !seenNames.add(name)
                    || !name.matches("[a-z0-9][a-z0-9_-]*") || !(presentation.equals("clean") || presentation.equals("player"))) {
                throw new IllegalArgumentException("invalid or duplicate visual frame");
            }
        }
    }

    private static boolean validDiagnosticIdentity(JsonObject action) {
        if (!action.has("view") || !action.has("id") || !action.get("view").isJsonPrimitive() || !action.get("id").isJsonPrimitive()) return false;
        String view = action.get("view").getAsString(); String id = action.get("id").getAsString();
        return FrontierV3DiagnosticView.accepts(view, id);
    }

    /** Read-only client pose sampling for a retained, naturally rendered body. */
    private static boolean validMotionObservation(JsonObject action) {
        return action.has("id") && action.get("id").isJsonPrimitive() && !action.get("id").getAsString().isBlank()
                && action.has("entityType") && action.get("entityType").isJsonPrimitive()
                && action.get("entityType").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && wholeWithin(action, "durationTicks", 1, 12_000L)
                && action.has("sampleEveryTicks") && action.get("sampleEveryTicks").isJsonPrimitive()
                && action.get("sampleEveryTicks").getAsInt() >= 1 && action.get("sampleEveryTicks").getAsInt() <= 20
                && timeout(action, 180_000L) && validCombatObservation(action)
                && (!action.has("maxDistance") || action.get("maxDistance").isJsonPrimitive()
                    && action.get("maxDistance").getAsDouble() > 0.0D && action.get("maxDistance").getAsDouble() <= 128.0D)
                && (!action.has("anchor") || position(action.getAsJsonObject("anchor")));
    }

    private static boolean validCombatObservation(JsonObject action){
        if(!boundedOptionalNumber(action,"minimumAngularTravelDeg",0,360) || !boundedOptionalNumber(action,"minimumTravelBlocks",0,128))return false;
        if(action.has("requiredModelRig") && (!action.get("requiredModelRig").isJsonPrimitive()
                || !Set.of("human_era", "vanilla_articulated").contains(action.get("requiredModelRig").getAsString())))return false;
        if(action.has("observerCircuit")){
            if(!action.get("observerCircuit").isJsonArray() || action.getAsJsonArray("observerCircuit").size()!=4)return false;
            for(var value:action.getAsJsonArray("observerCircuit")){
                if(!value.isJsonObject())return false;var point=value.getAsJsonObject();
                if(!point.has("x") || !point.has("z") || !point.get("x").isJsonPrimitive() || !point.get("z").isJsonPrimitive())return false;
                double x=point.get("x").getAsDouble(),z=point.get("z").getAsDouble();if(!Double.isFinite(x) || !Double.isFinite(z) || Math.abs(x)>8 || Math.abs(z)>8)return false;
            }
        }
        if(action.has("requireManeuverMotion") && (!action.has("requiredCombatAttacks") || !action.get("requireManeuverMotion").isJsonPrimitive()
                || !action.get("requireManeuverMotion").getAsJsonPrimitive().isBoolean()))return false;
        if(action.has("requireWindupMotion") && (!action.has("requiredCombatAttacks") || !action.get("requireWindupMotion").isJsonPrimitive()
                || !action.get("requireWindupMotion").getAsJsonPrimitive().isBoolean()))return false;
        if(action.has("workFacingTarget") && (!action.has("requiredWorkGestures") || !resolvablePosition(action,"workFacingTarget")))return false;
        if(action.has("requiredWorkGestures")){
            if(!action.get("requiredWorkGestures").isJsonArray() || action.getAsJsonArray("requiredWorkGestures").size()<1
                    || action.getAsJsonArray("requiredWorkGestures").size()>3)return false;
            var gestures=new java.util.HashSet<String>();
            for(var value:action.getAsJsonArray("requiredWorkGestures"))if(!value.isJsonPrimitive()
                    || !Set.of("STRIKE","CULTIVATE","HANDLE").contains(value.getAsString()) || !gestures.add(value.getAsString()))return false;
        }
        if(!action.has("requiredCombatAttacks"))return true;
        if(!action.get("requiredCombatAttacks").isJsonArray() || action.getAsJsonArray("requiredCombatAttacks").size()<1
                || action.getAsJsonArray("requiredCombatAttacks").size()>4)return false;
        var values=new java.util.HashSet<String>();
        for(var value:action.getAsJsonArray("requiredCombatAttacks"))if(!value.isJsonPrimitive()
                || !Set.of("QUICK","LUNGE","BURST","BACKSTEP").contains(value.getAsString()) || !values.add(value.getAsString()))return false;
        return true;
    }

    private static boolean validPopulationObservation(JsonObject action) {
        return requiredId(action, "settlementId", "settlement:") && wholeWithin(action, "durationTicks", 1, 200L)
                && timeout(action, 60_000L) && (!action.has("maxDistance") || action.get("maxDistance").isJsonPrimitive()
                && action.get("maxDistance").getAsDouble() >= 1.0D && action.get("maxDistance").getAsDouble() <= 128.0D);
    }

    private static boolean validOptionalIncreasePath(JsonObject action) {
        if (action.has("requireIncreaseAt") && action.has("requireChangeAt")) return false;
        for (String key : Set.of("requireIncreaseAt", "requireChangeAt")) {
            if (action.has(key) && (!action.get(key).isJsonPrimitive()
                    || !action.get(key).getAsString().matches("[A-Za-z][A-Za-z0-9]*(?:\\.[A-Za-z][A-Za-z0-9]*){0,7}"))) return false;
        }
        return true;
    }

    /** A sub-second cadence is bounded to one visible-client tick and remains read-only. */
    private static boolean validOptionalDiagnosticPollInterval(JsonObject action) {
        return !action.has("pollIntervalMs") || wholeWithin(action, "pollIntervalMs", 50L, 1_000L);
    }

    private static boolean validCompleteResourceSite(JsonObject action) {
        if (!action.has("siteId") || !action.get("siteId").isJsonPrimitive() || !action.get("siteId").getAsString().matches("site:[1-9][0-9]*-wheat-field")) return false;
        if (!action.has("completedCropSlots") || !action.get("completedCropSlots").isJsonPrimitive()
                || !action.get("completedCropSlots").getAsJsonPrimitive().isNumber()) return false;
        int completed = action.get("completedCropSlots").getAsInt();
        return completed >= 0 && completed <= 64 && timeout(action, 120_000L);
    }

    private static boolean wholeTarget(JsonObject action) {
        if (!action.has("targetInstant") || !action.get("targetInstant").isJsonPrimitive()
                || !action.get("targetInstant").getAsJsonPrimitive().isNumber()) return false;
        try { return action.get("targetInstant").getAsLong() > 0L; }
        catch (NumberFormatException ignored) { return false; }
    }

    private static boolean timeout(JsonObject action, long maximum) {
        if (!action.has("timeoutMs") || !action.get("timeoutMs").isJsonPrimitive() || !action.get("timeoutMs").getAsJsonPrimitive().isNumber()) return false;
        long value = action.get("timeoutMs").getAsLong();
        return value >= 0L && value <= maximum;
    }

    private static boolean positiveTimeout(JsonObject action, long maximum) {
        return timeout(action, maximum) && action.get("timeoutMs").getAsLong() >= 1L;
    }

    private static boolean timeout(JsonObject action, long maximum, String field) {
        if (!action.has(field) || !action.get(field).isJsonPrimitive() || !action.get(field).getAsJsonPrimitive().isNumber()) return false;
        long value = action.get(field).getAsLong();
        return value >= 0L && value <= maximum;
    }

    /** A harvest result is deliberately stronger than a transient READY phase. */
    private static boolean validHarvestResult(JsonObject action) {
        return requiredId(action, "siteId", "site:") && requiredId(action, "intentId", "intent:")
                && requiredId(action, "itemId", "item:") && (!action.has("settlementId") || requiredId(action, "settlementId", "settlement:"))
                && (!action.has("workerId") || requiredId(action, "workerId", "resident:"))
                && timeout(action, 300_000L);
    }

    /** A live product oracle owns one named site, derives all volatile identities from it, and stays bounded. */
    private static boolean validHarvestSemanticsObservation(JsonObject action) {
        return requiredId(action, "siteId", "site:") && (!action.has("jobId") || requiredId(action, "jobId", "job:"))
                && wholeWithin(action, "durationTicks", 1, 12_000L)
                && wholeWithin(action, "sampleEveryTicks", 1, 20L) && wholeWithin(action, "maxCanonicalStallTicks", 20, 12_000L)
                // The window is measured in canonical instants.  Diagnostic transport can be
                // slower than a render tick, so its bounded wall allowance is deliberately
                // larger than ordinary visual actions.
                && timeout(action, 600_000L);
    }

    private static boolean validContainerItem(JsonObject action) {
        return requiredId(action, "containerId", "container:") && itemKind(action) && positiveStackCount(action, "count") && timeout(action, 300_000L)
                && (!action.has("slot") || wholeWithin(action, "slot", 0, 26));
    }

    private static boolean validQuickMove(JsonObject action) {
        return itemKind(action) && positiveStackCount(action, "count") && timeout(action, 120_000L);
    }

    /** A declared ordinary right-click split must leave a real positive source remainder. */
    private static boolean validSplitMove(JsonObject action) {
        return itemKind(action) && positiveStackCount(action, "sourceCount") && positiveStackCount(action, "movedCount")
                && action.get("movedCount").getAsInt() < action.get("sourceCount").getAsInt() && timeout(action, 120_000L);
    }

    private static boolean validContainerReorder(JsonObject action) {
        return itemKind(action) && positiveStackCount(action, "count")
                && wholeWithin(action, "destinationSlot", 0, 26) && timeout(action, 120_000L);
    }

    private static boolean itemKind(JsonObject action) {
        return action.has("item") && action.get("item").isJsonPrimitive()
                && action.get("item").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    private static boolean positiveStackCount(JsonObject action, String field) { return wholeWithin(action, field, 1, 64); }

    private static boolean wholeWithin(JsonObject action, String field, long minimum, long maximum) {
        if (!action.has(field) || !action.get(field).isJsonPrimitive() || !action.get(field).getAsJsonPrimitive().isNumber()) return false;
        Number value = action.get(field).getAsNumber(); long whole = value.longValue();
        return whole >= minimum && whole <= maximum && value.doubleValue() == (double) whole;
    }

    private static boolean validSubjectBinding(JsonObject action) {
        if (!positiveTimeout(action, 120_000L) || !action.has("expect") || !action.get("expect").isJsonObject()) return false;
        for (String key : java.util.List.of("sourceActor", "templateActor")) {
            if (!action.has(key) || !action.get(key).isJsonPrimitive() || !action.get(key).getAsJsonPrimitive().isString()
                    || !action.get(key).getAsString().matches("resident:[a-z0-9_-]+")) return false;
        }
        var expected = action.getAsJsonObject("expect");
        return expected.has("guardMethod") && expected.get("guardMethod").isJsonPrimitive()
                && java.util.Set.of("MELEE", "CROSSBOW").contains(expected.get("guardMethod").getAsString())
                && expected.has("guardPhase") && expected.get("guardPhase").isJsonPrimitive()
                && expected.get("guardPhase").getAsString().equals("ON_DUTY");
    }

    private static boolean validFixture(JsonObject action) {
        if (!timeout(action, 120_000L) || !action.has("checks") || !action.get("checks").isJsonArray()) return false;
        JsonArray checks = action.getAsJsonArray("checks");
        if (checks.isEmpty() || checks.size() > 16) return false;
        for (JsonElement check : checks) {
            if (!check.isJsonObject()) return false;
            JsonObject value = check.getAsJsonObject();
            if (!validDiagnosticIdentity(value) || !value.has("expect") || !value.get("expect").isJsonObject()) return false;
        }
        return true;
    }

    private static boolean validVisit(JsonObject action) {
        boolean handshake = !action.has("demandHandshake") || validDemandHandshake(action.getAsJsonObject("demandHandshake"));
        return action.has("dimension") && action.get("dimension").isJsonPrimitive()
                && action.get("dimension").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && resolvablePosition(action, "position") && (!action.has("offset") || offset(action))
                && timeout(action, 120_000L, "settleMs") && handshake
                && (!action.has("demandHandshake") || action.get("settleMs").getAsLong() == 0L);
    }

    /** A demand-bound visit has no elapsed settle phase: its ordinary command response is the only completion authority. */
    private static boolean validDemandHandshake(JsonObject value) {
        return value != null && value.entrySet().size() == 3 && value.has("request") && value.has("assault") && value.has("handoff")
                && value.get("request").isJsonPrimitive() && value.get("assault").isJsonPrimitive() && value.get("handoff").isJsonObject()
                && value.get("request").getAsString().matches("[a-z][a-z0-9_-]{0,63}")
                && value.get("assault").getAsString().matches("assault:[a-z0-9][a-z0-9_-]{0,95}") && whole(value.getAsJsonObject("handoff"), "x")
                && whole(value.getAsJsonObject("handoff"), "y") && whole(value.getAsJsonObject("handoff"), "z");
    }

    /** A semantic camera may read one current operation projection, then perform only ordinary player travel. */

    /** A semantic camera target is derived from the same bounded operation diagnostic, never a server-selected entity. */

    private static boolean validVisibleBoard(JsonObject action) {
        if (!resolvablePosition(action, "position") || !timeout(action, 120_000L) || !action.has("text") || !action.get("text").isJsonPrimitive()
                || action.get("text").getAsString().isBlank()) return false;
        return boundedOptionalNumber(action, "radius", 0.0D, 16.0D)
                && boundedOptionalNumber(action, "maxDistance", 1.0D, 128.0D)
                && boundedOptionalNumber(action, "maxAngleDeg", 1.0D, 90.0D);
    }

    /** A visual assertion may inspect only a locally rendered ordinary entity and its visible name. */
    private static boolean validVisibleEntity(JsonObject action) {
        return (!action.has("routineKind") || java.util.Set.of("STROLL","LOOK_AROUND","GREET","STRETCH").contains(action.get("routineKind").getAsString()))
                && (!action.has("vehicleType") || action.get("vehicleType").isJsonPrimitive()
                && action.get("vehicleType").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                && (!action.has("mealItem") || action.get("mealItem").isJsonPrimitive()
                && action.get("mealItem").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                && (!action.has("pose") || java.util.Set.of("STANDING","SLEEPING").contains(action.get("pose").getAsString())) && action.has("entityType") && action.get("entityType").isJsonPrimitive()
                && action.get("entityType").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && validEntityName(action.get("nameContains")) && validWorkerSelector(action)
                && timeout(action, 120_000L) && boundedOptionalNumber(action, "maxDistance", 1.0D, 128.0D)
                && boundedOptionalNumber(action, "maxAngleDeg", 1.0D, 90.0D);
    }

    /** Camera-only test action: selects no server identity and cannot mutate the world. */
    private static boolean validLookNearestEntity(JsonObject action) {
        return action.has("entityType") && action.get("entityType").isJsonPrimitive()
                && action.get("entityType").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && validEntityName(action.get("nameContains")) && validWorkerSelector(action)
                && timeout(action, 120_000L) && boundedOptionalNumber(action, "maxDistance", 1.0D, 128.0D)
                && boundedOptionalNumber(action,"standOff",0,16);
    }

    /** A bounded ordinary right-click on one already-rendered semantic board. */
    private static boolean validBoardInteraction(JsonObject action) {
        return validVisibleBoard(action) && action.has("title") && action.get("title").isJsonPrimitive()
                && !action.get("title").getAsString().isBlank() && action.get("title").getAsString().length() <= 72;
    }

    /** A bounded ordinary entity interaction with no scenario-provided entity identity. */
    private static boolean validEntityInteraction(JsonObject action) {
        return action.has("entityType") && action.get("entityType").isJsonPrimitive()
                && action.get("entityType").getAsString().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && validWorkerSelector(action) && timeout(action, 120_000L) && boundedOptionalNumber(action, "maxDistance", 1.0D, 64.0D)
                && (!action.has("nameContains") || validEntityName(action.get("nameContains")));
    }

    /** Bounded ordinary local attacks; the scenario deliberately contains no entity identity. */
    private static boolean validWorkerSelector(JsonObject action) {
        return !action.has("workerId") || requiredId(action,"workerId","resident:") || requiredId(action,"workerId","actor:");
    }

    private static boolean validEntityAttack(JsonObject action) {
        return validEntityInteraction(action) && wholeWithin(action, "maxAttacks", 1, 40)
                && (!action.has("requireRemoval") || action.get("requireRemoval").isJsonPrimitive()
                    && action.get("requireRemoval").getAsJsonPrimitive().isBoolean())
                && (!action.has("requireDamage") || action.get("requireDamage").isJsonPrimitive()
                    && action.get("requireDamage").getAsJsonPrimitive().isBoolean()
                    && (!action.get("requireDamage").getAsBoolean() || !action.has("requireRemoval") || !action.get("requireRemoval").getAsBoolean()))
                && (!action.has("nameContains") || validEntityName(action.get("nameContains")));
    }

    /** Match the Node declaration contract; a diagnostic name is presentation, not actor authority. */
    private static boolean validEntityName(JsonElement selector) {
        if (selector == null) return false;
        if (selector.isJsonPrimitive()) return selector.getAsJsonPrimitive().isString()
                && !selector.getAsString().isBlank() && selector.getAsString().length() <= 72;
        if (!selector.isJsonObject() || selector.getAsJsonObject().size() != 1
                || !selector.getAsJsonObject().has("diagnostic")
                || !selector.getAsJsonObject().get("diagnostic").isJsonObject()) return false;
        var reference = selector.getAsJsonObject().getAsJsonObject("diagnostic");
        if (reference.size() != 3 || !validDiagnosticIdentity(reference) || !reference.has("field")
                || !reference.get("field").isJsonPrimitive() || !reference.get("field").getAsJsonPrimitive().isString()) return false;
        String view = reference.get("view").getAsString(), field = reference.get("field").getAsString();
        return (view.equals("actor") && Set.of("name", "homeGuardName").contains(field) && requiredId(reference, "id", "resident:"))
                || ((view.equals("settlement") || view.equals("settlement_security")) && Set.of("firstGuardName","secondGuardName","crossbowName").contains(field) && requiredId(reference, "id", "settlement:"))
                || (view.equals("scene") && field.equals("primaryActorName"))
                || (view.equals("site") && field.equals("workerPresentation"));
    }

    private static boolean validUseObservation(JsonObject action) {
        if(!action.has("observeProperty")&&!action.has("observeTicks")&&!action.has("expectedValues"))return true;
        return wholeWithin(action,"uses",1,1)&&wholeWithin(action,"observeTicks",1,100)
                &&action.has("observeProperty")&&action.get("observeProperty").isJsonPrimitive()
                &&action.get("observeProperty").getAsString().matches("[a-z0-9_]{1,32}")
                &&action.has("expectedValues")&&action.get("expectedValues").isJsonArray()
                &&action.getAsJsonArray("expectedValues").size()>=2&&action.getAsJsonArray("expectedValues").size()<=8
                &&action.getAsJsonArray("expectedValues").asList().stream().allMatch(value -> value.isJsonPrimitive()
                    &&value.getAsString().matches("[a-z0-9_]{1,32}"));
    }
    private static boolean boundedOptionalNumber(JsonObject action, String field, double minimum, double maximum) {
        if (!action.has(field)) return true;
        if (!action.get(field).isJsonPrimitive() || !action.get(field).getAsJsonPrimitive().isNumber()) return false;
        double value = action.get(field).getAsDouble(); return Double.isFinite(value) && value >= minimum && value <= maximum;
    }

    private static boolean position(JsonObject action) {
        JsonObject position = action.has("position") ? action.getAsJsonObject("position") : action.getAsJsonObject("at");
        return position != null && whole(position, "x") && whole(position, "y") && whole(position, "z");
    }

    /**
     * Dynamic coordinates are intentionally limited to exact retained anchors
     * published by named diagnostics.  Process cursor bodies are included only
     * for ordinary observer travel: the server still receives a normal player
     * teleport command and may not select, create or mutate an actor for it.
     * A normal player packet may still place or break at other admitted anchors,
     * which is the physical intervention this causal harness must be able to
     * test.
     */
    private static boolean resolvablePosition(JsonObject action, String field) {
        JsonObject value = action.getAsJsonObject(field);
        if (value == null) return false;
        if (value.has("offset") && (!value.get("offset").isJsonObject() || !offset(value)
                || value.getAsJsonObject("offset").entrySet().size()!=3)) return false;
        if (whole(value, "x") && whole(value, "y") && whole(value, "z")) return !value.has("offset");
        JsonObject reference = value.getAsJsonObject("diagnostic");
        if (reference == null || reference.entrySet().size() != 3 || !reference.has("view") || !reference.has("id") || !reference.has("field")
                || !reference.get("view").isJsonPrimitive() || !reference.get("id").isJsonPrimitive() || !reference.get("field").isJsonPrimitive()) return false;
        String view = reference.get("view").getAsString(); String id = reference.get("id").getAsString(); String diagnosticField = reference.get("field").getAsString();
        return (view.equals("site") && requiredId(reference, "id", "site:")
                && (diagnosticField.equals("firstCrop") || diagnosticField.equals("lastCrop") || diagnosticField.equals("boardPosition")
                || diagnosticField.equals("terminalHarvest.terminalBody")))
                || (view.equals("forest") && requiredId(reference, "id", "settlement:") && Set.of("firstTree", "workSource").contains(diagnosticField))
                || (view.equals("resident_life") && requiredId(reference,"id","resident:")&&Set.of("clinical.bedsidePosition", "routineGoal", "routineSeat").contains(diagnosticField))
                || (view.equals("container") && requiredId(reference, "id", "container:") && diagnosticField.equals("position"))
                || (view.equals("actor") && (requiredId(reference, "id", "actor:") || requiredId(reference, "id", "resident:"))
                    && Set.of("position", "firstFieldCrop", "equipmentInputPosition", "homeGuardStation", "homeGroundPosition", "equipmentCustodyPosition", "inputEquipmentCarrierPosition").contains(diagnosticField))
                || ((view.equals("settlement") || view.equals("settlement_security") || view.equals("settlement_layout")) && requiredId(reference, "id", "settlement:")
                && (diagnosticField.equals("farmAnchor") || diagnosticField.equals("routeSurface") || diagnosticField.equals("firstGuardPosition") || diagnosticField.equals("crossbowPosition") ||
                        Set.of("layout.firstHousingAnchor","layout.anchor","layout.overviewView").contains(diagnosticField)
                    || diagnosticField.matches("layout\\.facilities\\.(HALL|HOUSING|FARM|WORKSHOP|DEPOT|INFIRMARY|SMELTERY|FORGE|WOODSHOP|KITCHEN|TEXTILE_WORKSHOP)\\.(anchor|entrance|secondaryEntrance|exterior|interior|floor|facadeView)")))
                || (view.equals("process") && requiredId(reference, "id", "job:")
                && (diagnosticField.equals("cursor.retainedBody") || diagnosticField.equals("goal.station")))
                || (view.equals("process") && requiredId(reference, "id", "station:") && diagnosticField.equals("exteriorApproach"))
                || (view.equals("process") && requiredId(reference, "id", "shipment:") && diagnosticField.equals("actorBody"))
                || (view.equals("process") && requiredId(reference, "id", "extraction:")
                    && Set.of("position", "firstSource", "firstAdjacentSource", "lowerLanding", "openingTop").contains(diagnosticField))
                || (view.equals("process") && requiredId(reference, "id", "work:") && Set.of("actorBody", "goal").contains(diagnosticField))
                || (view.equals("scene") && requiredId(reference, "id", "job:")
                && (diagnosticField.equals("productionCurrent") || diagnosticField.equals("productionNext") || diagnosticField.equals("productionNextBody")
                || diagnosticField.equals("productionFutureBody")))
                || (view.equals("scene") && requiredId(reference, "id", "service:") && diagnosticField.equals("serviceCurrent"))
                || (view.equals("scene") && requiredId(reference, "id", "task:")
                && (diagnosticField.equals("patrolCurrent") || diagnosticField.equals("patrolNextSurface") || diagnosticField.equals("patrolNextBody")))
                || (view.equals("scene") && requiredId(reference, "id", "assault:")
                && (diagnosticField.equals("marchCurrent") || diagnosticField.equals("marchNextBody")));
    }

    /** An ordinary player may place at an explicitly published route, container or crop anchor. */
    private static boolean placePosition(JsonObject action) {
        if (position(action)) return !action.getAsJsonObject("position").has("offset");
        JsonObject value = action.getAsJsonObject("position");
        JsonObject reference = value == null ? null : value.getAsJsonObject("diagnostic");
        if (value!=null && value.has("offset") && resolvablePosition(action,"position") && reference!=null
                && reference.get("view").getAsString().equals("actor") && reference.get("field").getAsString().equals("position")) {
            var delta=value.getAsJsonObject("offset");
            return delta.get("x").getAsInt()!=0 || delta.get("y").getAsInt()!=0 || delta.get("z").getAsInt()!=0;
        }
        return reference != null && reference.entrySet().size() == 3 && reference.has("view") && reference.has("id") && reference.has("field")
                && reference.get("view").isJsonPrimitive() && reference.get("id").isJsonPrimitive() && reference.get("field").isJsonPrimitive()
                && ((reference.get("view").getAsString().equals("settlement") && requiredId(reference,"id","settlement:")
                    && reference.get("field").getAsString().matches("layout\\.facilities\\.(HALL|HOUSING|FARM|WORKSHOP|DEPOT|INFIRMARY|SMELTERY|FORGE|WOODSHOP|KITCHEN|TEXTILE_WORKSHOP)\\.floor"))
                    || (reference.get("view").getAsString().equals("scene") && requiredId(reference, "id", "job:")
                    && reference.get("field").getAsString().equals("productionFutureBody"))
                    || (reference.get("view").getAsString().equals("site") && requiredId(reference, "id", "site:")
                    && Set.of("firstCrop", "lastCrop").contains(reference.get("field").getAsString()))
                    || (reference.get("view").getAsString().equals("container") && requiredId(reference, "id", "container:")
                    && reference.get("field").getAsString().equals("position"))
                    || (reference.get("view").getAsString().equals("scene") && requiredId(reference, "id", "task:")
                    && reference.get("field").getAsString().equals("patrolNextBody")));
    }

    private static boolean offset(JsonObject action) {
        JsonObject offset = action.getAsJsonObject("offset");
        return offset != null && wholeWithin(offset, "x", -32, 32) && wholeWithin(offset, "y", -8, 8) && wholeWithin(offset, "z", -32, 32);
    }

    private static boolean whole(JsonObject value, String field) {
        if (!value.has(field) || !value.get(field).isJsonPrimitive() || !value.get(field).getAsJsonPrimitive().isNumber()) return false;
        Number number = value.get(field).getAsNumber(); return number.doubleValue() == (double) number.longValue();
    }

    private static boolean requiredId(JsonObject action, String field, String prefix) {
        return action.has(field) && action.get(field).isJsonPrimitive()
                && action.get(field).getAsString().startsWith(prefix) && action.get(field).getAsString().length() > prefix.length();
    }

    private static boolean wholeTicks(JsonObject action, long maximum) {
        if (!action.has("ticks") || !action.get("ticks").isJsonPrimitive() || !action.get("ticks").getAsJsonPrimitive().isNumber()) return false;
        Number value = action.get("ticks").getAsNumber(); long whole = value.longValue();
        return whole >= 1L && whole <= maximum && value.doubleValue() == (double) whole;
    }
}

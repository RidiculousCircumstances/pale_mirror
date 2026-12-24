package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.Map;
import java.util.Objects;

/** Read-only owner publications. There is no synthetic world revision or global owner checkpoint. */
final class FrontierV3ServerDiagnostic {
    static final String PREFIX = "PMV3_DIAG ";
    static final int MAX_BYTES = 65536;
    private static final com.google.gson.Gson JSON = new com.google.gson.GsonBuilder()
            .registerTypeAdapter(java.util.OptionalInt.class, (com.google.gson.JsonSerializer<java.util.OptionalInt>)
                (value, type, context) -> value.isPresent() ? new com.google.gson.JsonPrimitive(value.getAsInt()) : com.google.gson.JsonNull.INSTANCE)
            .registerTypeAdapter(java.util.OptionalLong.class, (com.google.gson.JsonSerializer<java.util.OptionalLong>)
                (value, type, context) -> value.isPresent() ? new com.google.gson.JsonPrimitive(value.getAsLong()) : com.google.gson.JsonNull.INSTANCE)
            .registerTypeAdapter(java.util.OptionalDouble.class, (com.google.gson.JsonSerializer<java.util.OptionalDouble>)
                (value, type, context) -> value.isPresent() ? new com.google.gson.JsonPrimitive(value.getAsDouble()) : com.google.gson.JsonNull.INSTANCE)
            .registerTypeHierarchyAdapter(java.util.Optional.class, (com.google.gson.JsonSerializer<java.util.Optional<?>>)
                (value, type, context) -> value.map(context::serialize).orElse(com.google.gson.JsonNull.INSTANCE)).create();
    private FrontierV3ServerDiagnostic() { }
    static com.google.gson.JsonElement jsonTree(Object value) { return JSON.toJsonTree(value); }

    static String render(MinecraftServer server, String view, String id) {
        Objects.requireNonNull(server); Objects.requireNonNull(view); Objects.requireNonNull(id);
        var host = FrontierV3PersistentHosts.get(server);
        if (!FrontierV3ServerLifecycle.ownsPhysicalWorld(server) || host == null)
            return FrontierV3ServerDiagnostic.unavailableRuntime(view, id);
        var level = FrontierV3PhysicalWorld.require(server);
        var registration = host.diagnosticRegistration();
        if (registration.isEmpty())
            return PREFIX + base(level, view, id, host.worldId()) + ",\"status\":\"NOT_READY\",\"phase\":\"" + host.phase()
                    + "\",\"processInstance\":\"" + host.processInstance() + "\"}";
        String head = base(level, view, id, host.worldId()) + ",\"worldInstance\":\"" + registration.orElseThrow().incarnation()
                + "\",\"processInstance\":\"" + host.processInstance() + "\"";
        String result;
        if (!FrontierV3DiagnosticView.accepts(view, id)) result = head + ",\"status\":\"invalid_view\"}";
        else if (view.equals("summary") || view.equals("status")) {
            result = head + ",\"status\":\"" + host.phase() + "\",\"ownership\":\"PEKKO_PERSISTENT\",\"residents\":"
                    + host.residents().size() + ",\"detail\":\"" + FrontierV3ServerDiagnostic.quote(host.residentStatus()) + "\"}";
        } else if (view.equals("performance")) {
            var heap = java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
            var os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            var jvm = new com.google.gson.JsonObject(); jvm.addProperty("heapUsedBytes", heap.getUsed()); jvm.addProperty("heapCommittedBytes", heap.getCommitted());
            jvm.addProperty("heapMaxBytes", heap.getMax()); jvm.addProperty("availableProcessors", os.getAvailableProcessors());
            jvm.addProperty("uptimeMillis", java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime());
            if (os instanceof com.sun.management.OperatingSystemMXBean process) jvm.addProperty("processCpuNanos", process.getProcessCpuTime());
            var threads = java.lang.management.ManagementFactory.getThreadMXBean();
            if (threads.isCurrentThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled())
                jvm.addProperty("serverThreadCpuNanos", threads.getCurrentThreadCpuTime());
            if (threads instanceof com.sun.management.ThreadMXBean allocation && allocation.isThreadAllocatedMemorySupported()
                    && allocation.isThreadAllocatedMemoryEnabled())
                jvm.addProperty("serverThreadAllocatedBytes", allocation.getThreadAllocatedBytes(Thread.currentThread().threadId()));
            var gc = new com.google.gson.JsonArray();
            for (var collector : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
                var facts = new com.google.gson.JsonObject(); facts.addProperty("name", collector.getName());
                facts.addProperty("collectionCount", collector.getCollectionCount());
                facts.addProperty("collectionTimeMillis", collector.getCollectionTime());
                gc.add(facts);
            }
            jvm.add("gc", gc);
            var afterGc = new com.google.gson.JsonObject();
            for (var pool : java.lang.management.ManagementFactory.getMemoryPoolMXBeans()) {
                if (pool.getType() != java.lang.management.MemoryType.HEAP || pool.getCollectionUsage() == null) continue;
                afterGc.addProperty(pool.getName(), pool.getCollectionUsage().getUsed());
            }
            jvm.add("heapPoolUsedAfterLastCollectionBytes", afterGc);
            result = head + ",\"status\":\"ok\",\"scope\":\"native_host\",\"metrics\":" + JSON.toJson(host.metrics().hostSnapshot())
                    + ",\"runtimeSoftBudgetMillis\":" + io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get()
                    + ",\"forecastWorkers\":" + (host.environment() == null ? -1 : host.environment().forecastWorkers())
                    + ",\"completeTickHistogram\":" + JSON.toJson(host.metrics().completeTickHistogram())
                    + ",\"retainedPreparation\":" + JSON.toJson(host.environment() == null ? Map.of() : host.environment().retainedPressure())
                    + ",\"economicBudget\":" + JSON.toJson(host.metrics().economicBudgetDiagnostic())
                    + ",\"economicInputs\":" + JSON.toJson(host.metrics().economicInputDiagnostic())
                    + ",\"planning\":" + JSON.toJson(FrontierV3ResidentNavigation.diagnostic())
                    + ",\"economicReady\":" + JSON.toJson(host.economicReadyDiagnostic())
                    + ",\"geometryObservation\":" + JSON.toJson(host.geometryObservationDiagnostic()) + ",\"jvm\":" + jvm + "}";
        } else if (view.equals("economic_service")) {
            result = head + ",\"status\":\"ok\",\"scope\":\"economic_service\",\"samples\":"
                    + JSON.toJson(host.metrics().economicServiceSamples(id)) + "}";
        } else if (view.equals("forecast_use")) {
            try {
                var home = new SubjectId(id);
                var economy = host.diagnosticOwners().map(bindings -> bindings.economies().get(home)).orElse(null);
                result = economy == null ? head + ",\"status\":\"unknown_settlement\"}" : head + ",\"status\":\"ok\",\"forecastUse\":"
                        + JSON.toJson(economy.forecastUseDiagnostic()) + "}";
            } catch (IllegalArgumentException invalid) { result = head + ",\"status\":\"invalid_id\"}"; }
        } else if (view.equals("economic_area")) {
            try {
                var home = new SubjectId(id);
                boolean known = host.diagnosticOwners().filter(bindings -> bindings.economies().containsKey(home)).isPresent();
                result = known ? head + ",\"status\":\"ok\",\"stages\":" + JSON.toJson(host.metrics().economicAreaSamples(id))
                        + ",\"ready\":" + FrontierV3PerformanceDiagnostic.area(JSON.toJsonTree(host.economicReadyDiagnostic()).getAsJsonObject(), id, true)
                        + ",\"inputs\":" + FrontierV3PerformanceDiagnostic.area(JSON.toJsonTree(host.metrics().economicInputDiagnostic()).getAsJsonObject(), id, false) + "}"
                        : head + ",\"status\":\"unknown_settlement\"}";
            } catch (IllegalArgumentException invalid) { result = head + ",\"status\":\"invalid_id\"}"; }
        } else if (view.equals("players")) {
            var players = new com.google.gson.JsonArray(); var online = server.getPlayerList().getPlayers();
            for (var player : online.stream().limit(32).toList()) {
                var row = new com.google.gson.JsonObject(); row.addProperty("id", player.getUUID().toString()); row.addProperty("name", player.getGameProfile().getName());
                row.addProperty("dimension", player.level().dimension().location().toString()); row.addProperty("x", player.getX()); row.addProperty("y", player.getY());
                row.addProperty("z", player.getZ()); row.addProperty("yaw", player.getYRot()); players.add(row);
            }
            result = head + ",\"status\":\"ok\",\"mapDimension\":\"" + level.dimension().location() + "\",\"players\":" + players + ",\"truncated\":" + (online.size() > 32) + "}";
        } else if (view.equals("planning")) {
            result = head + ",\"status\":\"ok\",\"scope\":\"resident_navigation\",\"planning\":" + JSON.toJson(FrontierV3ResidentNavigation.diagnostic()) + "}";
        } else if (view.equals("planning_queue") || view.equals("planning_search")) {
            var queue = JSON.toJsonTree(view.equals("planning_search")
                    ? FrontierV3ResidentNavigation.queueDiagnostic(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(id))
                    : FrontierV3ResidentNavigation.queueDiagnostic()).getAsJsonObject();
            if (view.equals("planning_search")) queue.addProperty("inspectionOwner", id);
            result = head + ",\"status\":\"ok\",\"scope\":\"resident_navigation_queue\",\"queue\":" + queue + "}";
            if (result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
                // Optional graph detail must never suppress the ordinary queue counters.
                queue.add("connectivity", JSON.toJsonTree(java.util.Map.of("state", "OMITTED_BYTE_LIMIT")));
                result = head + ",\"status\":\"ok\",\"scope\":\"resident_navigation_queue\",\"queue\":" + queue + "}";
            }
        } else if (view.equals("stock_observation")) {
            var value = com.google.gson.JsonParser.parseString(head + "}").getAsJsonObject();
            host.stockObservationDiagnostic(new SubjectId(id)).forEach((key, row) -> value.add(key, JSON.toJsonTree(row)));
            result = JSON.toJson(value);
        } else if (view.equals("trade") || view.equals("production_model")) {
            var owners = host.diagnosticOwners().orElse(null);
            if (owners == null) result = head + ",\"status\":\"pending\"}";
            else {
                var facts = view.equals("production_model")
                        ? FrontierV3TradeDiagnostic.productionModel(owners, new SubjectId(id), host.diagnosticRules(), host.residents().values().stream()
                                .flatMap(person -> person.authorityView().stream()).map(value -> value.state())
                                .filter(ResidentAuthorityState::alive).flatMap(value -> value.profile().stream())
                                .filter(person -> person.settlementId().equals(new SubjectId(id))).toList())
                        : FrontierV3TradeDiagnostic.diagnostic(owners, new SubjectId(id), level.getGameTime(), host.diagnosticRules());
                var value = com.google.gson.JsonParser.parseString(head + "}").getAsJsonObject(); facts.entrySet().forEach(entry -> value.add(entry.getKey(), entry.getValue()));
                result = view.equals("trade") ? encodeTrade(value) : JSON.toJson(value);
            }
        } else if (view.equals("settlement_layout") && host.playerInformation() != null) {
            var value = com.google.gson.JsonParser.parseString(head + "}").getAsJsonObject();
            host.playerInformation().layout(id).forEach((key, row) -> value.add(key, JSON.toJsonTree(row))); result = JSON.toJson(value);
        } else if (view.equals("item")) result = item(host, head, id);
        else if (view.equals("container")) result = container(level, host, head, id);
        else if (view.equals("player_inventory")) result = FrontierV3NativePlayerInventoryDiagnostic.render(server, id);
        else if (view.equals("actor") && host.bodies() != null) {
            try {
                var actor = new SubjectId(id);
                result = host.bodies().owns(actor) ? host.bodies().diagnostic(level, actor) : head + ",\"status\":\"unknown_actor\"}";
            } catch (IllegalArgumentException invalid) { result = head + ",\"status\":\"invalid_id\"}"; }
        } else result = head + ",\"status\":\"view_not_ported\"}";
        if (view.equals("performance") && !FrontierV3PerformanceDiagnostic.fits(result, MAX_BYTES))
            result = FrontierV3PerformanceDiagnostic.bounded(com.google.gson.JsonParser.parseString(result).getAsJsonObject(), MAX_BYTES);
        if (result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > FrontierV3ServerDiagnostic.MAX_BYTES)
            result = head + ",\"status\":\"response_too_large\"}";
        return FrontierV3ServerDiagnostic.PREFIX + result;
    }
    /** Optional market detail must not hide accepted work, stock, money or active cargo. */
    static String encodeTrade(com.google.gson.JsonObject value) {
        String result = JSON.toJson(value);
        var preparation = value.getAsJsonObject("productionPreparation");
        if (preparation == null) return result;
        var omitted = new com.google.gson.JsonArray();
        for (String key : java.util.List.of("completedMarketAssessments", "marketAssessments", "completedSearches")) {
            if (result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= MAX_BYTES) break;
            if (!preparation.has(key)) continue;
            preparation.add(key, new com.google.gson.JsonObject());
            omitted.add("productionPreparation." + key);
            value.add("omittedDetails", omitted);
            result = JSON.toJson(value);
        }
        return result;
    }
    /** Current exact equipment publication only; inspecting never reconciles or acquires the item. */
    private static String item(FrontierV3PersistentHost host, String head, String id) {
        var owners = host.equipmentBindings();
        if (owners == null) return head + ",\"status\":\"pending\"}";
        final SubjectId subject;
        try { subject = new SubjectId(id); } catch (IllegalArgumentException invalid) { return head + ",\"status\":\"invalid_id\"}"; }
        var handle = owners.equipment().get(subject);
        if (handle == null) return head + ",\"status\":\"unknown_item\"}";
        var state = handle.state().orElse(null);
        if (state == null || handle.failed()) return head + ",\"status\":\"" + (handle.failed() ? "failed" : "pending") + "\"}";
        var value = com.google.gson.JsonParser.parseString(head + "}").getAsJsonObject();
        value.addProperty("status", "ok"); value.addProperty("revision", state.revision());
        value.addProperty("retired", state.retired()); value.addProperty("nativePending", state.nativePending());
        var item = state.lastItem();
        value.addProperty("itemKind", item.itemKind()); value.addProperty("economicOwner", item.economicOwnerId().value());
        value.add("condition", JSON.toJsonTree(item.condition())); value.add("custody", JSON.toJsonTree(item.custody()));
        value.add("reservation", JSON.toJsonTree(state.reservation()));
        return JSON.toJson(value);
    }
    static String base(ServerLevel level, String kind, String id, WorldId world) {
        return "{\"schema\":2,\"kind\":\"" + FrontierV3ServerDiagnostic.quote(kind) + "\",\"id\":\""
                + FrontierV3ServerDiagnostic.quote(id) + "\",\"world\":\"" + FrontierV3ServerDiagnostic.quote(world.value())
                + "\",\"worldTick\":" + level.getGameTime();
    }
    static String unavailableRuntime(String kind, String id) {
        return PREFIX + "{\"schema\":2,\"kind\":\"" + quote(kind) + "\",\"id\":\"" + quote(id) + "\",\"status\":\"runtime_unavailable\"}";
    }
    static String quote(String value) {
        String encoded = JSON.toJson(Objects.requireNonNull(value));
        return encoded.substring(1, encoded.length() - 1);
    }
    static String position(io.farfrontier.palemirror.frontier.v3.model.BlockPosition p) {
        return "{\"x\":" + p.x() + ",\"y\":" + p.y() + ",\"z\":" + p.z() + "}";
    }
    static String position(io.farfrontier.palemirror.frontier.v3.model.BodyPosition p) {
        return "{\"x\":" + p.x() + ",\"y\":" + p.y() + ",\"z\":" + p.z() + "}";
    }
    private static String container(ServerLevel level, FrontierV3PersistentHost host, String head, String id) {
        var owners = host.equipmentBindings(); if (owners == null) return head + ",\"status\":\"pending\"}";
        var value = com.google.gson.JsonParser.parseString(head + "}").getAsJsonObject();
        for (var stock : owners.resources().values()) for (var source : stock.sources.values()) {
            var p = source.surface().position();
            if (!source.container().id().value().equals(id) && !(p.x() + "," + p.y() + "," + p.z()).equals(id)) continue;
            value.addProperty("status", "ok"); value.addProperty("container", source.container().id().value()); value.addProperty("owner", stock.owner.subject().value());
            value.add("position", JSON.toJsonTree(p));
            value.addProperty("sourcePhase", stock.state().map(state -> state.sources().containers().get(source.container().id()))
                    .map(sourceState -> sourceState.phase().name()).orElse("RECOVERING"));
            var nativeSource = FrontierV3FixedContainerProviders.inspect(level, new net.minecraft.core.BlockPos(p.x(), p.y(), p.z()), source.container())
                    .filter(FrontierV3PhysicalContainer::declared).orElse(null);
            value.addProperty("nativePresent", nativeSource != null);
            var lifecycle=host.stockSources().getNow(null);
            if(lifecycle!=null)value.add("sourceRecovery",JSON.toJsonTree(lifecycle.diagnostic(level,source.container().id())));
            var rows = new com.google.gson.JsonArray();
            if (nativeSource != null) for (int slot = 0; slot < nativeSource.inventory().getContainerSize(); slot++) {
                var stack = nativeSource.inventory().getItem(slot); if (stack.isEmpty()) continue;
                var row = new com.google.gson.JsonObject(); row.addProperty("slot", slot); row.addProperty("kind", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                row.addProperty("count", stack.getCount()); row.addProperty("damage", stack.getDamageValue()); row.addProperty("maximumDamage", stack.getMaxDamage());
                var exact = FrontierV3ExactItemPresentation.itemId(stack); exact.ifPresent(item -> row.addProperty("item", item.value()));
                row.addProperty("registered", exact.map(item -> owners.equipment().get(item)).filter(item -> !item.failed() && item.state().isPresent()).isPresent()); rows.add(row);
            }
            value.add("slots", rows); return JSON.toJson(value);
        }
        return head + ",\"status\":\"unknown_container\"}";
    }
}

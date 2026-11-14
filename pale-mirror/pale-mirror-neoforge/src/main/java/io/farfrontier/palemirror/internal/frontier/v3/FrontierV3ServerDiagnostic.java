package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.Objects;

/** Read-only owner publications. There is no synthetic world revision or global owner checkpoint. */
final class FrontierV3ServerDiagnostic {
    private FrontierV3ServerDiagnostic() { }

    static String render(MinecraftServer server, String view, String id) {
        Objects.requireNonNull(server); Objects.requireNonNull(view); Objects.requireNonNull(id);
        var host = FrontierV3PersistentHosts.get(server);
        if (!FrontierV3ServerLifecycle.ownsPhysicalWorld(server) || host == null)
            return FrontierV3DiagnosticJson.unavailableRuntime(view, id);
        var level = FrontierV3PhysicalWorld.require(server);
        String head = base(level, view, id, host.worldId());
        String result;
        if (!FrontierV3DiagnosticView.accepts(view, id)) result = head + ",\"status\":\"invalid_view\"}";
        else if (view.equals("summary") || view.equals("status")) {
            result = head + ",\"status\":\"" + host.phase() + "\",\"ownership\":\"PEKKO_PERSISTENT\",\"residents\":"
                    + host.residents().size() + ",\"detail\":\"" + FrontierV3DiagnosticJson.quote(host.residentStatus()) + "\"}";
        } else if (view.equals("actor") && host.bodies() != null) {
            try {
                var actor = new SubjectId(id);
                result = host.bodies().owns(actor) ? host.bodies().diagnostic(level, actor) : head + ",\"status\":\"unknown_actor\"}";
            } catch (IllegalArgumentException invalid) { result = head + ",\"status\":\"invalid_id\"}"; }
        } else result = head + ",\"status\":\"view_not_ported\"}";
        if (result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > FrontierV3DiagnosticJson.MAX_BYTES)
            result = head + ",\"status\":\"response_too_large\"}";
        return FrontierV3DiagnosticJson.PREFIX + result;
    }
    static String base(ServerLevel level, String kind, String id, WorldId world) {
        return "{\"schema\":1,\"kind\":\"" + FrontierV3DiagnosticJson.quote(kind) + "\",\"id\":\""
                + FrontierV3DiagnosticJson.quote(id) + "\",\"world\":\"" + FrontierV3DiagnosticJson.quote(world.value())
                + "\",\"worldTick\":" + level.getGameTime();
    }
}

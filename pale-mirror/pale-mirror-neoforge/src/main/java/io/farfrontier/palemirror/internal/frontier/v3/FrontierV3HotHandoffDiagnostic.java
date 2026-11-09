package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.FrontierScheduleView;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import net.minecraft.server.level.ServerLevel;
import java.util.stream.Collectors;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3DiagnosticJson.quote;

/** Shows admitted presentation separately from the current interaction/recovery checks. */
final class FrontierV3HotHandoffDiagnostic {
    private FrontierV3HotHandoffDiagnostic() { }
    static String render(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                         String id, FrontierScheduleView checkpoint) {
        var visibility = FrontierV3GrayboxExecutor.firstVisibility(runtime, id);
        String base = FrontierV3DiagnosticJson.firstVisibility(id, checkpoint, visibility);
        if (visibility.chunk() == null) return base;
        var review = FrontierV3HotHandoff.inspect(level, runtime, visibility.chunk());
        var geology = io.farfrontier.palemirror.internal.world.GeneratedGeology.loaded(level,
                visibility.chunk().getWorldPosition()).orElse(null);
        var structures = FrontierV3GeneratedStructures.loaded(level, visibility.chunk().getWorldPosition()).orElse(null);
        String checks = review.checks().stream().map(check -> "{\"owner\":\"" + quote(check.owner().value())
                + "\",\"status\":\"" + check.status().name() + "\",\"reason\":\"" + quote(check.reason()) + "\"}")
                .collect(Collectors.joining(","));
        String mismatch = "null";
        if (visibility.unresolved() != null) {
            var cell = visibility.unresolved(); var p = cell.position();
            var nativePosition = new net.minecraft.core.BlockPos(p.x(),p.y(),p.z());
            var claim = FrontierV3GrayboxLedger.get(level).claim(nativePosition);
            mismatch = "{\"position\":{\"x\":"+p.x()+",\"y\":"+p.y()+",\"z\":"+p.z()+"},\"owner\":\""
                    + quote(cell.ownerId().value()) + "\",\"part\":\""+cell.semanticPart()+"\",\"expected\":\""
                    +quote(FrontierV3GrayboxExecutor.material(cell.material()).toString())+"\",\"actual\":\""
                    +quote(FrontierV3LoadedWorld.ready(level,nativePosition)?level.getBlockState(nativePosition).toString():"UNLOADED")
                    +"\",\"claim\":\""+quote(String.valueOf(claim))+"\"}";
        }
        return base.substring(0, base.length() - 1) + ",\"firstUnresolvedCell\":" + mismatch + ",\"handoffRevision\":" + review.revision()
                + ",\"staticProjectionProgress\":" + FrontierV3GrayboxExecutor.visibilityProgress(runtime, visibility.chunk())
                + ",\"chunkLoaded\":" + (level.getChunkSource().getChunkNow(visibility.chunk().x, visibility.chunk().z) != null)
                + ",\"generatedStructureCells\":" + (structures == null ? 0 : structures.cells().size())
                + ",\"worksitePendingCells\":" + FrontierV3WorksiteProjection.pending(level, runtime.decodedState().orElseThrow(), visibility.chunk())
                + ",\"worksiteProjectionProgress\":" + FrontierV3WorksiteProjection.progressDiagnostic(level, visibility.chunk())
                + ",\"generatedGeology\":" + (geology == null ? "null" : "{\"provider\":\"" + quote(geology.provider())
                    + "\",\"cells\":" + geology.blocks().size() + ",\"configuration\":\"" + quote(geology.configuration()) + "\"}")
                + ",\"presentationReady\":" + FrontierV3GrayboxExecutor.presentationReady(runtime, visibility.chunk())
                + ",\"packetDelivery\":" + packetDelivery(level, visibility.chunk())
                + ",\"dynamicReady\":" + review.ready() + ",\"dynamicPresentable\":" + review.presentable()
                + ",\"handoffChecks\":[" + checks + "]}";
    }
    private static String packetDelivery(ServerLevel level, net.minecraft.world.level.ChunkPos chunk) {
        long key = chunk.toLong();
        boolean nativeSendReady = level.getChunkSource().chunkMap.getChunkToSend(key) != null;
        String players = level.players().stream().limit(8).map(player -> {
            var sender = player.connection.chunkSender;
            String base = "{\"player\":\"" + quote(player.getGameProfile().getName()) + "\",\"tracking\":"
                    + player.getChunkTrackingView().contains(chunk.x, chunk.z);
            if (!(sender instanceof FrontierV3ChunkSendQueue.Source source)) return base + ",\"available\":false}";
            var value = source.frontierV3$inspect(key);
            return base + ",\"available\":true,\"nativePending\":" + value.nativePending()
                    + ",\"indexed\":" + value.indexed() + ",\"quota\":" + number(value.quota())
                    + ",\"desiredChunksPerTick\":" + number(value.desiredChunksPerTick())
                    + ",\"unacknowledgedBatches\":" + value.unacknowledgedBatches()
                    + ",\"maximumUnacknowledgedBatches\":" + value.maximumUnacknowledgedBatches() + "}";
        }).collect(Collectors.joining(","));
        return "{\"nativeSendReady\":" + nativeSendReady + ",\"players\":[" + players + "]}";
    }
    private static String number(float value) { return Float.isFinite(value) ? Float.toString(value) : "null"; }
}

package io.farfrontier.palemirror.internal.network;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Network boundary for current V3 player presentation. The server validates all input again. */
public final class PaleMirrorNetwork {
    private PaleMirrorNetwork() { }

    public static void register(RegisterPayloadHandlersEvent event) {
        // Authored-fabric preview has a larger bounded model envelope; require a matching decoder.
        var registrar = event.registrar("11");
        registrar.playToClient(ResidentRoutinePresentationPayload.TYPE,ResidentRoutinePresentationPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->{if(FMLEnvironment.dist==Dist.CLIENT)
                    io.farfrontier.palemirror.internal.client.PaleMirrorResidentRoutineClient.receive(payload);}));
        registrar.playToClient(ResidentMealPresentationPayload.TYPE, ResidentMealPresentationPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> { if (FMLEnvironment.dist == Dist.CLIENT)
                    io.farfrontier.palemirror.internal.client.PaleMirrorResidentMealClient.receive(payload); }));
        registrar.playToClient(BuildingPreviewPayload.TYPE,BuildingPreviewPayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->{if(FMLEnvironment.dist==Dist.CLIENT)
                    io.farfrontier.palemirror.internal.client.PaleMirrorBuildingPreviewClient.receive(payload);}));
        registrar.playToClient(ResidentWorkGesturePayload.TYPE,ResidentWorkGesturePayload.STREAM_CODEC,
                (payload,context)->context.enqueueWork(()->{if(FMLEnvironment.dist==Dist.CLIENT)
                    io.farfrontier.palemirror.internal.client.PaleMirrorResidentWorkClient.receive(payload);}));
        registrar.playToClient(CombatGesturePayload.TYPE,CombatGesturePayload.STREAM_CODEC,PaleMirrorNetwork::receiveCombatGesture);
        registrar.playToClient(PlayerContextCardPayload.TYPE, PlayerContextCardPayload.STREAM_CODEC,
                PaleMirrorNetwork::receiveContextCard);
        registrar.playToClient(StationWorkGesturePayload.TYPE, StationWorkGesturePayload.STREAM_CODEC,
                PaleMirrorNetwork::receiveStationWorkGesture);
    }

    /** Context cards are optional client presentation; unsupported clients retain the world-board explanation. */
    public static void sendContextCard(ServerPlayer player, PlayerContextCardPayload payload) {
        if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(player.connection, PlayerContextCardPayload.TYPE.id())) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    /** Sends an already-declared station cue only to current PM clients in this loaded level. */
    public static void sendStationWorkGesture(ServerLevel level, Mob actor, boolean active) {
        sendStationDuty(level, actor, active, active ? "HARVESTING:PREPARED" : "");
    }

    /**
     * Mirrors an already-owned station/travel phase to observers.  This is presentation only:
     * it never selects a target, advances a cursor, or grants a lease.
     */
    public static void sendStationDutyCue(ServerLevel level, Mob actor, String dutyPhase) {
        sendStationDuty(level, actor, false, dutyPhase);
    }

    private static void sendStationDuty(ServerLevel level, Mob actor, boolean active, String dutyPhase) {
        StationWorkGesturePayload payload = new StationWorkGesturePayload(actor.getId(), active, dutyPhase);
        for (ServerPlayer player : level.players()) {
            if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(player.connection, StationWorkGesturePayload.TYPE.id())) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    private static void receiveContextCard(PlayerContextCardPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            io.farfrontier.palemirror.internal.client.PaleMirrorContextCardClient.receive(payload);
        }
    }

    private static void receiveCombatGesture(CombatGesturePayload payload,IPayloadContext context) {
        if(FMLEnvironment.dist==Dist.CLIENT)io.farfrontier.palemirror.internal.client.PaleMirrorCombatClient.receive(payload);
    }

    private static void receiveStationWorkGesture(StationWorkGesturePayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            io.farfrontier.palemirror.internal.client.PaleMirrorStationWorkGestureClient.receive(payload);
        }
    }

}

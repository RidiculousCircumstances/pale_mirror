package io.farfrontier.palemirror.internal.frontier.v3.client;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.internal.client.PaleMirrorContextCardClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3PilotDiagnosticMatcher.containerContains;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3PilotDiagnosticMatcher.harvestComplete;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3PilotDiagnosticMatcher.increasedAtPath;
import static io.farfrontier.palemirror.internal.frontier.v3.client.FrontierV3PilotDiagnosticMatcher.matches;
/** Development-only visible pilot; no v3 API, server-state or world-file access. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID, value = Dist.CLIENT)
public final class FrontierV3TestPilotClient {
    private static final String SCENARIO_PROPERTY = "pale_mirror.frontier_v3.test_pilot.scenario";
    private static final String SERVER_PROPERTY = "pale_mirror.frontier_v3.test_pilot.server";
    private static final long CAPTURE_SETTLE_TICKS = 10L;
    private static JsonArray actions, setup, frames;
    private static final FrontierV3PilotPlayerHealth PLAYER_HEALTH=new FrontierV3PilotPlayerHealth();
    private static boolean runningSetup, subjectBound;
    private static int index;
    static long actionStartedTick = -1L;
    private static long actionStartedNanos = -1L;
    private static long anchorResolutionStartedNanos = -1L;
    private static long anchorResolutionLastRequestNanos = -1L;
    private static boolean breaking, placementAttempted; private static FrontierV3PilotItemActions itemUse;
    private static boolean visitSent;
    private static long visitChunkReadyTick = -1L;
    private static long visitChunkReadyNanos = -1L;
    private static FrontierV3PilotVisitIngress visitIngress;
    private static boolean visitHandshakeArmed; private static ObservedDiagnostic visitHandshakeBaseline;
    private static boolean containerOpenAttempted;
    private static boolean quickMoveAttempted;
    private static FrontierV3PilotInventoryActions.QuickMoveAttempt quickMoveState;
    private static boolean inspectSent;
    static boolean fastForwardSent;
    private static ObservedDiagnostic inspectBaseline;
    static ObservedDiagnostic fastForwardBaseline;
    static ObservedDiagnostic releaseProjectionBaseline;
    private static ObservedDiagnostic diagnosticWaitBaseline;
    static long diagnosticWaitRequestNanos;
    /**
     * A reconnect may deliver a current server receipt before its local world time catches up
     * to the previous segment. Receipt order, not cross-connection game time, fences a fresh
     * read-only diagnostic response.
     */
    private static long diagnosticReceiptSequence;
    private static boolean boardInteractionAttempted;
    private static String currentCausalMilestone;
    private static boolean entityInteractionAttempted;
    private static String interactedEntityCardTitle;
    private static int attackedEntityRuntimeId = -1;
    private static int entityAttackAttempts;
    private static float attackedEntityInitialHealth = Float.NaN;
    private static long lastEntityAttackTick = Long.MIN_VALUE;
    private static Vec3 lastAttackedEntityPosition;
    private static FrontierV3PilotCaptureBarrier captureBarrier;
    private static FrontierV3HarvestSemanticOracle harvestSemanticOracle;
    private static FrontierV3PilotRangedCover rangedCover;
    /** Local-only focus retained while the asynchronous X11 frame handshake is in flight. */
    private static Vec3 captureFocus;
    private static Entity captureEntity;
    static final Map<DiagnosticIdentity, ObservedDiagnostic> diagnostics = new HashMap<>();
    private FrontierV3TestPilotClient() { }
    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        String configured = System.getProperty(SCENARIO_PROPERTY, "");
        if (configured.isBlank()) return;
        try {
            FrontierV3PilotSessionControl.onLogin(Path.of(configured));
            FrontierV3PilotSessionControl.publishClientPrepared();
            FrontierV3PilotSessionControl.bindActiveConnection(event.getConnection());
            FrontierV3TestPilotScenario.Parsed scenario = FrontierV3TestPilotScenario.parse(Files.readString(Path.of(configured)));
            setup = scenario.setup(); actions = scenario.actions(); frames = scenario.frames();
            runningSetup = !setup.isEmpty(); subjectBound = false; index = 0; actionStartedTick = -1L;
            anchorResolutionStartedNanos = -1L; anchorResolutionLastRequestNanos = -1L;
            breaking = false; placementAttempted = false; itemUse = null; visitSent = false; FrontierV3PilotEntityVisit.reset();
                    visitChunkReadyTick = -1L; visitChunkReadyNanos = -1L; visitIngress = null; visitHandshakeArmed = false;
                    visitHandshakeBaseline = null;
            containerOpenAttempted = false; quickMoveAttempted = false; quickMoveState=null;
            inspectSent = false; inspectBaseline = null; fastForwardSent = false; fastForwardBaseline = null; releaseProjectionBaseline = null;
            diagnosticWaitBaseline = null; diagnosticWaitRequestNanos = 0L; currentCausalMilestone = null;
            boardInteractionAttempted = false;
            entityInteractionAttempted = false;
            attackedEntityRuntimeId = -1; entityAttackAttempts = 0; attackedEntityInitialHealth = Float.NaN; lastEntityAttackTick = Long.MIN_VALUE; lastAttackedEntityPosition = null;
            captureBarrier = null; captureFocus = null; captureEntity = null; diagnostics.clear(); PLAYER_HEALTH.clear(); FrontierV3PilotMotionObserver.reset(); FrontierV3PilotSettlementPopulationObserver.reset();
            harvestSemanticOracle = null; rangedCover = null;
            FrontierV3TestPilotPresentation.clear(Minecraft.getInstance());
            if (FrontierV3PilotSessionControl.resumed()) {
                FrontierV3PilotSessionControl.publishLifecycleSignal("same_client_reconnected_state_cleared", FrontierV3PilotSessionControl.lifecycleSegment(), new JsonObject());
            } else if (!runningSetup) {
                FrontierV3PilotSessionControl.publishLifecycleSignal("client_connected_fixture_ready", FrontierV3PilotSessionControl.lifecycleSegment(), new JsonObject());
            }
            FrontierV3PilotSessionControl.completeReconnect();
            PaleMirrorMod.LOGGER.info("PMV3_PILOT loaded scenario={} setup={} actions={} frames={}", configured, setup.size(), actions.size(), frames.size());
        } catch (IOException | IllegalArgumentException failure) {
            actions = null;
            PaleMirrorMod.LOGGER.error("PMV3_PILOT rejected scenario {}", configured, failure);
            if (FrontierV3PilotSessionControl.reconnectInFlight()) {
                FrontierV3PilotSessionControl.failPersistentLifecycle("persistent_reconnect_failed", failure);
            }
        }
    }
    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        // The first logout is an expected, runner-owned server restart. Preserve only the
        // already parsed test scenario until the replacement server has become ready; the next
        // login atomically reloads the runner-written second segment. Any ordinary logout still
        // resets all pilot state as before.
        if (FrontierV3PilotSessionControl.enabled() && FrontierV3PilotSessionControl.expectedLossArmed()) {
            try {
                FrontierV3PilotSessionControl.claimExpectedLoss(event.getConnection());
                clearExpectedLossTransientState();
                return;
            } catch (IOException | RuntimeException failure) {
                if (FrontierV3PilotSessionControl.expectedLossClaimed()) clearExpectedLossTransientState();
                FrontierV3PilotSessionControl.failPersistentLifecycle("expected_loss", failure); return;
            }
        }
        if (FrontierV3PilotSessionControl.expectedReconnectPredecessorDeparture(event.getConnection())) return;
        if (FrontierV3PilotSessionControl.reconnectFailureRequiresFatal()) {
            FrontierV3PilotSessionControl.failPersistentLifecycle("persistent_reconnect_lost",
                    new IllegalStateException("persistent pilot lost the replacement connection"));
            return;
        }
        if (FrontierV3PilotSessionControl.enabled()
                && (FrontierV3PilotSessionControl.awaitingResume() || FrontierV3PilotSessionControl.finalCloseRequested())) {
            if (FrontierV3PilotSessionControl.awaitingResume() || FrontierV3PilotSessionControl.finalCloseRequested()) {
                try {
                    FrontierV3PilotSessionControl.publishNormalDisconnectAcknowledgement(event.getConnection());
                } catch (IOException | RuntimeException failure) {
                    FrontierV3PilotSessionControl.failPersistentLifecycle("normal_disconnect", failure);
                    return;
                }
            }
            Minecraft.getInstance().options.keyUp.setDown(false); Minecraft.getInstance().options.keyJump.setDown(false);
            captureBarrier = null;
            diagnostics.clear(); PLAYER_HEALTH.clear();
            if (FrontierV3PilotSessionControl.finalCloseRequested()) {
                // This was a protocol-directed ordinary disconnect, not a supervisor SIGINT.
                Minecraft.getInstance().execute(Minecraft.getInstance()::stop);
            }
            return;
        }
        if (!FrontierV3PilotSessionControl.failUnexpectedActiveLoss()) {
            if (actions != null && (runningSetup || index < actions.size())) {
                PaleMirrorMod.LOGGER.error("PMV3_PILOT failed step={} type=disconnect reason=unexpected-active-connection-loss", index + 1);
                Minecraft.getInstance().execute(Minecraft.getInstance()::stop);
            }
            reset();
        }
    }
    /**
     * Retains pilot diagnostics but never renders server command feedback in
     * the visible test client.  The runner's JSONL and the client log remain
     * the diagnostic evidence; ordinary player chat is deliberately outside
     * this system-message-only development policy.
     */
    @SubscribeEvent
    public static void diagnostic(ClientChatReceivedEvent.System event) {
        if (actions == null) return;
        String message = event.getMessage().getString(); int marker = message.indexOf("PMV3_DIAG ");
        if (marker >= 0) {
            try {
                JsonObject value = JsonParser.parseString(message.substring(marker + "PMV3_DIAG ".length())).getAsJsonObject();
                if (value.has("kind") && value.has("id")) {
                    Minecraft minecraft = Minecraft.getInstance(); long tick = minecraft.level == null ? Long.MIN_VALUE : minecraft.level.getGameTime();
                    // Client/Gradle stdout and stderr are separate pipes. Preserve the action
                    // identity in the local evidence itself rather than inferring it from
                    // incidental cross-pipe log ordering in the Node runner.
                    if (!runningSetup && actionStartedTick >= 0L) FrontierV3PilotSessionControl.stampDiagnostic(value, index + 1, currentCausalMilestone);
                    diagnostics.put(new DiagnosticIdentity(value.get("kind").getAsString(), value.get("id").getAsString()),
                            new ObservedDiagnostic(tick, ++diagnosticReceiptSequence, value));
                    PaleMirrorMod.LOGGER.info("PMV3_PILOT_DIAGNOSTIC {}", value);
                }
            } catch (RuntimeException ignored) {
                // A malformed diagnostic remains absent from the terminal predicate.
            }
        }
        event.setCanceled(true);
    }
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (FrontierV3PilotGlfwAdmission.publishIfRequested(minecraft)) return;
        // `disconnect` clears the transport before every presentation reference is necessarily
        // retired.  Test the authoritative transport boundary first, so a stale LocalPlayer
        // cannot suppress the one authenticated reconnection after a normal server handoff.
        if (FrontierV3PersistentPilotReconnectAdmission.eligible(FrontierV3PilotSessionControl.awaitingResume(), minecraft.getConnection() != null)) {
            try {
                FrontierV3PersistentPilotTransport.reconnectIfRequested(minecraft, System.getProperty(SERVER_PROPERTY, ""));
            } catch (RuntimeException failure) {
                if (FrontierV3PilotSessionControl.reconnectRequestFailureRequiresFatal()) {
                    FrontierV3PilotSessionControl.failPersistentLifecycle("persistent_reconnect_failed", failure);
                }
            }
            return;
        }
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null) {
            try {
                FrontierV3PersistentPilotTransport.reconnectIfRequested(minecraft, System.getProperty(SERVER_PROPERTY, ""));
            } catch (RuntimeException failure) {
                if (FrontierV3PilotSessionControl.reconnectRequestFailureRequiresFatal()) {
                    FrontierV3PilotSessionControl.failPersistentLifecycle("persistent_reconnect_failed", failure);
                }
            }
            return;
        }
        if (actions == null || !FrontierV3PilotSessionControl.mayContinueScenarioActions()) return;
        if (FrontierV3PilotSessionControl.awaitingLifecycleFinalClose()) {
            FrontierV3PersistentPilotTransport.closeLifecycleIfRequested(minecraft);
            return;
        }
        if (FrontierV3PilotSessionControl.awaitingFinalClose()) {
            FrontierV3PersistentPilotTransport.closeIfRequested(minecraft);
            return;
        }
        // Receiving the target chunk is not the same as a player-ready viewport.
        // Do not interact or publish evidence behind Minecraft's terrain-loading screen.
        if (minecraft.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen) return;
        FrontierV3TestPilotPresentation.clear(minecraft);
        if (FrontierV3PilotSessionControl.expectedCrashSegment() && !FrontierV3PilotSessionControl.expectedLossArmed()) {
            try { if (FrontierV3PilotSessionControl.armExpectedLoss(runningSetup ? 0 : index)) return; }
            catch (IOException | RuntimeException failure) { FrontierV3PilotSessionControl.failPersistentLifecycle("expected_loss_arm", failure); return; }
        }
        if (captureBarrier != null) {
            advanceCaptureBarrier(minecraft);
            return;
        }
        if ((runningSetup && index >= setup.size()) || (!runningSetup && index >= actions.size())) return;
        JsonObject action = (runningSetup ? setup : actions).get(index).getAsJsonObject();
        String type = action.get("type").getAsString();
        long tick = minecraft.level.getGameTime();
        if (actionStartedTick < 0L) {
            actionStartedTick = tick;
            actionStartedNanos = System.nanoTime();
            anchorResolutionStartedNanos = System.nanoTime(); anchorResolutionLastRequestNanos = -1L;
            currentCausalMilestone = action.has("causalMilestone") ? action.get("causalMilestone").getAsString() : null;
            diagnosticWaitBaseline = "wait_until_diagnostic".equals(type)
                    ? diagnostics.get(new DiagnosticIdentity(action.get("view").getAsString(), action.get("id").getAsString())) : null;
            PaleMirrorMod.LOGGER.info("PMV3_PILOT step={} phase={} type={}", index + 1, runningSetup ? "setup" : "action", type);
        }
        try {
            switch (type) {
                case "wait" -> { if (tick - actionStartedTick >= action.get("ms").getAsLong() / 50L) advance(type); }
                case "wait_until_player_health" -> {
                    if(PLAYER_HEALTH.reached(minecraft.player.getHealth(),action))advance(type);
                    else timeout(minecraft,action,"server health packet did not reach the declared range: "+minecraft.player.getHealth());
                }
                case "wait_until_block" -> waitUntilBlock(minecraft, action);
                case "assert_complete_resource_site" -> assertCompleteResourceSite(minecraft, action);
                case "wait_until_diagnostic" -> waitUntilDiagnostic(minecraft, action);
                case "wait_until_harvest_result" -> waitUntilHarvestResult(minecraft, action);
                case "observe_harvest_semantics" -> observeHarvestSemantics(minecraft, action);
                case "wait_until_container_item" -> waitUntilContainerItem(minecraft, action);
                case "bind_combat_actor" -> {
                    if (!runningSetup || subjectBound) throw new IllegalStateException("combat subject already bound or evidence has begun");
                    if (FrontierV3PilotSubjectBinding.sample(minecraft, action, setup, actions, frames)) { subjectBound = true; advance(type); }
                }
                case "exercise_ranged_cover" -> {
                    if (rangedCover == null) rangedCover = new FrontierV3PilotRangedCover();
                    if (rangedCover.sample(minecraft, action)) { rangedCover = null; advance(type); }
                    else timeout(minecraft, action, "cover intervention did not reach the bound shot outcome");
                }
                case "assert_fixture" -> assertFixture(minecraft, action);
                case "visit" -> visit(minecraft, action);
                case "visit_nearest_entity" -> {
                    if(FrontierV3PilotEntityVisit.ready(minecraft,action))advance(type);
                    else timeout(minecraft,action,"player did not reach the named received setup entity");
                }
                case "assert_visible_block" -> assertVisibleBlock(minecraft, action);
                case "assert_visible_board" -> assertVisibleBoard(minecraft, action);
                case "assert_visible_entity" -> assertVisibleEntity(minecraft, action);
                case "interact_board" -> interactBoard(minecraft, action);
                case "interact_nearest_entity" -> interactNearestEntity(minecraft, action);
                case "attack_nearest_entity" -> attackNearestEntity(minecraft, action);
                case "fast_forward" -> waitForFastForward(minecraft, action);
                case "fast_forward_to_instant" -> waitForAbsoluteFastForward(minecraft, action);
                case "release_fast_forward_hold" -> releaseAbsoluteFastForwardHold(minecraft);
                case "destroy_equipment_carrier" -> {
                    var observed=diagnostics.get(new DiagnosticIdentity("actor",action.get("workerId").getAsString()));
                    if(observed==null)throw new IllegalStateException("exact destruction needs the preceding actor observation");
                    FrontierV3PilotInventoryActions.destroyEquipmentCarrier(minecraft,action,observed.value());advance(type);
                }
                case "command" -> { minecraft.player.connection.sendCommand(withoutSlash(action.get("command").getAsString())); advance(type); }
                case "inspect" -> inspect(minecraft, action);
                case "inspect_client_chunks" -> {
                    JsonObject value = FrontierV3PilotClientChunks.snapshot(minecraft, action);
                    FrontierV3PilotSessionControl.stampDiagnostic(value, index + 1, currentCausalMilestone);
                    PaleMirrorMod.LOGGER.info("PMV3_PILOT_DIAGNOSTIC {}", value);
                    advance(type);
                }
                case "look" -> lookAtPosition(minecraft, action);
                case "look_nearest_entity" -> lookNearestEntity(minecraft, action);
                case "observe_entity_motion" -> { if (FrontierV3PilotMotionObserver.observe(minecraft, action, actionStartedTick, index + 1, currentCausalMilestone)) advance(type); }
                case "observe_settlement_population" -> { if (FrontierV3PilotSettlementPopulationObserver.observe(minecraft, action, actionStartedTick, index + 1, currentCausalMilestone)) advance(type); }
                case "walk" -> walk(minecraft, action);
                case "break" -> {
                    BlockPos target = resolvedPosition(minecraft, action, "position");
                    if (target != null) breakBlock(minecraft, target, action);
                }
                case "place" -> placeBlock(minecraft, action);
                case "use_item_on" -> {
                    BlockPos target = resolvedPosition(minecraft, action, "position"); if (target == null) return;
                    if (itemUse == null) itemUse = new FrontierV3PilotItemActions(action);
                    if (itemUse.use(minecraft, target)) advance(type); else timeout(minecraft, action, "ordinary item use did not complete");
                }
                case "open_container" -> {
                    BlockPos target = resolvedPosition(minecraft, action, "position");
                    if (target != null) openContainer(minecraft, target, action.get("timeoutMs").getAsLong());
                }
                case "quick_move_from_inventory" -> quickMoveFromInventory(minecraft, action);
                case "attempt_player_drop" -> { FrontierV3PilotInventoryActions.attemptPlayerDrop(minecraft,action);advance(type); }
                case "click_menu_button" -> { FrontierV3PilotInventoryActions.clickMenuButton(minecraft, action); advance(type); }
                case "close_container" -> { minecraft.player.closeContainer(); advance(type); }
                case "quick_move_from_container" -> quickMoveFromContainer(minecraft, action);
                case "split_move_from_container" -> splitMoveFromContainer(minecraft, action);
                case "move_within_container" -> moveWithinContainer(minecraft, action);
                default -> throw new IllegalArgumentException("unsupported visible pilot action: " + type);
            }
        } catch (RuntimeException failure) {
            PaleMirrorMod.LOGGER.error("PMV3_PILOT failed step={} type={}", index + 1, type, failure);
            reset();
        }
    }
    private static void walk(Minecraft minecraft, JsonObject action) {
        BlockPos target = position(action, "position"); double radius = action.has("radius") ? action.get("radius").getAsDouble() : 1.0D;
        Vec3 current = minecraft.player.position();
        double dx = target.getX() + 0.5D - current.x, dz = target.getZ() + 0.5D - current.z;
        if (dx * dx + dz * dz <= radius * radius) { minecraft.options.keyUp.setDown(false); minecraft.options.keyJump.setDown(false); advance("walk"); return; }
        minecraft.player.setYRot((float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG));
        minecraft.options.keyUp.setDown(true);
        minecraft.options.keyJump.setDown(action.has("jump") && action.get("jump").getAsBoolean() && minecraft.player.horizontalCollision);
        if (action.has("timeoutMs")) timeout(minecraft, action, "player walk was obstructed before " + target);
    }
    private static void breakBlock(Minecraft minecraft, BlockPos target, JsonObject action) {
        if (action.has("holdTicks") && minecraft.level.getGameTime() - actionStartedTick >= action.get("holdTicks").getAsInt()) {
            minecraft.gameMode.stopDestroyBlock(); breaking = false; advance("break_aborted"); return;
        }
        if (minecraft.level.getBlockState(target).isAir()) { breaking = false; advance("break"); return; }
        Direction face = Direction.getNearest(minecraft.player.getEyePosition().subtract(Vec3.atCenterOf(target)));
        if (!breaking) { minecraft.gameMode.startDestroyBlock(target, face); breaking = true; }
        else minecraft.gameMode.continueDestroyBlock(target, face);
        timeout(minecraft, action, "ordinary block breaking did not complete at " + target);
    }
    /** Places one declared ordinary block through the normal client use-item-on-block packet. */
    private static void placeBlock(Minecraft minecraft, JsonObject action) {
        BlockPos target = resolvedPosition(minecraft, action, "position"); if (target == null) return;
        ResourceLocation itemId = ResourceLocation.parse(action.get("item").getAsString());
        var result = FrontierV3PilotItemActions.place(minecraft, target, itemId, placementAttempted);
        placementAttempted = result.attempted();
        if (result.complete()) { advance("place"); return; }
        timeout(minecraft, action, "ordinary placement did not produce " + itemId + " at " + target);
    }
    private static void openContainer(Minecraft minecraft, BlockPos target, long timeoutMs) {
        var result = FrontierV3PilotInventoryActions.openContainer(minecraft, target, containerOpenAttempted);
        containerOpenAttempted |= result.attempted();
        if (result.complete()) { advance("open_container"); return; }
        if ((minecraft.level.getGameTime() - actionStartedTick) * 50L >= timeoutMs) {
            throw new IllegalStateException("timed out opening ordinary container at " + target);
        }
    }
    private static void quickMoveFromInventory(Minecraft minecraft,JsonObject action){quickMove(minecraft,action,true);}
    private static void quickMoveFromContainer(Minecraft minecraft,JsonObject action){quickMove(minecraft,action,false);}
    private static void quickMove(Minecraft minecraft,JsonObject action,boolean intoContainer){
        if(minecraft.player.containerMenu==minecraft.player.inventoryMenu){timeout(minecraft,action,"container menu is not open");return;}
        var result=FrontierV3PilotInventoryActions.quickMove(minecraft,ResourceLocation.parse(action.get("item").getAsString()),action.get("count").getAsInt(),intoContainer,quickMoveState);
        quickMoveState=result.attempt();
        if(result.complete()){advance(intoContainer?"quick_move_from_inventory":"quick_move_from_container");return;}
        timeout(minecraft,action,"quick move: "+result.detail());
    }
    /**
     * Uses the same two ordinary menu clicks as a player splitting a chest stack: right-click
     * half into the carried slot, then left-click that exact portion into an empty inventory slot.
     */
    private static void splitMoveFromContainer(Minecraft minecraft, JsonObject action) {
        var result = FrontierV3PilotInventoryActions.splitMoveFromContainer(minecraft, action, quickMoveAttempted);
        quickMoveAttempted = result.attempted();
        if (result.complete()) { advance("split_move_from_container"); return; }
        timeout(minecraft, action, "ordinary split move did not retain exact source and player portions");
    }
    private static void moveWithinContainer(Minecraft minecraft, JsonObject action) {
        var result = FrontierV3PilotInventoryActions.moveWithinContainer(minecraft, action, quickMoveAttempted);
        quickMoveAttempted = result.attempted();
        if (result.complete()) { advance("move_within_container"); return; }
        timeout(minecraft, action, "ordinary chest reorder did not reach the declared destination slot");
    }
    private static void waitUntilBlock(Minecraft minecraft, JsonObject action) {
        BlockPos target = resolvedPosition(minecraft, action, "position");
        if (target != null && FrontierV3PilotPresentationAssertions.blockReady(minecraft, action, target, actionStartedTick))
            advance("wait_until_block");
    }

    private static void assertCompleteResourceSite(Minecraft minecraft, JsonObject action) {
        String siteId = action.get("siteId").getAsString();
        ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity("site", siteId));
        long tick = minecraft.level.getGameTime();
        if (observed == null) {
            if ((tick - actionStartedTick) % 20L == 0L) minecraft.player.connection.sendCommand("pale_mirror v3 inspect site " + siteId);
            timeout(minecraft, action, "timed out reading immutable site geometry " + siteId); return;
        }
        int completed = action.get("completedCropSlots").getAsInt();
        FrontierV3ResourceSiteFacilityProbe.Result result = FrontierV3ResourceSiteFacilityProbe.inspect(
                minecraft, observed.value(), completed, siteId);
        if (!result.current()) {
            timeout(minecraft, action, "client did not observe complete current facility " + siteId + "; observed=" + result); return;
        }
        JsonObject proof = new JsonObject(); proof.addProperty("schema", 1); proof.addProperty("kind", "resource_site_facility"); proof.addProperty("id", siteId);
        proof.addProperty("status", "ok"); proof.addProperty("cropSlots", 64); proof.addProperty("farmlandSlots", result.farmland());
        proof.addProperty("waterSlots", result.water()); proof.addProperty("airCropSlots", result.air()); proof.addProperty("wheatCropSlots", result.wheat());
        proof.addProperty("completedCropSlots", completed); proof.addProperty("clientPhysicalRead", true);
        FrontierV3PilotSessionControl.stampDiagnostic(proof, index + 1, currentCausalMilestone);
        diagnostics.put(new DiagnosticIdentity("resource_site_facility", siteId), new ObservedDiagnostic(tick, ++diagnosticReceiptSequence, proof));
        PaleMirrorMod.LOGGER.info("PMV3_PILOT_DIAGNOSTIC {}", proof); advance("assert_complete_resource_site");
    }
    private static void visit(Minecraft minecraft, JsonObject action) {
        FrontierV3PilotVisitTarget target = resolvedVisitTarget(minecraft, action, "position");
        if (target == null) return;
        if (action.has("offset")) {
            JsonObject offset = action.getAsJsonObject("offset");
            int x = offset.get("x").getAsInt(), y = offset.get("y").getAsInt(), z = offset.get("z").getAsInt();
            target = target.offset(x,y,z);
        }
        visit(minecraft, target, action.get("dimension").getAsString(), action.get("settleMs").getAsLong(), 120_000L, "visit", action);
    }
    private static void visit(Minecraft minecraft, FrontierV3PilotVisitTarget target, String dimension, long settleMs, long timeoutMs, String actionType, JsonObject action) {
        long tick = minecraft.level.getGameTime(); long now = System.nanoTime(); if (visitIngress == null) visitIngress = new FrontierV3PilotVisitIngress(dimension);
        JsonObject handshake = action.getAsJsonObject("demandHandshake"); if (handshake != null && !visitHandshakeArmed) { String request = handshake.get("request").getAsString(), assault = handshake.get("assault").getAsString();
            visitHandshakeBaseline = diagnostics.get(new DiagnosticIdentity("demand_handshake", request)); FrontierV3PilotDemandReceiptTransition.Arm arm =
                    new FrontierV3PilotDemandReceiptTransition.Arm(visitCorrelation(), request, assault, dimension, target.teleportAnchor());
            if (visitIngress.requestServerReceipt(arm.correlation())) minecraft.player.connection.sendCommand(FrontierV3PilotDemandReceiptTransition.armCommand(arm));
            visitHandshakeArmed = true; visitSent = true; return; }
        if (!visitSent) { String username = minecraft.player.getGameProfile().getName();
            minecraft.player.connection.sendCommand(crossDimensionVisitCommand(username, dimension, target));
            visitSent = true; return; }
        String clientDimension = minecraft.level.dimension().location().toString();
        boolean targetChunkPresent = clientDimension.equals(dimension)
                && FrontierV3ClientChunkReadiness.received(minecraft.level, target.teleportAnchor());
        visitIngress.observe(clientDimension, targetChunkPresent,
                target.normalizeObservation(minecraft.player.blockPosition(), minecraft.player.getOnPos()));
        boolean ready = visitIngress.arrivedAt(target.expectedClientFeet()) && target.exactPointReached(minecraft.player.position());
        if (ready) { if (handshake != null) {
                String request = handshake.get("request").getAsString(), assault = handshake.get("assault").getAsString();
                JsonObject handoff = handshake.getAsJsonObject("handoff"); BlockPos expectedHandoff = new BlockPos(handoff.get("x").getAsInt(), handoff.get("y").getAsInt(), handoff.get("z").getAsInt());
                ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity("demand_handshake", request));
                if (observed != null && observed != visitHandshakeBaseline) {
                    if (FrontierV3PilotDemandHandshake.mayAdvance(visitIngress, true, observed.value(), request, assault, dimension, expectedHandoff,
                            minecraft.player.getUUID().toString())) { emitVisitIngress(request); advance(actionType); return; }
                    throw new IllegalStateException("server-thread demand handshake failed: " + observed.value());
                }
            } else { if (visitChunkReadyNanos < 0L) { visitChunkReadyTick = tick; visitChunkReadyNanos = now; }
                if (FrontierV3PilotAnchorResolutionDeadline.timedOut(now, visitChunkReadyNanos, settleMs)) { advance(actionType); return; } }
        } else { visitChunkReadyTick = -1L; visitChunkReadyNanos = -1L; }
        if (FrontierV3PilotAnchorResolutionDeadline.timedOut(now, anchorResolutionStartedNanos, timeoutMs)) {
            throw new IllegalStateException(FrontierV3PilotVisitIngress.timeoutDetail(dimension, target, visitIngress));
        }
    }
    /**
     * Transfer the actual connected player as the command executor before selecting the
     * destination dimension.  A bare {@code execute in} can acknowledge a coordinate change
     * server-side without emitting the player's cross-dimension transition packet on a later
     * COLD re-entry; {@code @s} binds both halves to the one ordinary client connection.
     */
    static String crossDimensionVisitCommand(String username, String dimension, FrontierV3PilotVisitTarget target) {
        String coordinates=target.exactPosition().map(point->point.x+" "+point.y+" "+point.z)
                .orElseGet(()->target.teleportAnchor().getX()+" "+target.teleportAnchor().getY()+" "+target.teleportAnchor().getZ());
        return "execute as " + username + " in " + dimension + " run tp @s "
                + coordinates;
    }
    private static void emitVisitIngress(String request) { JsonObject value = visitIngress.receipt(request);
        FrontierV3PilotSessionControl.stampDiagnostic(value, index + 1, currentCausalMilestone); PaleMirrorMod.LOGGER.info("PMV3_PILOT_DIAGNOSTIC {}", value); }
    private static FrontierV3PilotDemandReceiptTransition.Correlation visitCorrelation() { try { return new FrontierV3PilotDemandReceiptTransition.Correlation(
            FrontierV3PilotSessionControl.runId(), index + 1, java.util.UUID.randomUUID().toString()); } catch (IOException failure) { throw new IllegalStateException("pilot visit correlation is unavailable", failure); } }
    private static void assertVisibleBlock(Minecraft minecraft, JsonObject action) {
        BlockPos expected = resolvedPosition(minecraft, action, "position");
        if (expected == null) return;
        // Teleport acknowledgement can carry the last server-facing yaw one client tick after a
        // preceding look action.  Keep this read-only presentation assertion aimed locally while
        // waiting; it still requires the actual target state in the rendered client level.
        look(minecraft, expected);
        captureEntity = null; captureFocus = Vec3.atCenterOf(expected);
        Vec3 delta = Vec3.atCenterOf(expected).subtract(minecraft.player.getEyePosition());
        double distance = delta.length();
        boolean aimed = distance > 0.0D && distance <= 128.0D
                && minecraft.player.getViewVector(1.0F).normalize().dot(delta.scale(1.0D / distance)) >= Math.cos(Math.toRadians(5.0D));
        if (!minecraft.level.getBlockState(expected).isAir() && aimed && minecraft.levelRenderer.isSectionCompiled(expected)) {
            advance("assert_visible_block"); return;
        }
        if ((minecraft.level.getGameTime() - actionStartedTick) * 50L >= action.get("timeoutMs").getAsLong()) {
            throw new IllegalStateException("camera never targeted visible block " + expected
                    + "; clientBlock=" + minecraft.level.getBlockState(expected)
                    + " sectionCompiled=" + minecraft.levelRenderer.isSectionCompiled(expected)
                    + " aimed=" + aimed + " distance=" + distance
                    + " eye=" + minecraft.player.getEyePosition()
                    + " view=" + minecraft.player.getViewVector(1.0F));
        }
    }
    /**
     * Proves a named owned board is in the local rendered entity set, near its
     * expected semantic anchor and inside the player-facing camera cone. It is
     * deliberately a presentation assertion only: no board/level mutation is
     * possible through this pilot.
     */
    private static void assertVisibleBoard(Minecraft minecraft, JsonObject action) {
        BlockPos anchor = resolvedPosition(minecraft, action, "position");
        if (anchor == null) return;
        FrontierV3PilotPresentationAssertions.assertVisibleBoard(minecraft, action, actionStartedTick, anchor,
                value -> look(minecraft, value), value -> { captureEntity = null; captureFocus = Vec3.atCenterOf(value); }, FrontierV3TestPilotClient::advance);
    }
    /** Presentation-only proof: the player camera sees a locally rendered ordinary entity, not a server-selected UUID. */
    private static void assertVisibleEntity(Minecraft minecraft, JsonObject action) {
        ResourceLocation expectedType = ResourceLocation.parse(action.get("entityType").getAsString());
        String expectedName = FrontierV3PilotPresentationName.resolve(minecraft, action);
        if (expectedName == null) { timeout(minecraft, action, "entity name diagnostic unavailable"); return; }
        double maxDistance = action.has("maxDistance") ? action.get("maxDistance").getAsDouble() : 64.0D;
        double maxAngle = Math.cos(Math.toRadians(action.has("maxAngleDeg") ? action.get("maxAngleDeg").getAsDouble() : 50.0D));
        Vec3 eye = minecraft.player.getEyePosition(); Vec3 view = minecraft.player.getViewVector(1.0F).normalize();
        boolean visible = minecraft.level.getEntitiesOfClass(Entity.class, minecraft.player.getBoundingBox().inflate(maxDistance), entity -> {
            if (entity.isRemoved() || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(expectedType)
                    // A hidden nameplate does not make the received body invisible.
                    || entity.isInvisibleTo(minecraft.player)
                    || entity.getCustomName() == null || !entity.getCustomName().getString().contains(expectedName)
                    || !minecraft.player.hasLineOfSight(entity)
                    || action.has("pose")&&!entity.getPose().name().equals(action.get("pose").getAsString())
                    || action.has("vehicleType") && (entity.getVehicle() == null || !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getVehicle().getType())
                        .toString().equals(action.get("vehicleType").getAsString()))
                    || action.has("mealItem") && (!(entity instanceof net.minecraft.world.entity.npc.Villager villager)
                        || !io.farfrontier.palemirror.internal.client.PaleMirrorResidentMealClient.displayedFood(villager)
                            .map(value -> value.toString().equals(action.get("mealItem").getAsString())).orElse(false))
                    || action.has("routineKind") && (!(entity instanceof net.minecraft.world.entity.npc.Villager resident)
                        || !io.farfrontier.palemirror.internal.client.PaleMirrorResidentRoutineClient.displayedKind(resident).equals(action.get("routineKind").getAsString()))) return false;
            Vec3 delta = entity.position().subtract(eye); double distance = delta.length();
            return distance > 0.0D && distance <= maxDistance && view.dot(delta.scale(1.0D / distance)) >= maxAngle;
        }).stream().findFirst().isPresent();
        if (visible) { advance("assert_visible_entity"); return; }
        timeout(minecraft, action, "camera never saw local entity " + expectedType + " named " + expectedName
                + "; candidates=" + FrontierV3TestPilotPresentation.localEntityEvidence(minecraft, expectedType, expectedName, maxDistance)
                + "; view=" + Math.round(view.x * 100.0D) + "," + Math.round(view.y * 100.0D) + "," + Math.round(view.z * 100.0D));
    }
    /** Rotates only the local test camera towards one locally rendered named body. */
    private static void lookNearestEntity(Minecraft minecraft,JsonObject action){
        Entity target=FrontierV3TestPilotPresentation.nearestVisibleNamedEntity(minecraft,action);
        if(target==null){timeout(minecraft,action,"no visible received entity for "+action.get("nameContains"));return;}
        // Direct local rotation updates the render view; inherited Entity.lookAt does not reliably do so.
        captureEntity=target;captureFocus=target.getBoundingBox().getCenter();look(minecraft,captureFocus);advance("look_nearest_entity");
    }
    /**
     * Uses Minecraft's normal entity interaction packet and waits for its local, optional
     * presentation receipt.  The card itself remains noncanonical; the semantic board is the
     * durable physical explanation and was already verified before this click.
     */
    private static void interactBoard(Minecraft minecraft, JsonObject action) {
        BlockPos anchor = position(action, "position"); String expectedText = action.get("text").getAsString();
        double radius = action.has("radius") ? action.get("radius").getAsDouble() : 3.0D;
        Display.TextDisplay board = minecraft.level.getEntitiesOfClass(Display.TextDisplay.class,
                minecraft.player.getBoundingBox().inflate(action.has("maxDistance") ? action.get("maxDistance").getAsDouble() : 64.0D), display ->
                        display.getCustomName() != null && display.getCustomName().getString().contains(expectedText)
                                && display.position().distanceToSqr(Vec3.atCenterOf(anchor)) <= radius * radius)
                .stream().findFirst().orElse(null);
        if (board == null) { timeout(minecraft, action, "no visible named board was available for ordinary interaction"); return; }
        if (!boardInteractionAttempted) {
            if (action.has("blockPosition")) {
                BlockPos clicked = position(action, "blockPosition");
                minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(clicked),
                                net.minecraft.core.Direction.NORTH, clicked, false));
            } else minecraft.gameMode.interact(minecraft.player, board, InteractionHand.MAIN_HAND);
            boardInteractionAttempted = true;
        }
        if (PaleMirrorContextCardClient.hasActiveTitle(action.get("title").getAsString())) {
            advance("interact_board"); return;
        }
        timeout(minecraft, action, "timed out waiting for the contextual board card");
    }
    /**
     * Sends one ordinary entity-interaction packet to the nearest locally
     * rendered entity of the declared type. This has no server-side entity
     * selection or UUID authority; the server still validates the action.
     */
    private static void interactNearestEntity(Minecraft minecraft, JsonObject action) {
        ResourceLocation expectedType = ResourceLocation.parse(action.get("entityType").getAsString());
        double maximum = action.has("maxDistance") ? action.get("maxDistance").getAsDouble() : 16.0D;
        Entity target = minecraft.level.getEntitiesOfClass(Entity.class, minecraft.player.getBoundingBox().inflate(maximum), entity ->
                        !entity.isRemoved() && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(expectedType))
                .stream().sorted(java.util.Comparator.comparingDouble((Entity entity) -> entity.distanceToSqr(minecraft.player))
                        .thenComparing(Entity::getUUID)).findFirst().orElse(null);
        if (target == null) { timeout(minecraft, action, "no nearby ordinary entity of type " + expectedType); return; }
        if (!entityInteractionAttempted) {
            interactedEntityCardTitle = target.getCustomName() == null ? null
                    : target.getCustomName().getString().split("\n", 2)[0];
            FrontierV3PilotEntityInteraction.interact(minecraft, target,
                    action.has("secondaryUse") && action.get("secondaryUse").getAsBoolean());
            entityInteractionAttempted = true;
        }
        if (action.has("expectContextCard") && action.get("expectContextCard").getAsBoolean()) {
            if (PaleMirrorContextCardClient.hasActiveTitle(interactedEntityCardTitle)) {
                advance("interact_nearest_entity"); return;
            }
            timeout(minecraft, action, "timed out receiving the inspected entity's named contextual card");
            return;
        }
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) { advance("interact_nearest_entity"); return; }
        timeout(minecraft, action, "timed out opening ordinary entity container " + expectedType);
    }
    /**
     * Repeats ordinary client attack packets against one initially nearest,
     * locally rendered entity. The scenario never supplies an entity UUID or
     * server-side target; after the first local choice, the client keeps that
     * same body so a death cannot spill into a second nearby resident. If that
     * body walks a few blocks away, the normal client holds forward towards it
     * rather than silently selecting another target.
     */
    private static void attackNearestEntity(Minecraft minecraft, JsonObject action) {
        ResourceLocation expectedType = ResourceLocation.parse(action.get("entityType").getAsString());
        String expectedName = FrontierV3PilotPresentationName.resolve(minecraft, action);
        if (action.has("nameContains") && expectedName == null) { timeout(minecraft, action, "entity name diagnostic unavailable"); return; }
        double maximum = action.has("maxDistance") ? action.get("maxDistance").getAsDouble() : 8.0D;
        int maximumAttempts = action.get("maxAttacks").getAsInt();
        boolean requireRemoval = action.has("requireRemoval") && action.get("requireRemoval").getAsBoolean();
        boolean requireDamage = action.has("requireDamage") && action.get("requireDamage").getAsBoolean();
        Entity target;
        if (attackedEntityRuntimeId < 0) {
            target = minecraft.level.getEntitiesOfClass(Entity.class, minecraft.player.getBoundingBox().inflate(maximum), entity ->
                            !entity.isRemoved() && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(expectedType)
                                    && FrontierV3PilotEntityIdentity.matches(minecraft,action,entity)
                                    && (expectedName == null || entity.getCustomName() != null && entity.getCustomName().getString().contains(expectedName)))
                    .stream().sorted(java.util.Comparator.comparingDouble((Entity entity) -> entity.distanceToSqr(minecraft.player))
                            .thenComparing(Entity::getUUID)).findFirst().orElse(null);
            if (target == null) { timeout(minecraft, action, "no nearby ordinary entity of type " + expectedType); return; }
            if (requireDamage && !(target instanceof LivingEntity)) throw new IllegalStateException("damage receipt requires a living entity");
            attackedEntityRuntimeId = target.getId();
            if (requireDamage) attackedEntityInitialHealth = ((LivingEntity) target).getHealth();
        } else {
            target = minecraft.level.getEntity(attackedEntityRuntimeId);
            // A normal death packet reaches the client before Minecraft necessarily removes
            // the corpse entity from its local index.  The pilot must treat that ordinary
            // dead body as completion, otherwise a test can spin forever waiting for removal.
            if (target == null || target.isRemoved() || !requireRemoval && target instanceof LivingEntity living && !living.isAlive()) {
                // A dead or removed target is the terminal physical result of this bounded
                // interaction.  Do not make completion depend on walking back to a corpse:
                // its local presentation/removal timing is not part of the domain contract.
                advance("attack_nearest_entity"); return;
            }
            if (!BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).equals(expectedType)
                    || expectedName != null && (target.getCustomName() == null || !target.getCustomName().getString().contains(expectedName))) {
                throw new IllegalStateException("selected ordinary entity changed its permitted type/name");
            }
        }
        if (requireRemoval && entityAttackAttempts >= maximumAttempts) {
            minecraft.options.keyUp.setDown(false);
            timeout(minecraft, action, "attack budget exhausted; selected entity has not been removed");
            return;
        }
        lastAttackedEntityPosition = target.position();
        double distanceSquared = target.distanceToSqr(minecraft.player);
        if (distanceSquared > (maximum + 8.0D) * (maximum + 8.0D)) {
            throw new IllegalStateException("selected ordinary entity left the bounded local pursuit range");
        }
        if (distanceSquared > 3.5D * 3.5D) {
            Vec3 current = minecraft.player.position(); Vec3 targetPosition = target.position();
            minecraft.player.setYRot((float) (Mth.atan2(current.x - targetPosition.x, targetPosition.z - current.z) * Mth.RAD_TO_DEG));
            minecraft.options.keyUp.setDown(true);
            return;
        }
        minecraft.options.keyUp.setDown(false);
        long tick = minecraft.level.getGameTime();
        if (entityAttackAttempts < maximumAttempts && (lastEntityAttackTick == Long.MIN_VALUE || tick - lastEntityAttackTick >= 12L)) {
            if(requireDamage && entityAttackAttempts==0 && target instanceof LivingEntity living) {
                if(living.hurtTime>0) { timeout(minecraft,action,"waiting for the native hurt invulnerability window"); return; }
                attackedEntityInitialHealth=living.getHealth();
            }
            minecraft.gameMode.attack(minecraft.player, target);
            minecraft.player.swing(InteractionHand.MAIN_HAND); // Normal clicks send visible intent as well as damage.
            entityAttackAttempts++;
            lastEntityAttackTick = tick;
        }
        if (!requireRemoval && entityAttackAttempts >= maximumAttempts) {
            if (!requireDamage || target instanceof LivingEntity living && living.getHealth() < attackedEntityInitialHealth) {
                advance("attack_nearest_entity"); return;
            }
            timeout(minecraft, action, "ordinary attack did not lower the selected entity's health");
            return;
        }
        timeout(minecraft, action, "timed out attacking ordinary entity " + expectedType);
    }
    /** Walks only to the final locally rendered position of the already selected ordinary target. */
    private static boolean approach(Minecraft minecraft, Vec3 target, double radius) {
        Vec3 current = minecraft.player.position(); double dx = target.x - current.x, dz = target.z - current.z;
        if (dx * dx + dz * dz <= radius * radius) { minecraft.options.keyUp.setDown(false); return false; }
        minecraft.player.setYRot((float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG)); minecraft.options.keyUp.setDown(true);
        return true;
    }
    /**
     * Polls the existing read-only diagnostic command until a fresh exact predicate arrives.
     * A declared sub-second cadence is reserved for a bounded visible HOT hand-off whose
     * physical ownership can legitimately last fewer than twenty client ticks; it neither
     * changes canonical time nor creates an actor or a scene.
     */
    private static void waitUntilDiagnostic(Minecraft minecraft, JsonObject action) {
        String view = action.get("view").getAsString(); String id = action.get("id").getAsString(); long tick = minecraft.level.getGameTime();
        ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity(view, id));
        boolean increased = !action.has("requireIncreaseAt") || diagnosticWaitBaseline != null && observed != null && increasedAtPath(diagnosticWaitBaseline.value(), observed.value(), action.get("requireIncreaseAt").getAsString());
        boolean changed = !action.has("requireChangeAt") || diagnosticWaitBaseline != null && observed != null
                && FrontierV3PilotDiagnosticMatcher.changedAtPath(diagnosticWaitBaseline.value(), observed.value(), action.get("requireChangeAt").getAsString());
        boolean freshReceipt = observed != null && (diagnosticWaitBaseline == null
                || observed.receiptSequence() > diagnosticWaitBaseline.receiptSequence());
        if (freshReceipt && matches(observed.value(), action.getAsJsonObject("expect")) && increased && changed) { advance("wait_until_diagnostic"); return; }
        long pollNanos = action.has("pollIntervalMs") ? action.get("pollIntervalMs").getAsLong() * 1_000_000L : 1_000_000_000L;
        if (System.nanoTime() - diagnosticWaitRequestNanos >= pollNanos) { minecraft.player.connection.sendCommand("pale_mirror v3 inspect " + view + (id.isBlank() ? "" : " " + id)); diagnosticWaitRequestNanos = System.nanoTime(); }
        long timeoutMs = action.get("timeoutMs").getAsLong();
        if (elapsedWallMillis() >= timeoutMs) throw new IllegalStateException("timed out waiting for diagnostic " + view + " " + id + " predicate=" + action.get("expect") + " lastObserved=" + (observed == null ? "UNOBSERVED" : observed.value()));
    }
    /** Waits for the server-owned terminal receipt before allowing a following visible action. */
    private static void waitForFastForward(Minecraft minecraft, JsonObject action) {
        FrontierV3PilotFastForwardActions.waitForFastForward(minecraft, action);
    }
    private static void waitForAbsoluteFastForward(Minecraft minecraft, JsonObject action) {
        FrontierV3PilotFastForwardActions.waitForAbsoluteFastForward(minecraft, action);
    }
    private static void releaseAbsoluteFastForwardHold(Minecraft minecraft) {
        FrontierV3PilotFastForwardActions.releaseAbsoluteFastForwardHold(minecraft);
    }
    private static void inspect(Minecraft minecraft, JsonObject action) {
        String view = action.get("view").getAsString(); String id = action.get("id").getAsString();
        ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity(view, id));
        if (!inspectSent) {
            inspectBaseline = observed;
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect " + view + (id.isBlank() ? "" : " " + id));
            inspectSent = true;
        }
        else if (observed != null && observed != inspectBaseline) { advance("inspect"); return; }
        if ((minecraft.level.getGameTime() - actionStartedTick) * 50L >= 30_000L) {
            throw new IllegalStateException("timed out awaiting read-only diagnostic " + view + " " + id);
        }
    }
    /**
     * Waits for one complete physical harvest result: the durable intent carries an exact
     * receipt for its named wheat identity and that worker's terminal lineage is confirmed. The
     * stack may already have become a real production input, so current item custody is not
     * evidence that the completed receipt did or did not happen. Independent crop growth and
     * another worker's activity cannot redefine completion of this exact job.
     */
    private static void waitUntilHarvestResult(Minecraft minecraft, JsonObject action) {
        String siteId = action.get("siteId").getAsString(); String intentId = action.get("intentId").getAsString(); String itemId = action.get("itemId").getAsString();
        long tick = minecraft.level.getGameTime();
        ObservedDiagnostic site = diagnostics.get(new DiagnosticIdentity("site", siteId));
        ObservedDiagnostic intent = diagnostics.get(new DiagnosticIdentity("intent", intentId));
        if (fresh(site) && fresh(intent) && harvestComplete(site.value(), intent.value(), itemId)) {
            advance("wait_until_harvest_result"); return;
        }
        if ((tick - actionStartedTick) % 20L == 0L) {
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect site " + siteId);
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect intent " + intentId);
            if (action.has("settlementId")) minecraft.player.connection.sendCommand("pale_mirror v3 inspect settlement " + action.get("settlementId").getAsString());
            // The terminal outcome is owned by site/intent/item, but a duration-bearing scene
            // also needs its named worker's lease/body evidence when it is still pending.  This
            // is read-only scenario telemetry; it neither selects a replacement worker nor
            // changes admission.
            if (action.has("workerId")) minecraft.player.connection.sendCommand("pale_mirror v3 inspect actor " + action.get("workerId").getAsString());
        }
        long timeoutMs = action.get("timeoutMs").getAsLong();
        if (elapsedWallMillis() >= timeoutMs) {
            throw new IllegalStateException("timed out waiting for confirmed harvest site=" + siteId + " intent=" + intentId + " item=" + itemId);
        }
    }

    /**
     * Bounded online oracle for the graphical product preflight.  It intentionally begins with
     * only the current site: its job, worker, intent and lease are read from that exact current
     * relation, rather than reconstructed from an epoch-shaped identifier.  Its duration and
     * stall bounds are canonical simulation ticks, never the client's render ticks: a slow
     * diagnostic transport must not turn an in-flight scene into a false rejection.  It fails
     * in the client before a stalled or
     * falsely-labelled field can be accepted as a player story.
     */
    private static void observeHarvestSemantics(Minecraft minecraft, JsonObject action) {
        if (harvestSemanticOracle == null) harvestSemanticOracle = new FrontierV3HarvestSemanticOracle(action);
        FrontierV3HarvestSemanticOracle.Result result = harvestSemanticOracle.sample(minecraft, diagnostics);
        if (result == FrontierV3HarvestSemanticOracle.Result.PASS) {
            harvestSemanticOracle.publish("PASS");
            advance("observe_harvest_semantics");
        }
    }
    /** Waits for a precise canonical slot-owned stack without needing its generated item identity. */
    private static void waitUntilContainerItem(Minecraft minecraft, JsonObject action) {
        String containerId = action.get("containerId").getAsString(); long tick = minecraft.level.getGameTime();
        ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity("container", containerId));
        if (fresh(observed) && containerContains(observed.value(), action)) { advance("wait_until_container_item"); return; }
        if ((tick - actionStartedTick) % 20L == 0L) minecraft.player.connection.sendCommand("pale_mirror v3 inspect container " + containerId);
        timeout(minecraft, action, "timed out waiting for exact container ingress " + containerId);
    }
    static boolean fresh(ObservedDiagnostic observed) { return observed != null && observed.tick() >= actionStartedTick; }
    /** A fixture is only a bounded read-only precondition; it cannot arrange or mutate the world. */
    private static void assertFixture(Minecraft minecraft, JsonObject action) {
        long tick = minecraft.level.getGameTime(); JsonArray checks = action.getAsJsonArray("checks"); boolean allMatch = true;
        for (JsonElement element : checks) {
            JsonObject check = element.getAsJsonObject(); String view = check.get("view").getAsString(); String id = check.get("id").getAsString();
            ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity(view, id));
            if (observed == null || observed.tick() < actionStartedTick || !matches(observed.value(), check.getAsJsonObject("expect"))) allMatch = false;
        }
        if (allMatch) { advance("assert_fixture"); return; }
        if ((tick - actionStartedTick) % 20L == 0L) {
            for (JsonElement element : checks) {
                JsonObject check = element.getAsJsonObject(); String view = check.get("view").getAsString(); String id = check.get("id").getAsString();
                minecraft.player.connection.sendCommand("pale_mirror v3 inspect " + view + (id.isBlank() ? "" : " " + id));
            }
        }
        if ((tick - actionStartedTick) * 50L >= action.get("timeoutMs").getAsLong()) throw new IllegalStateException("fixture preconditions did not converge: " + checks + " observed="
                + checks.asList().stream().map(value -> { var c = value.getAsJsonObject(); return diagnostics.get(new DiagnosticIdentity(c.get("view").getAsString(), c.get("id").getAsString())); }).toList());
    }
    private static void timeout(Minecraft minecraft, JsonObject action, String detail) {
        if (elapsedWallMillis() >= action.get("timeoutMs").getAsLong()) throw new IllegalStateException(detail);
    }
    static long elapsedWallMillis() { return actionStartedNanos < 0L ? 0L : (System.nanoTime() - actionStartedNanos) / 1_000_000L; }
    private static void look(Minecraft minecraft, BlockPos target) {
        look(minecraft, Vec3.atCenterOf(target));
    }
    /** Updates the local render camera only; no target UUID or server selection is involved. */
    static void look(Minecraft minecraft, Vec3 target) {
        Vec3 eye = minecraft.player.getEyePosition();
        Vec3 delta = target.subtract(eye);
        minecraft.player.setYRot((float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG));
        minecraft.player.setXRot((float) -(Mth.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z)) * Mth.RAD_TO_DEG));
    }
    /** Looks at a literal coordinate or one declared immutable, read-only field anchor. */
    private static void lookAtPosition(Minecraft minecraft, JsonObject action) {
        BlockPos target = resolvedPosition(minecraft, action, action.has("at") ? "at" : "position");
        if (target == null) return;
        look(minecraft, target);
        captureEntity = null; captureFocus = Vec3.atCenterOf(target);
        advance("look");
    }
    /** Preserves the diagnostic's coordinates; cell and native-point semantics are applied by the caller. */
    private static Vec3 resolvedCoordinates(Minecraft minecraft, JsonObject action, String field) {
        JsonObject value = Objects.requireNonNull(action.getAsJsonObject(field), field + " position");
        if (value.has("x") && value.has("y") && value.has("z")) {
            return FrontierV3PilotSemanticAnchors.coordinates(value);
        }
        JsonObject reference = value.getAsJsonObject("diagnostic");
        if (reference == null) throw new IllegalArgumentException(field + " requires a literal coordinate or named diagnostic anchor");
        String view = reference.get("view").getAsString(); String id = reference.get("id").getAsString();
        String diagnosticField = reference.get("field").getAsString();
        ObservedDiagnostic observed = diagnostics.get(new DiagnosticIdentity(view, id));
        if (observed != null) {
            JsonObject anchor = FrontierV3ResourceSiteFacilityProbe.anchor(observed.value(), diagnosticField);
            if (anchor == null || !anchor.has("x") || !anchor.has("y") || !anchor.has("z")) {
                throw new IllegalStateException(view + " diagnostic lacks " + diagnosticField + " for " + id);
            }
            var resolved = FrontierV3PilotSemanticAnchors.coordinates(anchor);
            if (!value.has("offset")) return resolved;
            var delta = value.getAsJsonObject("offset");
            return resolved.add(delta.get("x").getAsInt(), delta.get("y").getAsInt(), delta.get("z").getAsInt());
        }
        long now = System.nanoTime();
        if (FrontierV3PilotAnchorResolutionDeadline.pollDue(now, anchorResolutionLastRequestNanos)) {
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect " + view + " " + id);
            anchorResolutionLastRequestNanos = now;
        }
        if (FrontierV3PilotAnchorResolutionDeadline.timedOut(now, anchorResolutionStartedNanos,
                FrontierV3TestPilotTimeouts.resolutionTimeoutMillis(action))) {
            throw new IllegalStateException("timed out reading current " + view + " anchor " + id);
        }
        return null;
    }
    /** Block-targeted actions use the containing cell, including for negative native coordinates. */
    static BlockPos resolvedPosition(Minecraft minecraft, JsonObject action, String field) {
        var coordinates=resolvedCoordinates(minecraft,action,field);
        return coordinates==null?null:BlockPos.containing(coordinates);
    }
    /** Resolves an ordinary visit without conflating a structural support surface with body feet. */
    private static FrontierV3PilotVisitTarget resolvedVisitTarget(Minecraft minecraft, JsonObject action, String field) {
        JsonObject value = Objects.requireNonNull(action.getAsJsonObject(field), field + " position");
        Vec3 resolved = resolvedCoordinates(minecraft, action, field);
        if (resolved == null) return null;
        return FrontierV3PilotSemanticAnchors.visitTarget(value, resolved);
    }
    private static BlockPos position(JsonObject action, String field) {
        JsonObject value = Objects.requireNonNull(action.getAsJsonObject(field), field + " position");
        return new BlockPos(value.get("x").getAsInt(), value.get("y").getAsInt(), value.get("z").getAsInt());
    }
    private static String withoutSlash(String value) { return value.startsWith("/") ? value.substring(1) : value; }
    static void advance(String type) {
        quickMoveState=null;
        String phase = runningSetup ? "setup" : "action";
        PaleMirrorMod.LOGGER.info("PMV3_PILOT complete {} step={} type={}", phase, index + 1, type);
        int completedAction = runningSetup ? 0 : index + 1;
        JsonObject reachedFrame = runningSetup ? null : frameAfter(completedAction);
        index++; actionStartedTick = -1L; actionStartedNanos = -1L; anchorResolutionStartedNanos = -1L; anchorResolutionLastRequestNanos = -1L;
        // Each observation owns its exact job/worker and fresh progress window.
        // A prior PASS must never satisfy another field or a later harvest epoch.
        harvestSemanticOracle = null; rangedCover = null;
        currentCausalMilestone = null; breaking = false; placementAttempted = false; itemUse = null;
        visitSent = false; FrontierV3PilotEntityVisit.reset(); visitChunkReadyTick = -1L; visitChunkReadyNanos = -1L;
                    visitIngress = null; visitHandshakeArmed = false; visitHandshakeBaseline = null; containerOpenAttempted = false;
                    quickMoveAttempted =
                false; inspectSent = false; inspectBaseline = null;
        fastForwardSent = false; fastForwardBaseline = null; releaseProjectionBaseline = null;
        diagnosticWaitBaseline = null; diagnosticWaitRequestNanos = 0L;
        boardInteractionAttempted = false; entityInteractionAttempted = false;
        attackedEntityRuntimeId = -1; entityAttackAttempts = 0; attackedEntityInitialHealth = Float.NaN; lastEntityAttackTick = Long.MIN_VALUE; lastAttackedEntityPosition = null;
        if (runningSetup && index >= setup.size()) {
            runningSetup = false; index = 0;
            try {
                if (!FrontierV3PilotSessionControl.resumed()) {
                    FrontierV3PilotSessionControl.publishLifecycleSignal("client_connected_fixture_ready", FrontierV3PilotSessionControl.lifecycleSegment(), new JsonObject());
                }
            } catch (IOException | IllegalArgumentException failure) {
                throw new IllegalStateException("pilot could not acknowledge fixture readiness", failure);
            }
            PaleMirrorMod.LOGGER.info("PMV3_PILOT setup complete; beginning evidence actions={}", actions.size());
        }
        else if (reachedFrame != null) {
            JsonObject frame = reachedFrame;
            String presentation = frame.has("presentation") ? frame.get("presentation").getAsString() : "clean";
            if (presentation.equals("clean")) FrontierV3TestPilotPresentation.prepareCleanCapture(Minecraft.getInstance());
            else FrontierV3TestPilotPresentation.preparePlayerCapture(Minecraft.getInstance());
            captureBarrier = new FrontierV3PilotCaptureBarrier(completedAction, frame.get("name").getAsString(), presentation,
                    Minecraft.getInstance().level.getGameTime() + CAPTURE_SETTLE_TICKS, false);
        }
        else if (!runningSetup && index >= actions.size()) {
            FrontierV3TestPilotCompletion.complete(actions.size());
        }
        if (completedAction > 0) {
            JsonObject detail = new JsonObject(); detail.addProperty("actionStep", completedAction); detail.addProperty("actionType", type);
            try {
                FrontierV3PilotSessionControl.publishLifecycleSignal("action_checkpoint", FrontierV3PilotSessionControl.lifecycleSegment() + "-" + String.format("%04d", completedAction), detail);
            } catch (IOException | IllegalArgumentException failure) {
                throw new IllegalStateException("pilot could not acknowledge action checkpoint", failure);
            }
        }
    }
    private static JsonObject frameAfter(int completedAction) {
        if (frames == null) return null;
        for (JsonElement element : frames) {
            JsonObject frame = element.getAsJsonObject(); if (frame.get("after").getAsInt() == completedAction) return frame;
        } return null;
    }
    /** Literal frames stay fixed; entity frames follow the exact received body during X11 capture. */
    private static void advanceCaptureBarrier(Minecraft minecraft) {
        if (captureEntity != null) {
            if (captureEntity.isRemoved() || captureEntity.level() != minecraft.level
                    || minecraft.level.getEntity(captureEntity.getId()) != captureEntity)
                throw new IllegalStateException("the exact frame subject left the received client world");
            captureFocus = captureEntity.getBoundingBox().getCenter();
        }
        if (captureFocus != null) look(minecraft, captureFocus);
        var next = captureBarrier.advance(minecraft.level.getGameTime());
        captureBarrier = next.orElse(null);
        if (next.isEmpty()) {
            captureFocus = null; captureEntity = null;
            if (index >= actions.size()) FrontierV3TestPilotCompletion.complete(actions.size());
        }
    }
    private static void reset() {
        Minecraft minecraft = Minecraft.getInstance(); minecraft.options.keyUp.setDown(false); minecraft.options.keyJump.setDown(false); FrontierV3TestPilotPresentation.reset(minecraft);
        actions = null; setup = null; frames = null; captureBarrier = null; captureFocus = null; captureEntity = null; runningSetup = false; index = 0; actionStartedTick = -1L;
        anchorResolutionStartedNanos = -1L; anchorResolutionLastRequestNanos = -1L; breaking = false;
        visitSent = false; FrontierV3PilotEntityVisit.reset(); visitChunkReadyTick = -1L; visitChunkReadyNanos = -1L;
                    visitIngress = null; visitHandshakeArmed = false; visitHandshakeBaseline = null; containerOpenAttempted = false;
                    quickMoveAttempted =
                false; inspectSent = false; inspectBaseline = null;
        boardInteractionAttempted = false; entityInteractionAttempted = false; attackedEntityRuntimeId = -1; entityAttackAttempts = 0; attackedEntityInitialHealth = Float.NaN; lastEntityAttackTick = Long.MIN_VALUE;
        diagnostics.clear(); PLAYER_HEALTH.clear(); FrontierV3PilotMotionObserver.reset(); FrontierV3PilotSettlementPopulationObserver.reset(); FrontierV3PilotSessionControl.reset();
        fastForwardSent = false; fastForwardBaseline = null; releaseProjectionBaseline = null; currentCausalMilestone = null; diagnosticWaitBaseline = null; diagnosticWaitRequestNanos = 0L;
    }
    private static void clearExpectedLossTransientState() {
        Minecraft.getInstance().options.keyUp.setDown(false); Minecraft.getInstance().options.keyJump.setDown(false);
        actions = null; setup = null; frames = null; captureBarrier = null; captureFocus = null; captureEntity = null; runningSetup = false; index = 0; actionStartedTick = -1L;
        anchorResolutionStartedNanos = -1L; anchorResolutionLastRequestNanos = -1L; breaking = false;
        placementAttempted = false; itemUse = null; visitSent = false; FrontierV3PilotEntityVisit.reset(); visitChunkReadyTick = -1L; visitChunkReadyNanos = -1L; visitIngress = null;
        visitHandshakeArmed = false; visitHandshakeBaseline = null; containerOpenAttempted = false;
        quickMoveAttempted = false; quickMoveState=null; inspectSent = false; inspectBaseline = null;
        fastForwardSent = false; fastForwardBaseline = null; releaseProjectionBaseline = null; boardInteractionAttempted = false; diagnosticWaitBaseline = null; diagnosticWaitRequestNanos = 0L;
        entityInteractionAttempted = false; attackedEntityRuntimeId = -1; entityAttackAttempts = 0; attackedEntityInitialHealth = Float.NaN; lastEntityAttackTick = Long.MIN_VALUE; lastAttackedEntityPosition = null;
        diagnostics.clear(); PLAYER_HEALTH.clear(); FrontierV3PilotMotionObserver.reset(); FrontierV3PilotSettlementPopulationObserver.reset(); inspectBaseline = null;
    }
    /** Client-only state; it has no authority to select a worker or mutate canonical work. */
    record DiagnosticIdentity(String view, String id) { } record ObservedDiagnostic(long tick, long receiptSequence, JsonObject value) { }
}

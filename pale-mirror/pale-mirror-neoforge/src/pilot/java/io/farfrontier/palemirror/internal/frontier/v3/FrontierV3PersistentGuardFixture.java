package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Explicit arranged input for the prepared-guard slice, excluded from production packaging.
 * One finite sword, declared storage turn and employment offer are test prerequisites;
 * pickup, incident delivery, pursuit, damage and return use production owners and executors.
 */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3PersistentGuardFixture {
    static final String PROPERTY = "pale_mirror.frontier_v3.pilot.persistent_guard";
    private static final Map<MinecraftServer, Input> INPUTS = new WeakHashMap<>();
    private enum RecallKind { UNISSUED, ISSUED }
    private static final class Input {
        final FrontierBootstrap bootstrap;
        final Resident person;
        final ExactEquipmentGenesis equipment;
        final List<ExactEquipmentGenesis> stock;
        final Optional<ResourceStockGenesis> ammunition;
        boolean recoveredInput, groupTargetClosed;
        CompletableFuture<PersistentSettlementEconomy.Receipt> offered;
        int employmentPreparationRefusals;
        CompletableFuture<PersistentSettlementEconomy.Receipt> recalled;
        GuardRecruitmentState.Appointment recallAppointment;
        long armedAt = -1;
        int recallRefusals;
        boolean recallAccepted, nativeStoredStockObserved, recallTerminal;
        String recallTrace;
        RecallKind recallKind;
        boolean unissuedRecallCompleted;
        List<BlockPos> raisedExitInput;
        int raisedExitCursor;
        boolean raisedExitReady;
        boolean prepared, settled, probeDone, equipmentDeathStaged, equipmentDeathQueued;
        CompletableFuture<PersistentSettlementSecurity.Receipt> equipmentDeathReply;
        GuardEquipmentVisit equipmentDeathVisit;
        int equipmentPreparationRefusals;
        net.minecraft.server.level.ServerPlayer probeTarget;
        net.minecraft.world.phys.Vec3 probePlayerPosition;
        net.minecraft.world.level.GameType probePlayerMode;
        MeleeEquipmentUse.Prepared probeRequest;
        long probeAbsentAt;
        Input(FrontierBootstrap bootstrap, Resident person, List<ExactEquipmentGenesis> stock, Optional<ResourceStockGenesis> ammunition) {
            this.bootstrap = bootstrap; this.person = person; this.stock = List.copyOf(stock); this.equipment = stock.getFirst();
            this.ammunition = ammunition;
        }
    }
    private FrontierV3PersistentGuardFixture() { }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) { INPUTS.remove(event.getServer()); }
    static void start(MinecraftServer server, FrontierRuleset rules) {
        var level = FrontierV3PhysicalWorld.require(server);
        var bootstrap = FrontierBootstrapper.create(FrontierV3PhysicalWorld.WORLD_ID, level.getSeed(), rules);
        var home = bootstrap.settlements().getFirst(); var person = home.residents().getFirst();
        int x = home.anchor().x() - 80, z = home.anchor().z(); var station = SurfaceAnchor.at(x, bootstrap.terrain().supportYAt(x, z), z);
        var containerId = new SubjectId("container:prepared-owner-guard"); var itemId = new SubjectId("item:prepared-owner-guard-sword");
        var endpoint = new ShipmentEndpoint.Storage(home.id(), containerId, station, Optional.empty(), station);
        var container = ContainerRecord.storage(containerId, home.id(), 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var seed = new ExactEquipmentGenesis(new ExactItemStack(itemId, home.id(), "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(containerId, 0), new ItemCondition(250, 0)), container,
                new ContainerSurface(containerId, station.support().offset(1, 1, 0), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId), containerId, ReferenceContainerCustody.PROVIDER_ID,
                    1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        int count = Integer.getInteger("pale_mirror.frontier_v3.pilot.economic_guard_stock", 1);
        boolean ranged = Boolean.getBoolean("pale_mirror.frontier_v3.pilot.ranged_guard_input");
        if (count < 1 || count > 6 || count > 1 && !Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_input"))
            throw new IllegalArgumentException("group stock requires the explicit economic fixture and1..6 finite weapons");
        if (ranged && (count < 2 || !Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_input")))
            throw new IllegalArgumentException("ranged input requires an ordinary economic mixed guard roster");
        if (ranged && (rules.security().rangedGuardPercent() == 0 || !rules.tools().definitions().containsKey("minecraft:crossbow")))
            throw new IllegalArgumentException("ranged input requires a declared ranged staffing/tool profile, such as frontier-v3-ranged-guards-r34");
        var stock = new ArrayList<ExactEquipmentGenesis>(); stock.add(seed);
        for (int i = 1; i < count; i++) {
            boolean crossbow = ranged && i == count - 1;
            stock.add(new ExactEquipmentGenesis(new ExactItemStack(new SubjectId("item:prepared-owner-guard-" + (crossbow ? "crossbow-" : "sword-") + i),
                    home.id(), crossbow ? "minecraft:crossbow" : "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(containerId, i),
                    new ItemCondition(crossbow ? 465 : 250, 0)), container, seed.surface(), seed.custody()));
        }
        Optional<ResourceStockGenesis> ammunition = Optional.empty();
        if (ranged || Boolean.getBoolean("pale_mirror.frontier_v3.pilot.storage_egress_input")) {
            var lot = new SubjectId("lot:prepared-owner-guard-arrows"); var account = new SubjectId("account:prepared-owner-guard-arrows");
            var resources = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, home.id(), GuardAmmunition.ARROW, 64, "arranged finite input", List.of())),
                    Map.of(), Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(containerId), Map.of(lot, 64), Map.of())), Map.of());
            ammunition = Optional.of(new ResourceStockGenesis(home.id(), resources, List.of(new ResourceStockGenesis.Source(container, seed.surface(), seed.custody()))));
        }
        INPUTS.put(server, new Input(bootstrap, person, stock, ammunition));
        FrontierV3PersistentHosts.start(server, new FrontierV3WorldGenesis.Prepared(bootstrap,
                io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()), stock, ammunition.stream().toList());
        PaleMirrorMod.LOGGER.info("PMV3_PREPARED_OWNER_GUARD_INPUT actor={} uuid={} station={} chest={} item={} prerequisiteOnly=true",
                person.id(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(bootstrap.worldId(), person.id()), station, seed.surface().position(), itemId);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer(); var input = INPUTS.get(server); if (input == null) return;
        if (input.settled) {
            if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.missing_melee_target")) probeUnused(server, input);
            if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.pending_guard_return_death")) equipmentDeath(server, input, PhysicalIntentKind.EQUIPMENT_RETURN);
            return;
        }
        var level = FrontierV3PhysicalWorld.require(server); var host = FrontierV3PersistentHosts.get(server);
        if (host == null || host.phase() != FrontierV3PersistentHost.Phase.REGISTERED) return;
        var owner = host.residents().get(input.person.id());
        if (owner == null || owner.authorityView().isEmpty() || owner.bodyView().isEmpty()) return;
        var body = level.getEntity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(input.bootstrap.worldId(), input.person.id()));
        var station = input.equipment.container().storage().orElseThrow().endpoint().station();
        if (!(body instanceof Mob resident) || !resident.isAlive()
                || !FrontierV3SceneDemand.observe(level, station.support()).active()
                || level.getChunkSource().getChunkNow(station.x() >> 4, station.z() >> 4) == null) return;
        var security = host.security().bindings().homes().get(input.person.settlementId());
        var item = host.security().bindings().equipment().get(input.equipment.item().id());
        if (security == null || security.view().isEmpty() || item == null || item.state().isEmpty()) return;
        boolean stockObserved = input.ammunition.flatMap(seed -> Optional.ofNullable(host.security().bindings().resources().get(seed.settlement())))
                .flatMap(FrontierV3SecurityOwners.ResourceHandle::state).filter(state -> state.revision() > 0).isPresent();
        if (!input.prepared && (security.view().orElseThrow().state().acceptedOfferSequence() > 0 || item.state().orElseThrow().revision() > 0 || stockObserved)) {
            // Durable owner progress means the arranged input already happened.
            // Recovery must never refill the chest, teleport the actor or issue a new employment offer.
            input.prepared = true; input.settled = true; input.recoveredInput = true;
            PaleMirrorMod.LOGGER.info("PMV3_PREPARED_OWNER_GUARD_RECOVERED actor={} inputPreserved=true noSetupReplay=true", input.person.id()); return;
        }
        if (!input.prepared) {
            // Arranged arena/input only. Never load a missing chunk or edit a response/combat result.
            for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) {
                var floor = new BlockPos(station.x() + dx, station.y(), station.z() + dz);
                if (level.getChunkSource().getChunkNow(floor.getX() >> 4, floor.getZ() >> 4) == null) return;
            }
            for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) {
                var floor = new BlockPos(station.x() + dx, station.y(), station.z() + dz); level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 1; dy <= 3; dy++) level.setBlock(floor.above(dy), Blocks.AIR.defaultBlockState(), 3);
            }
            var position = input.equipment.surface().position(); var block = new BlockPos(position.x(), position.y(), position.z());
            level.setBlock(block, Blocks.CHEST.defaultBlockState(), 3);
            var chest = (ChestBlockEntity) level.getBlockEntity(block);
            if (chest == null) throw new IllegalStateException("prepared guard input chest was not created");
            chest.getPersistentData().putString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY, input.equipment.container().id().value());
            for (var supplied : input.stock) chest.setItem(((InventoryCustody.ContainerSlot) supplied.item().custody()).slot(),
                    FrontierV3OwnedExactAddress.materializedStack(supplied.owner(input.bootstrap.worldId()), supplied.item()));
            if (input.ammunition.isPresent()) chest.setItem(26, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, 64));
            chest.setChanged();
            var start = Boolean.getBoolean("pale_mirror.frontier_v3.pilot.stored_guard_death") ? station.support().offset(0, 0, -6) : station.support();
            if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.stored_guard_death")) {
                // Arranged ordinary obstacle only. No frozen AI, receipt or outcome injection.
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) != 2 && Math.abs(dz) != 2) continue;
                    for (int dy = 1; dy <= 3; dy++) level.setBlock(new BlockPos(start.x() + dx, start.y() + dy, start.z() + dz), Blocks.GLASS.defaultBlockState(), 3);
                }
            }
            if (!Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_input"))
                resident.teleportTo(start.x() + 0.5, start.y() + 1, start.z() + 0.5);
            input.prepared = true;
        }
        if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_input")) {
            if (input.stock.size() > 1 || Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_cold_reinforcement")) prepareGroupTarget(server, input);
            if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_recall_input")
                    || Boolean.getBoolean("pale_mirror.frontier_v3.pilot.unissued_guard_recall_input")
                    || Boolean.getBoolean("pale_mirror.frontier_v3.pilot.return_storage_loss_input")) economicRecall(server, input);
            return;
        }
        var initialStation = Boolean.getBoolean("pale_mirror.frontier_v3.pilot.stored_guard_death") ? new SurfaceAnchor(station.support().offset(0, 0, -6)) : station;
        if (input.offered == null && !owner.bodyView().orElseThrow().state().body().location().supportingSurface().equals(initialStation)) return;
        var economy = host.security().bindings().economies().get(input.person.settlementId());
        if (economy == null || economy.state().isEmpty()) return;
        if (input.offered == null) {
            var economic = economy.state().orElseThrow();
            if (economic.pending().isPresent()) return;
            var sponsor = new CanonicalOwnerId(input.bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, input.person.settlementId());
            var offer = new GuardRecruitmentOffer(security.owner(), new OwnerOperationId(sponsor, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, Math.incrementExact(economic.offerSequence())),
                    new SubjectId("guard:prepared-owner-guard"), owner.authorityId(), owner.authorityView().orElseThrow().state().generation(),
                    item.owner, item.state().orElseThrow().item(), item.state().orElseThrow().revision(),
                    input.equipment.container().storage().orElseThrow().endpoint(), CombatMethod.MELEE, 1);
            // Explicit prepared employment input goes through its actual economic sponsor.
            // It is not evidence of an economically selected worker; that mode returns above.
            var priorities = new EnumMap<ResidentWorkKind, Map<SubjectId, Integer>>(ResidentWorkKind.class);
            priorities.putAll(economic.permissions().priorities());
            var roster = new LinkedHashMap<>(priorities.getOrDefault(ResidentWorkKind.GUARD, Map.of()));
            roster.put(input.person.id(), input.bootstrap.ruleset().labour().entries().get(ResidentWorkKind.GUARD).priority());
            priorities.put(ResidentWorkKind.GUARD, Map.copyOf(roster));
            var permissions = new ResidentWorkPermissions(priorities, economic.permissions().minimumLocalStaff());
            var review = new SettlementEconomyEvent.Reviewed(economic.revision(), permissions, offer.desiredStaffing(), Optional.of(offer));
            input.offered = AskPattern.<PersistentSettlementEconomy.Command, PersistentSettlementEconomy.Receipt>ask(economy.actor,
                    reply -> new PersistentSettlementEconomy.Review(review, reply), Duration.ofSeconds(3), host.actorSystem().scheduler()).toCompletableFuture();
        }
        if (!input.offered.isDone()) return;
        if (!input.offered.join().accepted()) {
            if (++input.employmentPreparationRefusals > 8) throw new IllegalStateException("prepared employment input repeatedly refused");
            economy.published(new PersistentSettlementEconomy.Projection(input.offered.join().state().revision(), input.offered.join().state()));
            input.offered = null; return;
        }
        if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.pending_guard_issue_death")) equipmentDeath(server, input, PhysicalIntentKind.EQUIPMENT_ISSUE);
        if (security.view().orElseThrow().state().appointments().values().stream().anyMatch(value -> value.duty().phase() == GuardDuty.Phase.ON_DUTY)) {
            input.settled = true;
            PaleMirrorMod.LOGGER.info("PMV3_PREPARED_OWNER_GUARD_READY actor={} station={} inputComplete=true gameplayResponseUnproved=true", input.person.id(), station);
        }
    }
    /** One arranged demand reduction, never a forced return, release or replacement outcome. */
    /** Arrange only a healthy civilian's initial pose, before combat. Never run after harm or recovery. */
    private static void prepareGroupTarget(MinecraftServer server, Input input) {
        if (input.recoveredInput || input.groupTargetClosed) return;
        var level = FrontierV3PhysicalWorld.require(server); var host = FrontierV3PersistentHosts.get(server);
        var target = level.getEntity(ActorBodyId.entityId(input.bootstrap.worldId(), input.person.id()));
        if (!(target instanceof Mob civilian)) return;
        if (civilian.getHealth() < civilian.getMaxHealth()) { input.groupTargetClosed = true; return; }
        var security = host.security().bindings().homes().get(input.person.settlementId());
        if (security == null || security.view().isEmpty()) return;
        var roster = security.view().orElseThrow().state().appointments().values();
        if (roster.size() != input.stock.size()) return;
        if (roster.stream().anyMatch(value -> value.duty().execution().actorId().equals(input.person.id())))
            throw new IllegalStateException("group fixture's civilian was economically appointed; select another explicit civilian input");
        var guards = new ArrayList<Mob>();
        for (var member : roster) {
            var body = level.getEntity(ActorBodyId.entityId(input.bootstrap.worldId(), member.duty().execution().actorId()));
            var item = host.security().bindings().equipment().get(member.duty().weapon());
            if (!(body instanceof Mob guard) || !guard.isAlive() || member.duty().phase() != GuardDuty.Phase.ON_DUTY
                    || member.duty().mission().filter(value -> !value.post().target().equals(input.person.settlementId())).isEmpty()
                    || item == null || item.state().isEmpty() || !FrontierV3ExactItemPresentation.exactMatch(guard.getMainHandItem(), item.state().orElseThrow().item())) return;
            guards.add(guard);
        }
        var facts = host.residents().get(input.person.id()).actuationFacts().orElse(null);
        if (facts == null || facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING).isEmpty()) return;
        var home = FrontierWorldStateSupport.settlement(input.bootstrap, input.person.settlementId());
        boolean cold = Boolean.getBoolean("pale_mirror.frontier_v3.pilot.economic_guard_cold_reinforcement");
        var offsets = new ArrayList<int[]>();
        if (cold) {
            // Derive far input poses from real protected sites; a centre-offset table
            // need not contain any point outside the current guards' scene demand.
            for (var structure : home.structures()) for (var edge : new int[][] {{0,56},{0,-56},{56,0},{-56,0},{32,24},{-32,24},{32,-24},{-32,-24}})
                offsets.add(new int[] {structure.anchor().x() - home.anchor().x() + edge[0], structure.anchor().z() - home.anchor().z() + edge[1]});
        } else Collections.addAll(offsets, new int[][] {{0,0},{-32,0},{0,-32},{-32,-32},{32,0},{0,32},{-40,0},{0,-40},{40,0},{0,40},{-40,-40},{-40,40},{40,-40},{40,40},{-60,0},{0,-60},{60,0},{0,60}});
        for (var offset : offsets) {
            int x = home.anchor().x() + offset[0], z = home.anchor().z() + offset[1];
            if (!FrontierV3LoadedWorld.ready(level, new BlockPos(x - 1, 64, z - 1)) || !FrontierV3LoadedWorld.ready(level, new BlockPos(x + 1, 64, z + 1))) continue;
            int base = input.bootstrap.terrain().supportYAt(x, z);
            for (int dy = -4; dy <= 8; dy++) {
                int y = base + dy; var point = new SurfaceAnchor(new BlockPosition(x, y, z));
                if (guards.stream().anyMatch(guard -> Math.max(Math.abs(guard.getX() - x - 0.5), Math.abs(guard.getZ() - z - 0.5)) > (cold ? 224 : 56))) continue;
                if (cold && guards.stream().anyMatch(guard -> Math.hypot(guard.getX() - x - 0.5, guard.getZ() - z - 0.5) < 128)) continue;
                if (guards.stream().anyMatch(guard -> Math.abs(guard.getX() - x - 0.5) + Math.abs(guard.getY() - y - 1)
                        + Math.abs(guard.getZ() - z - 0.5) <= input.bootstrap.ruleset().security().observationRadius() + 8)) continue;
                if (home.structures().stream().noneMatch(value -> new SurfaceAnchor(value.anchor()).manhattanDistance(point) <= input.bootstrap.ruleset().security().pursuitMargin())) continue;
                var support = new BlockPos(x, y, z);
                if (!level.getBlockState(support).isFaceSturdy(level, support, net.minecraft.core.Direction.UP)) continue;
                var box = civilian.getBoundingBox().move(x + 0.5 - civilian.getX(), y + 1 - civilian.getY(), z + 0.5 - civilian.getZ());
                if (!level.noCollision(civilian, box)) continue;
                boolean escapeClear = true;
                for (int dx = -2; dx <= 2 && escapeClear; dx++) for (int dz = -2; dz <= 2; dz++) {
                    var escapeSupport = new BlockPos(x + 32 + dx, y, z - 32 + dz);
                    if (!FrontierV3LoadedWorld.ready(level, escapeSupport)
                            || !level.getBlockState(escapeSupport).isFaceSturdy(level, escapeSupport, net.minecraft.core.Direction.UP)
                            || !level.noCollision(civilian, box.move(32 + dx, 0, -32 + dz))) { escapeClear = false; break; }
                }
                if (!escapeClear) continue;
                civilian.teleportTo(x + 0.5, y + 1, z + 0.5); input.groupTargetClosed = true;
                PaleMirrorMod.LOGGER.info("PMV3_GROUP_GUARD_INPUT actor={} position={} finiteWeapons={} prerequisiteOnly=true",
                        input.person.id(), point, input.stock.size()); return;
            }
        }
    }
    private static void economicRecall(MinecraftServer server, Input input) {
        if (input.recallTerminal) return;
        var host = FrontierV3PersistentHosts.get(server); var level = FrontierV3PhysicalWorld.require(server);
        var addresses = host.security().bindings(); var home = addresses.homes().get(input.person.settlementId());
        var economic = addresses.economies().get(input.person.settlementId()); var resource = addresses.equipment().get(input.equipment.item().id());
        if (home == null || home.view().isEmpty() || economic == null || economic.state().isEmpty() || resource == null || resource.state().isEmpty()) return;
        var state = home.view().orElseThrow().state(); var policy = economic.state().orElseThrow(); var item = resource.state().orElseThrow();
        if (input.recallAppointment == null) {
            if(Boolean.getBoolean("pale_mirror.frontier_v3.pilot.return_storage_loss_input")) {
                var at=input.equipment.surface().position();var position=new BlockPos(at.x(),at.y(),at.z());
                // Ordinary player destruction is the prerequisite. The fixture only
                // submits the same economic demand input used by the recall scenario.
                if(!FrontierV3LoadedWorld.ready(level,position) || !level.getBlockState(position).isAir())return;
            }
            if (state.appointments().size() != 1 || policy.pending().isPresent()) return;
            var appointment = state.appointments().values().iterator().next(); var duty = appointment.duty();
            var body = level.getEntity(ActorBodyId.entityId(input.bootstrap.worldId(), duty.execution().actorId()));
            boolean unissued = Boolean.getBoolean("pale_mirror.frontier_v3.pilot.unissued_guard_recall_input") && !input.unissuedRecallCompleted;
            if (unissued) {
                var person = host.residents().get(duty.execution().actorId());
                if (duty.phase() != GuardDuty.Phase.EQUIPPING || item.transfer().isPresent() || item.meleeUse().pending().isPresent()
                        || !(item.item().custody() instanceof InventoryCustody.ContainerSlot)
                        || item.reservation().filter(value -> value.operation().equals(appointment.reservation())).isEmpty()
                        || person == null || person.bodyView().isEmpty() || FrontierV3BodyVacancy.read(level, person.bodyView().orElseThrow().state()).isEmpty()) return;
                input.recallKind = RecallKind.UNISSUED;
            } else {
                if (duty.phase() != GuardDuty.Phase.ON_DUTY || duty.mission().isEmpty() || state.security().response(duty.id()).isPresent()
                        || !(body instanceof Mob mob) || !FrontierV3ExactItemPresentation.exactMatch(mob.getMainHandItem(), item.item())
                        || item.transfer().isPresent()) return;
                if (input.armedAt < 0) { input.armedAt = level.getGameTime(); return; }
                if (level.getGameTime() - input.armedAt < 80) return;
                input.recallKind = RecallKind.ISSUED;
                if (Boolean.getBoolean("pale_mirror.frontier_v3.pilot.raised_service_exit_input") && !raiseServiceExit(server, input, appointment)) return;
            }
            input.recallAppointment = appointment;
        }
        var original = input.recallAppointment; var execution = original.duty().execution();
        if (!input.recallAccepted) {
            if (input.recalled == null) {
                if (policy.pending().isPresent()) return;
                var review = new SettlementEconomyEvent.Reviewed(policy.revision(), policy.permissions(), 0, Optional.empty());
                input.recalled = AskPattern.<PersistentSettlementEconomy.Command, PersistentSettlementEconomy.Receipt>ask(economic.actor,
                        reply -> new PersistentSettlementEconomy.Review(review, reply), Duration.ofSeconds(3), host.actorSystem().scheduler()).toCompletableFuture();
                return;
            }
            if (!input.recalled.isDone()) return;
            var receipt = input.recalled.join();
            if (!receipt.accepted()) {
                if (++input.recallRefusals > 8) throw new IllegalStateException("arranged economic demand repeatedly refused");
                economic.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state())); input.recalled = null; return;
            }
            input.recallAccepted = true;
            PaleMirrorMod.LOGGER.info("PMV3_ECONOMIC_RECALL_INPUT actor={} execution={} reservation={} policyRevision={} target={} kind={} prerequisiteOnly=true",
                    execution.actorId(), execution, original.reservation(), receipt.state().revision(), receipt.state().guardTarget(), input.recallKind);
        }
        var owner = host.residents().get(execution.actorId());
        if (owner == null || owner.authorityView().isEmpty()) return;
        var authority = owner.authorityView().orElseThrow().state(); var appointment = state.appointments().get(original.duty().id());
        var position = input.equipment.surface().position();
        var block = level.getBlockEntity(new BlockPos(position.x(), position.y(), position.z()));
        Integer nativeStored = block instanceof ChestBlockEntity chest ? chest.getItem(0).getCount() : null;
        if (block instanceof ChestBlockEntity chest && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), item.item())) input.nativeStoredStockObserved = true;
        boolean oldGrant = authority.current().stream().anyMatch(value -> value.execution().equals(execution))
                || authority.continuations().stream().anyMatch(value -> value.execution().equals(execution));
        boolean oldLoan = item.reservation().filter(value -> value.operation().equals(original.reservation())).isPresent();
        String trace = (appointment == null ? "ABSENT" : appointment.duty().phase() + ":" + appointment.retirement().map(value -> value.phase().name())
                .orElseGet(() -> appointment.storedRecall().map(value -> "STORED_" + value.release().phase()).orElse("NONE")))
                + "/loan=" + oldLoan + "/grant=" + oldGrant + "/pending=" + authority.pending().map(value -> value.activityReady() + ":" + value.physicalReady()).orElse("NONE")
                + "/stock=" + nativeStored;
        if (!trace.equals(input.recallTrace)) {
            input.recallTrace = trace;
            PaleMirrorMod.LOGGER.info("PMV3_ECONOMIC_RECALL_OBSERVED actor={} execution={} kind={} state={} exactNativeStoredStockObserved={}", execution.actorId(), execution, input.recallKind, trace, input.nativeStoredStockObserved);
        }
        boolean oldRole = appointment != null && appointment.duty().execution().equals(execution);
        boolean droppedReturn=Boolean.getBoolean("pale_mirror.frontier_v3.pilot.return_storage_loss_input")
                && item.actorDrop().lastClosed().filter(value->value.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED
                    && value.observed().request().actuation().execution().equals(execution)).isPresent()
                && item.item().custody() instanceof InventoryCustody.WorldCarrier ground
                && level.getEntity(ground.carrierId()) instanceof ItemEntity dropped
                && FrontierV3ExactItemPresentation.exactMatch(dropped.getItem(),item.item());
        if (!oldRole && !oldLoan && !oldGrant && authority.pending().isEmpty() && (input.nativeStoredStockObserved || droppedReturn)) {
            if(droppedReturn) {
                input.recallTerminal=true;
                PaleMirrorMod.LOGGER.info("PMV3_ECONOMIC_RETURN_DISPOSAL_TERMINAL actor={} execution={} reservation={} actualGroundStock=true oldRoleAbsent=true oldLoanAbsent=true oldGrantAbsent=true noPendingHandoff=true",
                        execution.actorId(),execution,original.reservation());return;
            }
            if (input.recallKind == RecallKind.UNISSUED) {
                if (owner.bodyView().isEmpty() || FrontierV3BodyVacancy.read(level, owner.bodyView().orElseThrow().state()).isEmpty()) return;
                PaleMirrorMod.LOGGER.info("PMV3_ECONOMIC_UNISSUED_RECALL_TERMINAL actor={} execution={} reservation={} authorityGeneration={}"
                                + " exactNativeStoredStockPreserved=true positiveColdVacancy=true oldRoleAbsent=true oldLoanAbsent=true oldGrantAbsent=true noPendingHandoff=true",
                        execution.actorId(), execution, original.reservation(), authority.generation());
                input.unissuedRecallCompleted = true; input.recallAppointment = null; input.recalled = null; input.recallAccepted = false;
                input.nativeStoredStockObserved = false; input.armedAt = -1; input.recallRefusals = 0; input.recallTrace = null; input.recallKind = null;
                return;
            }
            input.recallTerminal = true;
            PaleMirrorMod.LOGGER.info("PMV3_ECONOMIC_RECALL_TERMINAL actor={} execution={} reservation={} authorityGeneration={} exactReturnedStockObserved=true oldRoleAbsent=true oldLoanAbsent=true oldGrantAbsent=true noPendingHandoff=true",
                    execution.actorId(), execution, original.reservation(), authority.generation());
        }
    }
    /** Explicit native terrain input after the guard built its earlier approach
     * knowledge. The existing setBlock bridge observes every actual mutation. */
    private static boolean raiseServiceExit(MinecraftServer server, Input input, GuardRecruitmentState.Appointment appointment) {
        if (input.raisedExitReady) return true;
        var level = FrontierV3PhysicalWorld.require(server);
        if (input.raisedExitInput == null) {
            var boundary = StorageInteractionStations.boundary(input.equipment.surface().position());
            int ground = input.equipment.container().storage().orElseThrow().endpoint().station().y();
            var targets = new java.util.TreeSet<BlockPos>(java.util.Comparator.comparingInt((BlockPos value) -> value.getX())
                    .thenComparingInt(value -> value.getY()).thenComparingInt(value -> value.getZ()));
            for (var inside : boundary.occupiedSurfaces()) {
                if (inside.y() != ground) continue;
                for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var outside = new SurfaceAnchor(inside.support().offset(direction.getStepX(), 0, direction.getStepZ()));
                    if (boundary.cleared(outside.standingBody())) targets.add(new BlockPos(outside.x(), outside.y() + 1, outside.z()));
                }
            }
            if (targets.isEmpty() || targets.size() > 128) throw new IllegalStateException("raised exit input has no bounded egress ring");
            input.raisedExitInput = List.copyOf(targets);
        }
        for (int count = 0; count < 4 && input.raisedExitCursor < input.raisedExitInput.size(); count++) {
            var position = input.raisedExitInput.get(input.raisedExitCursor);
            if (level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null) return false;
            if (!level.getBlockState(position).is(Blocks.COBBLESTONE)) {
                level.setBlock(position, Blocks.COBBLESTONE.defaultBlockState(), 3);
                if (!level.getBlockState(position).is(Blocks.COBBLESTONE)) return false;
            }
            input.raisedExitCursor++;
        }
        if (input.raisedExitCursor < input.raisedExitInput.size()) return false;
        input.raisedExitReady = true;
        PaleMirrorMod.LOGGER.info("PMV3_RAISED_SERVICE_EXIT_INPUT actor={} execution={} blocks={} nativeTerrainOnly=true noGoalOrArrivalInjection=true",
                appointment.duty().execution().actorId(), appointment.duty().execution(), input.raisedExitInput.size());
        return true;
    }
    /** Prepare a real retained transfer while its ordinary approach is physically blocked.
     * Only a subsequent real player attack supplies death; production must resolve the transfer and loan.
     */
    private static void equipmentDeath(MinecraftServer server, Input input, PhysicalIntentKind kind) {
        if (input.equipmentDeathQueued) {
            if (!input.equipmentDeathReply.isDone()) return;
            var receipt = input.equipmentDeathReply.join();
            if (receipt.status() != PersistentSettlementSecurity.Status.REFUSED) return;
            var current = receipt.state().appointments().get(input.equipmentDeathVisit.duty());
            PaleMirrorMod.LOGGER.warn("PMV3_PENDING_EQUIPMENT_INPUT_REFUSED kind={} expectedRevision={} actualRevision={} phase={} transferPending={} sameExecution={}",
                    kind, input.equipmentDeathVisit.dutyRevision(), current == null ? -1 : current.duty().revision(),
                    current == null ? "ABSENT" : current.duty().phase(), current != null && current.equipmentTransfer().isPresent(),
                    current != null && current.duty().execution().equals(input.equipmentDeathVisit.actuation().execution()));
            if (++input.equipmentPreparationRefusals > 8) throw new IllegalStateException("equipment input repeatedly refused; inspect retained owner revisions");
            // No effect was admitted. Select again from the actual owner's receipt;
            // an accepted intention is never replaced by this preparation retry.
            var home = FrontierV3PersistentHosts.get(server).security().bindings().homes().get(input.person.settlementId());
            home.published(new PersistentSettlementSecurity.Projection(receipt.state().revision(), receipt.state()));
            input.equipmentDeathQueued = false; input.equipmentDeathReply = null; return;
        }
        var host = FrontierV3PersistentHosts.get(server); if (host == null || host.security() == null) return;
        var level = FrontierV3PhysicalWorld.require(server); var addresses = host.security().bindings();
        var home = addresses.homes().get(input.person.settlementId()); var owner = host.residents().get(input.person.id());
        var resource = addresses.equipment().get(input.equipment.item().id());
        if (home == null || home.view().isEmpty() || owner.bodyView().isEmpty() || owner.authorityView().isEmpty() || resource == null || resource.state().isEmpty()) return;
        var appointment = home.view().orElseThrow().state().appointments().values().stream()
                .filter(value -> value.duty().execution().actorId().equals(input.person.id())).findFirst().orElse(null);
        if (appointment == null || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent()) return;
        var duty = appointment.duty(); var item = resource.state().orElseThrow();
        if (duty.phase() != (kind == PhysicalIntentKind.EQUIPMENT_ISSUE ? GuardDuty.Phase.EQUIPPING : GuardDuty.Phase.ON_DUTY)
                || item.transfer().isPresent() || item.meleeUse().pending().isPresent()) return;
        var entity = level.getEntity(ActorBodyId.entityId(input.bootstrap.worldId(), input.person.id()));
        if (!(entity instanceof Mob resident) || !resident.isAlive()) return;
        var body = owner.bodyView().orElseThrow().state().body(); var authority = owner.authorityView().orElseThrow().state();
        var binding = body.recovery().current().get(ActorBodyId.recoveryBindingId(input.person.id())); if (binding == null) return;
        var facts = ActorActuationFacts.owned(body.owner(), body.location(), Optional.of(binding), authority);
        var actuation = new ActorActuationId(new ActorBodyId(input.person.id(), binding.authorityEpoch()), duty.execution());
        if (!FrontierV3ActorActuation.current(facts, actuation, resident)) return;
        var station = input.equipment.container().storage().orElseThrow().endpoint().station();
        if (kind == PhysicalIntentKind.EQUIPMENT_RETURN && !input.equipmentDeathStaged) {
            var start = station.support().offset(0, 0, -6);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) != 2 && Math.abs(dz) != 2) continue;
                for (int dy = 1; dy <= 3; dy++) level.setBlock(new BlockPos(start.x() + dx, start.y() + dy, start.z() + dz), Blocks.GLASS.defaultBlockState(), 3);
            }
            resident.teleportTo(start.x() + .5, start.y() + 1, start.z() + .5); input.equipmentDeathStaged = true; return;
        }
        var visit = new GuardEquipmentVisit(home.owner(), duty.id(), duty.revision(), kind, resource.owner, item.item(), item.revision(), appointment.reservation(),
                actuation, input.equipment.container().storage().orElseThrow().endpoint(), (InventoryCustody.ContainerSlot) input.equipment.item().custody(), input.equipment.custody(),
                new FixedPosition(FixedScalar.whole(resident.getBlockX()), FixedScalar.whole(resident.getBlockY()), FixedScalar.whole(resident.getBlockZ())), level.getGameTime());
        input.equipmentDeathVisit = visit;
        input.equipmentDeathReply = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                reply -> new PersistentSettlementSecurity.PrepareEquipment(visit, reply), Duration.ofSeconds(3), host.actorSystem().scheduler()).toCompletableFuture();
        input.equipmentDeathQueued = true;
        PaleMirrorMod.LOGGER.info("PMV3_PENDING_EQUIPMENT_DEATH_INPUT actor={} kind={} preEffectIntentionOnly=true noNativeOutcome=true", input.person.id(), kind);
    }
    /** Arranged pre-effect input for a real native boundary test, never a terminal outcome.
     * A real observed target disappears after production combat and item owners prepared a strike.
     * Production owners/executor must close it unused and allow the subsequent ordinary player fight.
     */
    private static void probeUnused(MinecraftServer server, Input input) {
        if (input.probeDone) return;
        var host = FrontierV3PersistentHosts.get(server); if (host == null || host.security() == null) return;
        var level = FrontierV3PhysicalWorld.require(server); var bindings = host.security().bindings();
        var home = bindings.homes().get(input.person.settlementId());
        var person = host.residents().get(input.person.id()); var resource = bindings.equipment().get(input.equipment.item().id());
        if (home == null || home.view().isEmpty() || person == null || person.bodyView().isEmpty() || person.authorityView().isEmpty()
                || resource == null || resource.state().isEmpty()) return;
        var appointment = home.view().orElseThrow().state().appointments().values().stream()
                .filter(value -> value.duty().execution().actorId().equals(input.person.id())).findFirst().orElse(null);
        if (appointment == null || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY) return;
        var duty = appointment.duty(); var fight = bindings.combat().get(duty.id());
        if (fight == null || fight.state().isEmpty()) return;
        if (input.probeRequest == null && input.probeTarget == null && fight.state().orElseThrow().lastAttempt() > 0) {
            input.probeDone = true; // Recovery never injects another arranged intention.
            PaleMirrorMod.LOGGER.info("PMV3_UNUSED_MELEE_INPUT_RECOVERED actor={} noSetupReplay=true", input.person.id()); return;
        }
        if (input.probeRequest != null) {
            var done = fight.state().orElseThrow().lastClosed().filter(value -> value.observed().request().equals(input.probeRequest));
            if (done.isEmpty()) return;
            if (level.getGameTime() - input.probeAbsentAt < 240) return; // Declared 12-second absence also crosses body unload/retirement.
            var item = resource.state().orElseThrow(); var observed = done.orElseThrow().observed();
            if (observed.outcome() != ExactEquipmentChange.Outcome.UNUSED || !observed.impact().equals(Optional.of(MeleeOutcome.CANCELLED))
                    || item.meleeUse().pending().isPresent() || !item.item().equals(input.probeRequest.expectedItem())
                    || level.getEntity(input.probeTarget.getUUID()) != null)
                throw new IllegalStateException("unused melee did not preserve the exact weapon or close its disappeared target");
            input.probeTarget.teleportTo(level, input.probePlayerPosition.x, input.probePlayerPosition.y, input.probePlayerPosition.z,
                    Set.of(), input.probeTarget.getYRot(), input.probeTarget.getXRot());
            input.probeTarget.setGameMode(input.probePlayerMode);
            input.probeDone = true;
            PaleMirrorMod.LOGGER.info("PMV3_UNUSED_MELEE_PROBE_PASS actor={} request={} weaponUnblocked=true wear={} targetAbsent=true",
                    input.person.id(), input.probeRequest.operation(), item.item().condition().damage());
            return;
        }
        var entity = level.getEntity(ActorBodyId.entityId(input.bootstrap.worldId(), input.person.id()));
        if (!(entity instanceof Mob fighter) || !fighter.isAlive()) return;
        var body = person.bodyView().orElseThrow().state().body(); var authority = person.authorityView().orElseThrow().state();
        var facts = ActorActuationFacts.owned(body.owner(), body.location(),
                Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(input.person.id()))), authority);
        var actuation = new ActorActuationId(new ActorBodyId(input.person.id(), facts.body().orElseThrow().authorityEpoch()), duty.execution());
        if (input.probeTarget == null) {
            var target = level.players().stream().filter(player -> player.getGameProfile().getName().equals("pmownerprobe")).findFirst().orElse(null);
            if (target == null) return;
            // Keep the real observer clear of the post and the guard's return aisle.
            input.probePlayerPosition = target.position().add(0, 0, 4); input.probePlayerMode = target.gameMode.getGameModeForPlayer();
            target.teleportTo(level, fighter.getX() + 2, fighter.getY(), fighter.getZ(), Set.of(), target.getYRot(), target.getXRot());
            target.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            if (level.getEntity(target.getUUID()) != target || !fighter.hasLineOfSight(target))
                throw new IllegalStateException("unused melee input lacks its actual observed target");
            input.probeTarget = target;
            var contact = new SecurityState.Contact(duty.home(), new CombatTarget(CombatTarget.Kind.PLAYER, target.getUUID(), level.dimension().location().toString()),
                    new BlockPosition(target.getBlockX(), target.getBlockY() - 1, target.getBlockZ()), level.getGameTime(), 1);
            home.actor().tell(new PersistentSettlementSecurity.Sightings(List.of(new GuardRecruitmentEvent.Sighted(actuation,
                    contact.target(), contact.position(), body.location().supportingSurface().support(), level.getGameTime())),
                    host.actorSystem().ignoreRef())); return;
        }
        if (input.probeRequest == null) {
            var target = input.probeTarget;
            if (!target.isAlive() || target.isRemoved()) throw new IllegalStateException("unused melee input target disappeared before its declared cut");
            var state = home.view().orElseThrow().state();
            if (duty.mission().flatMap(GuardMission::response).filter(value -> value.entity().equals(target.getUUID())).isEmpty()) return;
            var item = resource.state().orElseThrow(); var mechanics = fight.state().orElseThrow();
            // Wait for the actual production preparation, including cooperative admission.
            // A fabricated pre-Prepare request can now be refused before the native boundary.
            var pending = item.meleeUse().pending().filter(value -> !value.resolved()
                    && mechanics.coordination().isEmpty() && mechanics.pending().equals(Optional.of(value.request()))
                    && value.request().strike().target().entity().equals(target.getUUID())).orElse(null);
            if (pending == null) return;
            var request = pending.request();
            var nativeOperation = FrontierV3OperationLedger.get(level).find(FrontierV3OwnedMeleeExecutor.declaration(request));
            if (nativeOperation.filter(value -> !value.applied().isEmpty() || value.ownerClosed()).isPresent()
                    || FrontierV3CombatExecutor.observedOutcome(fighter, request.strike()).isPresent()) return;
            input.probeRequest = request;
            target.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            target.teleportTo(server.overworld(), 0.5, 100, 0.5, Set.of(), 0, 0);
            // Only ordinary player prerequisites change. Production owners close the real request.
            input.probeAbsentAt = level.getGameTime();
            PaleMirrorMod.LOGGER.info("PMV3_UNUSED_MELEE_INPUT actor={} target={} request={} actualCombatAndEquipmentPending=true nativeOperationPresent={} expectedWear={} prerequisiteOnly=true",
                    input.person.id(), target.getUUID(), request.operation(), nativeOperation.isPresent(), item.item().condition().damage()); return;
        }

    }

}

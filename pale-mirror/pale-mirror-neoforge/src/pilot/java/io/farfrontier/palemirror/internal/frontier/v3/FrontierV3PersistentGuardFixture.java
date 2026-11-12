package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Mob;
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
    private static final class Input {
        final FrontierBootstrap bootstrap;
        final Resident person;
        final ExactEquipmentGenesis equipment;
        CompletableFuture<PersistentSettlementSecurity.Receipt> offered;
        boolean prepared, settled;
        Input(FrontierBootstrap bootstrap, Resident person, ExactEquipmentGenesis equipment) { this.bootstrap = bootstrap; this.person = person; this.equipment = equipment; }
    }
    private FrontierV3PersistentGuardFixture() { }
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
        INPUTS.put(server, new Input(bootstrap, person, seed));
        FrontierV3PersistentHosts.start(server, new FrontierV3WorldGenesis.Prepared(bootstrap,
                io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()), List.of(seed));
        PaleMirrorMod.LOGGER.info("PMV3_PREPARED_OWNER_GUARD_INPUT actor={} uuid={} station={} chest={} item={} prerequisiteOnly=true",
                person.id(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(bootstrap.worldId(), person.id()), station, seed.surface().position(), itemId);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer(); var input = INPUTS.get(server); if (input == null || input.settled) return;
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
        if (!input.prepared && (security.view().orElseThrow().state().acceptedOfferSequence() > 0 || item.state().orElseThrow().revision() > 0)) {
            // Durable owner progress means the arranged input already happened.
            // Recovery must never refill the chest, teleport the actor or issue a new employment offer.
            input.prepared = true; input.settled = true;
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
            chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(input.equipment.item())); chest.setChanged();
            resident.teleportTo(station.x() + 0.5, station.y() + 1, station.z() + 0.5); input.prepared = true;
        }
        if (!owner.bodyView().orElseThrow().state().body().location().supportingSurface().equals(station)) return;
        if (input.offered == null) {
            var sponsor = new CanonicalOwnerId(input.bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, input.person.settlementId());
            var offer = new GuardRecruitmentOffer(security.owner(), new OwnerOperationId(sponsor, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 1),
                    new SubjectId("guard:prepared-owner-guard"), owner.authorityId(), owner.authorityView().orElseThrow().state().generation(),
                    item.owner, item.state().orElseThrow().item(), item.state().orElseThrow().revision(),
                    input.equipment.container().storage().orElseThrow().endpoint(), CombatMethod.MELEE, 1);
            input.offered = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(security.actor(), reply -> new PersistentSettlementSecurity.Consider(offer, reply),
                    Duration.ofSeconds(3), host.actorSystem().scheduler()).toCompletableFuture();
        }
        if (!input.offered.isDone()) return;
        if (input.offered.join().status() == PersistentSettlementSecurity.Status.REFUSED) throw new IllegalStateException("prepared guard employment input refused");
        if (security.view().orElseThrow().state().appointments().values().stream().anyMatch(value -> value.duty().phase() == GuardDuty.Phase.ON_DUTY)) {
            input.settled = true;
            PaleMirrorMod.LOGGER.info("PMV3_PREPARED_OWNER_GUARD_READY actor={} station={} inputComplete=true gameplayResponseUnproved=true", input.person.id(), station);
        }
    }
}

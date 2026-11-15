package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ContainerPurpose;
import io.farfrontier.palemirror.frontier.v3.model.ContainerRecord;
import io.farfrontier.palemirror.frontier.v3.model.ProductionEquipment;
import io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind;
import io.farfrontier.palemirror.internal.production.PaleMirrorProductionStations;
import io.farfrontier.palemirror.internal.production.ProductionBenchBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** Declared-purpose provider composition. Inventory observations do not infer equipment type. */
final class FrontierV3FixedContainerProviders {
    private record Provider(Supplier<? extends Block> block, java.util.function.Predicate<Block> accepts,
                            Function<BlockEntity, Container> inventory) { }
    private static final Provider CHEST = new Provider(() -> Blocks.CHEST,
            block -> block instanceof net.minecraft.world.level.block.ChestBlock,
            entity -> entity instanceof ChestBlockEntity chest ? chest : null);
    private static final Provider BARREL = new Provider(() -> Blocks.BARREL,
            block -> block == Blocks.BARREL,
            entity -> entity instanceof BarrelBlockEntity barrel ? barrel : null);
    private static final Provider RACK = new Provider(() -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
            net.minecraft.resources.ResourceLocation.parse("minecolonies:blockminecoloniesrack"))
                    .orElseThrow(() -> new IllegalStateException("declared rack provider dependency is unavailable")),
            block -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString().equals("minecolonies:blockminecoloniesrack"),
            entity -> entity instanceof FrontierV3ItemHandlerOwner owner && owner.frontierV3$storageKind() == StorageBlockKind.RACK
                    ? FrontierV3ItemHandlerStorage.inventory(entity) : null);
    private static final Map<StorageBlockKind, Provider> STORAGE = Map.of(
            StorageBlockKind.CHEST, CHEST, StorageBlockKind.BARREL, BARREL, StorageBlockKind.RACK, RACK);
    /** Discovery is the admission boundary. Continuation uses the retained exact provider. */
    record StorageCandidate(BlockEntity entity, Container inventory, StorageBlockKind kind) { }
    static Optional<StorageCandidate> candidate(BlockEntity entity) {
        if (entity instanceof ChestBlockEntity chest)
            return Optional.of(new StorageCandidate(entity, chest, StorageBlockKind.CHEST));
        if (entity instanceof BarrelBlockEntity barrel)
            return Optional.of(new StorageCandidate(entity, barrel, StorageBlockKind.BARREL));
        if (entity instanceof FrontierV3ItemHandlerOwner owner) {
            var provider = STORAGE.get(owner.frontierV3$storageKind());
            if (provider == null || !provider.accepts().test(entity.getBlockState().getBlock()))
                throw new IllegalArgumentException("unregistered native inventory provider");
            return Optional.of(new StorageCandidate(entity, provider.inventory().apply(entity), owner.frontierV3$storageKind()));
        }
        return Optional.empty();
    }
    private static final Provider BENCH = new Provider(PaleMirrorProductionStations.BENCH,
            block -> block == PaleMirrorProductionStations.BENCH.get(),
            entity -> entity instanceof ProductionBenchBlockEntity bench ? bench : null);
    private static final Map<ContainerPurpose, Provider> PROVIDERS = Map.of(
            ContainerPurpose.UNSCOPED, CHEST, ContainerPurpose.SETTLEMENT_DEPOT, CHEST,
            ContainerPurpose.HIVE_STORE, CHEST,
            ContainerPurpose.EXTRACTIVE_STORAGE, CHEST, ContainerPurpose.ROUTE_MAINTENANCE, CHEST);
    private static final Provider SMELTER = new Provider(PaleMirrorProductionStations.SMELTER,
            block -> block == PaleMirrorProductionStations.SMELTER.get(),
            entity -> entity instanceof ProductionBenchBlockEntity bench ? bench : null);
    private static final Provider FORGE = new Provider(PaleMirrorProductionStations.FORGE,
            block -> block == PaleMirrorProductionStations.FORGE.get(),
            entity -> entity instanceof ProductionBenchBlockEntity bench ? bench : null);
    private static final Provider WOODWORKING = new Provider(PaleMirrorProductionStations.WOODWORKING,
            block -> block == PaleMirrorProductionStations.WOODWORKING.get(),
            entity -> entity instanceof ProductionBenchBlockEntity bench ? bench : null);
    private static final Provider SPINNING = machine(PaleMirrorProductionStations.SPINNING);
    private static final Provider WEAVING = machine(PaleMirrorProductionStations.WEAVING);
    private static Provider machine(Supplier<? extends Block> block) {
        return new Provider(block, actual -> actual == block.get(), entity -> entity instanceof ProductionBenchBlockEntity bench ? bench : null);
    }
    private static final Map<ProductionEquipment.Id, Provider> EQUIPMENT = Map.of(
            ProductionEquipment.BENCH, BENCH, ProductionEquipment.SMELTER, SMELTER, ProductionEquipment.FORGE, FORGE, ProductionEquipment.WOODWORKING, WOODWORKING, ProductionEquipment.SPINNING, SPINNING, ProductionEquipment.WEAVING, WEAVING);
    private FrontierV3FixedContainerProviders() { }
    private static Provider require(ContainerRecord record) {
        if (record.purpose() == ContainerPurpose.RESOURCE_STORAGE)
            return java.util.Objects.requireNonNull(STORAGE.get(record.storageBlock().orElseThrow()), "unregistered ordinary storage provider");
        var provider = record.purpose() == ContainerPurpose.PRODUCTION_STATION
                ? EQUIPMENT.get(record.productionStation().orElseThrow().equipmentType()) : PROVIDERS.get(record.purpose());
        if (provider == null) throw new IllegalArgumentException("no registered fixed container provider " + record.purpose());
        return provider;
    }
    static Block block(ContainerRecord record) { return require(record).block().get(); }
    static Block equipmentBlock(ProductionEquipment.Id equipment) {
        var provider = EQUIPMENT.get(equipment);
        if (provider == null) throw new IllegalArgumentException("unsupported equipment " + equipment);
        return provider.block().get();
    }
    static net.minecraft.world.level.block.state.BlockState state(ContainerRecord record) {
        return record.productionStation().map(spec -> equipmentState(spec.equipmentType(), spec.facing()))
                .orElseGet(() -> block(record).defaultBlockState());
    }
    static net.minecraft.world.level.block.state.BlockState equipmentState(ProductionEquipment.Id type,
            io.farfrontier.palemirror.frontier.v3.model.FacilityFacing facing) {
        var state = FrontierV3BlockStates.resolve(io.farfrontier.palemirror.frontier.v3.model.ProductionEquipment.installation(type, facing));
        if (state.getBlock() != equipmentBlock(type)) throw new IllegalArgumentException("equipment appearance differs from its registered native inventory provider");
        return state;
    }
    static boolean acceptsBlock(ContainerRecord record, net.minecraft.world.level.block.state.BlockState state) {
        // Rotation changes presentation/placement, not this exact block entity's inventory identity.
        return require(record).accepts().test(state.getBlock());
    }
    static boolean matchesMount(io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpec mount,
                                net.minecraft.world.level.block.state.BlockState observed) {
        return observed.equals(equipmentState(mount.equipmentType(), mount.facing()));
    }
    static Optional<FrontierV3PhysicalContainer> inspect(ServerLevel level, BlockPos pos, ContainerRecord record) {
        if (!FrontierV3LoadedWorld.ready(level, pos)) return Optional.empty();
        if (!acceptsBlock(record, level.getBlockState(pos))) return Optional.empty();
        var entity = level.getBlockEntity(pos);
        if (entity == null) return Optional.empty();
        return observed(entity, record);
    }
    /** onRemove may run after the palette changed; the old declared entity is the witness. */
    static Optional<FrontierV3PhysicalContainer> observed(BlockEntity entity, ContainerRecord record) {
        var provider = require(record);
        var inventory = provider.inventory().apply(entity);
        if (inventory == null) return Optional.empty();
        if (inventory.getContainerSize() != record.slotCount())
            throw new IllegalArgumentException("declared fixed container capacity differs from physical provider");
        if (record.productionStation().isPresent()) {
            var spec = record.productionStation().orElseThrow();
            if (!spec.inputSlots().equals(java.util.stream.IntStream.range(0, ProductionBenchBlockEntity.INPUT_COUNT).boxed().toList()) || spec.outputSlot() != ProductionBenchBlockEntity.OUTPUT
                    || spec.fuelSlot().isPresent() && spec.fuelSlot().getAsInt() != ProductionBenchBlockEntity.FUEL
                    || spec.maintenanceSlot().isPresent() && spec.maintenanceSlot().getAsInt() != ProductionBenchBlockEntity.MAINTENANCE_TARGET)
                throw new IllegalArgumentException("station port layout differs from registered equipment adapter");
        }
        return Optional.of(new FrontierV3PhysicalContainer(record.id(), inventory, entity.getPersistentData(), entity.getBlockPos(),
                () -> FrontierV3OperationBlockEntityParticipant.current(entity)));
    }
}

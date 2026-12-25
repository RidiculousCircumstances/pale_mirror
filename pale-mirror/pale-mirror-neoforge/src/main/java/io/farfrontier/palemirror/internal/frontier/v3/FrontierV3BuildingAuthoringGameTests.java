package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;

import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Native authored-content identity and geometry checks; no gameplay acceptance. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3BuildingAuthoringGameTests {
    @GameTest(batch="pm-frontier-v3-scene-local-navigation",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=30)
    public static void initialFabricRetainsGolemShapedDecorationsWithoutPlacementGameplay(GameTestHelper helper) {
        var level=helper.getLevel();var base=helper.absolutePos(new net.minecraft.core.BlockPos(12,31,12));
        var snapshots=java.util.List.copyOf(level.capturedBlockSnapshots);
        var owner=new io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTarget(
                io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:native-genesis-decoration"));
        var cells=new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.GrayboxCell>();
        for(int index=0;index<2;index++) {
            var stem=base.east(index*6);
            for(var at:java.util.List.of(stem,stem.above(),stem.above().west(),stem.above().east(),stem.above(2))) {
                var block=at.equals(stem.above(2)) ? index==0 ? net.minecraft.world.level.block.Blocks.CARVED_PUMPKIN
                        : net.minecraft.world.level.block.Blocks.JACK_O_LANTERN : net.minecraft.world.level.block.Blocks.IRON_BLOCK;
                cells.add(new io.farfrontier.palemirror.frontier.v3.model.GrayboxCell(
                        new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(at.getX(),at.getY(),at.getZ()),owner,
                        new io.farfrontier.palemirror.frontier.v3.model.StructureMaterial.Authored(
                                FrontierV3BlockStates.describe(block.defaultBlockState()),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString(),java.util.Optional.empty()),
                        io.farfrontier.palemirror.frontier.v3.model.GrayboxSemanticPart.WALL));
            }
        }
        for(var cell:cells)FrontierV3NaturalGenesis.applyFabricCell(level,cell);
        FrontierV3NaturalGenesis.requireFabricPostimages(level,cells);
        helper.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.animal.IronGolem.class,
                new net.minecraft.world.phys.AABB(base).inflate(12)).isEmpty(),"initial assembly must not consume decorations or spawn a native golem");
        helper.assertTrue(!level.captureBlockSnapshots && level.capturedBlockSnapshots.equals(snapshots),"assembly must restore capture state without retaining temporary snapshots");
        var ordinary=base.south(8);
        for(var at:java.util.List.of(ordinary,ordinary.above(),ordinary.above().west(),ordinary.above().east()))
            level.setBlock(at,net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState(),18);
        level.setBlock(ordinary.above(2),net.minecraft.world.level.block.Blocks.CARVED_PUMPKIN.defaultBlockState(),18);
        helper.assertTrue(level.getBlockState(ordinary).isAir(),"ordinary placement after assembly must still create its golem");
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=30)
    public static void naturalFabricKeepsBothDoorHalvesWhenReplacingSoilAndItsPlant(GameTestHelper helper) {
        var level=helper.getLevel();var base=helper.absolutePos(new net.minecraft.core.BlockPos(5,31,5));
        var door=net.minecraft.world.level.block.Blocks.SPRUCE_DOOR.defaultBlockState();
        var top=door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
        // Actual failing preimages: soil under short grass. Ordinary neighbour updates
        // remove the plant, which removes an as-yet unpaired lower door in return.
        for(var at:java.util.List.of(base,base.east(3))) {
            level.setBlock(at.below(),net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState(),18);
            level.setBlock(at,net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(),18);
            level.setBlock(at.above(),net.minecraft.world.level.block.Blocks.SHORT_GRASS.defaultBlockState(),18);
        }
        level.setBlock(base,door,2);level.setBlock(base.above(),top,2);
        helper.assertTrue(level.getBlockState(base).isAir(),"the native neighbour cascade reproduces the original half-door loss");
        var target=base.east(3);
        var owner=new io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTarget(
                io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:native-genesis-door"));
        var cells=new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.model.GrayboxCell>();
        for(var at:java.util.List.of(target,target.above())) {
            var state=at.equals(target)?door:top;
            cells.add(new io.farfrontier.palemirror.frontier.v3.model.GrayboxCell(
                    new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(at.getX(),at.getY(),at.getZ()),owner,
                    new io.farfrontier.palemirror.frontier.v3.model.StructureMaterial.Authored(
                            FrontierV3BlockStates.describe(state),"minecraft:spruce_door",java.util.Optional.empty()),
                    io.farfrontier.palemirror.frontier.v3.model.GrayboxSemanticPart.WALL));
        }
        // Collisionless tall grass must be explicit AIR work: a KNOWN_SHAPE floor
        // intentionally does not trigger neighbour survival or clear either half.
        var grassSite=base.east(6);
        level.setBlock(grassSite,net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(),18);
        var grass=net.minecraft.world.level.block.Blocks.TALL_GRASS.defaultBlockState();
        level.setBlock(grassSite.above(),grass,18);
        level.setBlock(grassSite.above(2),grass.setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),18);
        for(int rise=0;rise<=2;rise++) {
            var at=grassSite.above(rise);
            var block=rise==0?net.minecraft.world.level.block.Blocks.STONE_BRICKS:net.minecraft.world.level.block.Blocks.AIR;
            var cell=new io.farfrontier.palemirror.frontier.v3.model.GrayboxCell(
                    new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(at.getX(),at.getY(),at.getZ()),owner,
                    new io.farfrontier.palemirror.frontier.v3.model.StructureMaterial.Authored(
                            FrontierV3BlockStates.describe(block.defaultBlockState()),rise==0?"minecraft:stone_bricks":"minecraft:air"),
                    io.farfrontier.palemirror.frontier.v3.model.GrayboxSemanticPart.FOUNDATION);
            cells.add(cell);
            if(rise==0) {
                FrontierV3NaturalGenesis.applyFabricCell(level,cell);
                helper.assertTrue(level.getBlockState(grassSite.above()).is(net.minecraft.world.level.block.Blocks.TALL_GRASS),
                        "the native engine reproduces unsupported grass over the new stone floor");
            }
        }
        // An interrupted initial write can resume exact pre/postimages without removing
        // either half; completed worlds never call this initial-application boundary.
        FrontierV3NaturalGenesis.applyFabricCell(level,cells.getFirst());
        for(var cell:cells)FrontierV3NaturalGenesis.applyFabricCell(level,cell);
        FrontierV3NaturalGenesis.requireFabricPostimages(level,cells);
        helper.runAfterDelay(2,()->{
            FrontierV3NaturalGenesis.requireFabricPostimages(level,cells);
            level.setBlock(target,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),18);
            boolean rejected=false;
            try { FrontierV3NaturalGenesis.requireFabricPostimages(level,cells); }
            catch(IllegalStateException mismatch) { rejected=true; }
            helper.assertTrue(rejected,"changed postimages must refuse a successful genesis receipt");
            helper.assertTrue(level.getBlockState(target).isAir(),"postimage inspection must not repair physical drift");
            helper.succeed();
        });
    }
    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=100)
    public static void furnishedRestaurantFurnitureSettlesInAllRotations(GameTestHelper helper) {
        var definition=BuildingCatalog.standard().require(new BuildingTemplateId("pale_mirror:medieval_spruce/kitchen_furnished_5"));
        var furniture=definition.blocks().entrySet().stream().filter(e->e.getValue().state().kind().startsWith("handcrafted:")).toList();
        helper.assertTrue(furniture.size()==44,"28 seats and 16 table sections are explicit authored furniture");
        var level=helper.getLevel();var origin=helper.absolutePos(new net.minecraft.core.BlockPos(16,5,16));
        for(int turn=0;turn<4;turn++) {
            var placement=new BuildingPlacement(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(origin.getX(),origin.getY(),origin.getZ()),
                    new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(12,2,13),
                    io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.SOUTH,
                    io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.values()[turn]);
            helper.runAfterDelay(turn*4,()-> {
                for(int x=-12;x<=12;x++)for(int z=-12;z<=12;z++)for(int y=-1;y<=5;y++)
                    level.setBlock(origin.offset(x,y,z),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
                for(var entry:furniture) {
                    var p=placement.world(entry.getKey());var at=new net.minecraft.core.BlockPos(p.x(),p.y(),p.z());
                    level.setBlock(at.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                    level.setBlock(at,FrontierV3BlockStates.resolve(placement.state(entry.getValue().state())),3);
                }
                helper.runAfterDelay(2,()-> {
                    for(var entry:furniture) {
                        var p=placement.world(entry.getKey());
                        var actual=FrontierV3BlockStates.describe(level.getBlockState(new net.minecraft.core.BlockPos(p.x(),p.y(),p.z())));
                        helper.assertTrue(placement.state(entry.getValue().state()).equals(actual),
                                "restaurant furniture neighbour shape "+entry.getKey()+" expected="+placement.state(entry.getValue().state())+" actual="+actual);
                    }
                });
            });
        }
        helper.runAfterDelay(16,helper::succeed);
    }
    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=100)
    public static void maximumKitchenFurnitureRetainsItsActualNeighbourShapeInAllRotations(GameTestHelper helper) {
        var definition = BuildingCatalog.standard().require(new BuildingTemplateId("pale_mirror:medieval_spruce/kitchen_leisure_5"));
        var furniture = definition.blocks().entrySet().stream()
                .filter(e -> e.getValue().state().kind().startsWith("handcrafted:")).toList();
        helper.assertTrue(furniture.size() == 15, "six dining chairs, two rest benches and seven table sections preserve their distinct zones");
        var level = helper.getLevel();
        var origin = helper.absolutePos(new net.minecraft.core.BlockPos(16, 5, 16));
        for (int turn = 0; turn < 4; turn++) {
            var placement = new BuildingPlacement(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(origin.getX(),origin.getY(),origin.getZ()),
                    new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(17,2,14),
                    io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.SOUTH,
                    io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.values()[turn]);
            helper.runAfterDelay(turn * 4, () -> {
                for (int x=-12;x<=12;x++) for (int z=-12;z<=12;z++) {
                    level.setBlock(origin.offset(x,-1,z),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
                    level.setBlock(origin.offset(x,0,z),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
                }
                for (var entry : furniture) {
                    var p=placement.world(entry.getKey());
                    level.setBlock(new net.minecraft.core.BlockPos(p.x(),p.y(),p.z()),FrontierV3BlockStates.resolve(placement.state(entry.getValue().state())),3);
                }
                helper.runAfterDelay(2, () -> {
                    for (var entry : furniture) {
                        var p=placement.world(entry.getKey());
                        var actual=FrontierV3BlockStates.describe(level.getBlockState(new net.minecraft.core.BlockPos(p.x(),p.y(),p.z())));
                        helper.assertTrue(placement.state(entry.getValue().state()).equals(actual),
                                "maximum kitchen furniture settles to its declared native shape: "
                                        +entry.getKey()+" expected="+placement.state(entry.getValue().state())+" actual="+actual);
                    }
                });
            });
        }
        helper.runAfterDelay(16,helper::succeed);
    }
    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=100)
    public static void nativeStorageContactIsReachableThroughTheAuthoredEntrance(GameTestHelper helper) {
        var catalog=BuildingCatalog.standard();
        var definition=catalog.require(catalog.select(BuildingCatalog.MEDIEVAL_SPRUCE,
                io.farfrontier.palemirror.frontier.v3.model.StructureKind.KITCHEN),
                io.farfrontier.palemirror.frontier.v3.model.StructureKind.KITCHEN);
        var level=helper.getLevel();var origin=helper.absolutePos(new net.minecraft.core.BlockPos(5,31,5));
        for(int y=-1;y<=1;y++)for(int x=-3;x<28;x++)for(int z=-3;z<28;z++)level.setBlock(origin.offset(x,y,z),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
        for(var entry:definition.blocks().entrySet().stream().sorted(java.util.Comparator.comparingInt(e -> e.getKey().y())).toList()) {
            var p=entry.getKey();var block=entry.getValue();var at=origin.offset(p.x(),p.y(),p.z());
            var material=new io.farfrontier.palemirror.frontier.v3.model.StructureMaterial.Authored(block.state(),block.repairItem(),block.data());
            level.setBlock(at,FrontierV3GrayboxPalette.block(material),2);
            FrontierV3AuthoredBlockData.apply(level,at,material);
        }
        var port=AuthoredStoragePlan.connectedInventoryPorts(definition).getFirst();
        var contact=port.station().support();var target=origin.offset(contact.x(),contact.y()+1,contact.z());
        var actor=net.minecraft.world.entity.EntityType.VILLAGER.create(level);actor.setNoAi(true);level.addFreshEntity(actor);
        helper.runAfterDelay(3,() -> {
            var front=definition.primaryEntranceDefinition().supports().getFirst();
            actor.moveTo(origin.getX()+front.x()+.5,origin.getY()+front.y()+1,origin.getZ()+front.z()+.5,0,0);
            actor.setOnGround(true);
            var query=FrontierV3PedestrianTraffic.query(level,actor,target,new FrontierV3NavigationScope.ObservedWorld(
                    new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(origin.getX()-8,origin.getZ()-8,48,48)),
                    java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER));
            helper.assertTrue(query.path()!=null && query.path().canReach()
                    && FrontierV3PathClearance.path(level,actor,query.path()),
                    "the existing kitchen inventory is reachable from its declared entrance with native door capability");
            actor.discard();helper.succeed();
        });
    }

    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=100)
    public static void handcraftedKitchenTablesSettleAgainstNeighboursInEveryRotation(GameTestHelper helper) {
        var catalog = BuildingCatalog.standard();
        var definition = catalog.require(catalog.select(BuildingCatalog.MEDIEVAL_SPRUCE,
                io.farfrontier.palemirror.frontier.v3.model.StructureKind.KITCHEN),
                io.farfrontier.palemirror.frontier.v3.model.StructureKind.KITCHEN);
        var furniture = definition.blocks().entrySet().stream()
                .filter(e -> e.getValue().state().kind().startsWith("handcrafted:")).toList();
        helper.assertTrue(furniture.size() == 10, "reviewed kitchen has six real chairs and four table blocks");
        var origin = helper.absolutePos(new net.minecraft.core.BlockPos(10, 5, 10));
        var level = helper.getLevel();
        for (int turn = 0; turn < 4; turn++) {
            var facing = io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.values()[turn];
            var placement = new BuildingPlacement(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(
                    origin.getX(), origin.getY(), origin.getZ()),
                    new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(15, 2, 12),
                    io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.SOUTH, facing);
            helper.runAfterDelay(turn * 4, () -> {
                for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
                    level.setBlock(origin.offset(x, -1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(origin.offset(x, 0, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                for (var entry : furniture) {
                    var p = placement.world(entry.getKey());
                    level.setBlock(new net.minecraft.core.BlockPos(p.x(), p.y(), p.z()),
                            FrontierV3BlockStates.resolve(placement.state(entry.getValue().state())), 3);
                }
                helper.runAfterDelay(2, () -> {
                    for (var entry : furniture) {
                        var p = placement.world(entry.getKey());
                        var at = new net.minecraft.core.BlockPos(p.x(), p.y(), p.z());
                        var actual = level.getBlockState(at);
                        var described = FrontierV3BlockStates.describe(actual);
                        helper.assertTrue(io.farfrontier.palemirror.frontier.v3.model.StructuralMaterialIdentity.matches(
                                placement.state(entry.getValue().state()), described), "settled furniture retains native identity/facing");
                        helper.assertTrue(!actual.getCollisionShape(level, at).isEmpty(), "real registered furniture retains its collision");
                        if (entry.getKey().equals(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(13, 2, 14))) {
                            var direction = placement.direction(io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.EAST);
                            helper.assertTrue(described.properties().get("shape").equals(direction.name().toLowerCase(java.util.Locale.ROOT) + "_side"),
                                    "connected table shape must settle against its rotated neighbour");
                        }
                    }
                });
            });
        }
        helper.runAfterDelay(16, helper::succeed);
    }

    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=30)
    public static void linkedDoorsRetainBothVerticalHalvesAndRejectUnrelatedNeighbours(GameTestHelper helper) {
        var level=helper.getLevel();var base=helper.absolutePos(new net.minecraft.core.BlockPos(1,1,1));
        var door=net.minecraft.world.level.block.Blocks.SPRUCE_DOOR;
        var left=door.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING,net.minecraft.core.Direction.NORTH);
        var right=left.setValue(net.minecraft.world.level.block.DoorBlock.HINGE,net.minecraft.world.level.block.state.properties.DoorHingeSide.RIGHT);
        var other=base.east();
        for(var p:java.util.List.of(base,other))level.setBlock(p.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        for(var e:java.util.Map.of(base,left,other,right).entrySet()) {
            level.setBlock(e.getKey(),e.getValue(),3);
            level.setBlock(e.getKey().above(),e.getValue().setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),3);
        }
        for(boolean open:java.util.List.of(true,false)) {
            var states=FrontierV3PassageBlocks.linkedDoorStates(level,base.above(),open);
            helper.assertTrue(states.size()==4,"both leaves and vertical halves share the native plan");
            FrontierV3PassageBlocks.completeLinkedDoors(level,null,states);
            helper.assertTrue(states.entrySet().stream().allMatch(e -> level.getBlockState(e.getKey()).equals(e.getValue())),"paired native outcome");
        }
        level.setBlock(other,left,3);level.setBlock(other.above(),left.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),3);
        helper.assertTrue(FrontierV3PassageBlocks.linkedDoorStates(level,base,true).size()==2,"same-hinge doors are independent");
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=30)
    public static void plannedGateUseMatchesVanillaFromEverySide(GameTestHelper helper) {
        var level=helper.getLevel();var position=helper.absolutePos(new net.minecraft.core.BlockPos(1,1,1));
        var player=helper.makeMockServerPlayerInLevel();
        for(var facing:net.minecraft.core.Direction.Plane.HORIZONTAL) for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
            for(boolean open:java.util.List.of(false,true)) {
                var before=net.minecraft.world.level.block.Blocks.SPRUCE_FENCE_GATE.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.FenceGateBlock.FACING,facing)
                        .setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN,open);
                level.setBlock(position,before,2);player.setYRot(direction.toYRot());
                var planned=FrontierV3PassageBlocks.playerTransition(before,player.getDirection());
                before.useWithoutItem(level,player,new net.minecraft.world.phys.BlockHitResult(
                        net.minecraft.world.phys.Vec3.atCenterOf(position),net.minecraft.core.Direction.UP,position,false));
                helper.assertTrue(level.getBlockState(position).equals(planned),"planned gate transition must equal the actual native action");
                helper.assertTrue(FrontierV3GrayboxPalette.sameStructure(before,planned),"native gate swing cannot damage architecture");
            }
        helper.succeed();
    }
    @GameTest(
            batch = "pm-frontier-v3-building-authoring",
            templateNamespace = "minecraft",
            template = "bastion/mobs/empty",
            timeoutTicks = 30)
    public static void compileDeclaredNativeCollisionFacts(GameTestHelper helper) throws Exception {
        var failures=new java.util.ArrayList<String>();
        for (var path : BuildingCatalog.assetPaths()) {
          try {
            var prefix = "/io/farfrontier/palemirror/frontier/v3/buildings/" + path;
            byte[] bytes;
            try (var input =
                    FrontierV3BuildingAuthoringGameTests.class.getResourceAsStream(
                            prefix + ".blocks")) {
                if (input == null) throw new IllegalStateException("missing authored asset");
                bytes = input.readAllBytes();
            }
            var blocks = BuildingDefinitionFormat.blocks(bytes);
            try (var input =
                    FrontierV3BuildingAuthoringGameTests.class.getResourceAsStream(
                            prefix + ".nbt")) {
                if (input == null) throw new IllegalStateException("missing native structure");
                FrontierV3BuildingAuthoring.requireNativeTemplate(input.readAllBytes(), blocks);
            }
            var facts = FrontierV3BuildingAuthoring.collisionFacts(blocks);
            var decoded = BuildingCollisionCatalog.decode(facts.getBytes(StandardCharsets.UTF_8));
            byte[] markup;
            try (var input =
                    FrontierV3BuildingAuthoringGameTests.class.getResourceAsStream(
                            prefix + ".properties")) {
                if (input == null) throw new IllegalStateException("missing markup");
                markup = input.readAllBytes();
            }
            var definition =
                    BuildingDefinitionFormat.decode(
                            BuildingDefinitionFormat.properties(markup),
                            blocks,
                            BuildingCatalog.sha256(markup, bytes));
            // Preserve actual compiled facts even when annotation validation fails, so the
            // content author can diagnose all assets in one pass. This is not promotion.
            var certificate=Path.of("building-authoring",path+".geometry");
            Files.createDirectories(certificate.getParent());Files.writeString(certificate,facts,StandardCharsets.UTF_8);
            FrontierV3BuildingAuthoring.validate(definition, decoded);
            helper.assertTrue(
                    !decoded.isEmpty(), "registry compilation must have actual collision facts");
            // Task-owned build output, consumed deliberately by the content author, never live
            // resources.
            var output = Path.of("building-authoring", path + ".geometry");
            Files.createDirectories(output.getParent());
            Files.writeString(output, facts, StandardCharsets.UTF_8);
          } catch(Exception failure) {failures.add(path+": "+failure.getClass().getSimpleName()+": "+failure.getMessage());}
        }
        if (!failures.isEmpty()) {
            Files.writeString(Path.of("building-authoring", "failures.txt"), String.join("\n", failures), StandardCharsets.UTF_8);
            helper.fail(failures.size() + " authored assets failed; see building-authoring/failures.txt");
        }
        helper.succeed();
    }

    @GameTest(batch="pm-frontier-v3-building-authoring",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=30)
    public static void equipmentModelsFollowDeclaredMountsAndAllNativeRotations(GameTestHelper helper) {
        var state=io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState.initial(
                io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrapper.create(
                        new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:equipment-facing"),139));
        for(var home:state.bootstrap().settlements()) for(var facility:home.structures()) {
            if(!io.farfrontier.palemirror.frontier.v3.model.ProductionFacilityLayout.supports(facility.kind()))continue;
            for(var spec:io.farfrontier.palemirror.frontier.v3.model.ProductionFacilityLayout.stations(facility)) {
            var record=state.inventory().containers().get(spec.containerId());
            var block=FrontierV3FixedContainerProviders.state(record);
            var property=io.farfrontier.palemirror.internal.production.ProductionBenchBlock.FACING;
            helper.assertTrue(block.getValue(property).name().equals(spec.facing().name()),"native machine must face its exact operator");
            helper.assertTrue(FrontierV3FixedContainerProviders.acceptsBlock(record,block),"correct installation accepted");
            helper.assertTrue(!FrontierV3FixedContainerProviders.matchesMount(spec,block.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90)),
                    "wrong orientation is not adopted or overwritten as the declared machine");
            helper.assertTrue(FrontierV3FixedContainerProviders.acceptsBlock(record,block.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90)),
                    "turning an installed machine must not erase its inventory provider or custody");
            helper.assertTrue(block.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90).getValue(property)==block.getValue(property).getClockWise(),
                    "native rotation must agree with mount rotation");
        }
        }
        helper.succeed();
    }

    @GameTest(batch="pm-frontier-v3-building-authoring", templateNamespace="minecraft",
            template="bastion/mobs/empty", timeoutTicks=30)
    public static void signIdentityUsesNativeTextNormalizationButRejectsChangedText(GameTestHelper helper) {
        var position = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
        var level = helper.getLevel();
        level.setBlock(position.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(position, net.minecraft.world.level.block.Blocks.OAK_SIGN.defaultBlockState(), 3);
        var sign = (net.minecraft.world.level.block.entity.SignBlockEntity) level.getBlockEntity(position);
        var tag = sign.saveWithoutMetadata(level.registryAccess());
        var front = tag.getCompound("front_text");
        front.put("filtered_messages", front.getList("messages", net.minecraft.nbt.Tag.TAG_STRING).copy());
        var payload = new net.minecraft.nbt.CompoundTag();
        payload.put("front_text", front);
        var data = new io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData(
                io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData.Kind.SIGN_TEXT,
                net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion(), payload.toString());
        tag.merge(payload); sign.loadWithComponents(tag, level.registryAccess());
        helper.assertTrue(FrontierV3AuthoredBlockData.matches(level, position, data),
                "native omission of redundant filtered text is not structural damage or a blocked chunk");
        sign.setText(sign.getText(true).setMessage(0, net.minecraft.network.chat.Component.literal("Player edit")), true);
        helper.assertTrue(!FrontierV3AuthoredBlockData.matches(level, position, data),
                "a real player text change must remain distinct from the authored payload");
        helper.succeed();
    }

    @GameTest(batch="pm-frontier-v3-building-authoring", templateNamespace="minecraft",
            template="bastion/mobs/empty", timeoutTicks=30)
    public static void materialIdentityRetainsNativeComponentsAndRejectsVisibleReplacement(GameTestHelper helper) {
        var position = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
        var level = helper.getLevel();
        var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("domum_ornamentum:shingle_slab"));
        level.setBlock(position, block.defaultBlockState(), 3);
        var entity = level.getBlockEntity(position);
        var payload = new net.minecraft.nbt.CompoundTag(); var textures = new net.minecraft.nbt.CompoundTag();
        textures.putString("minecraft:block/oak_planks", "domum_ornamentum:cobblestone_extra");
        textures.putString("minecraft:block/dark_oak_planks", "minecraft:oak_planks");
        textures.putString("minecraft:block/acacia_planks", "domum_ornamentum:cobblestone_extra");
        payload.put("textureData", textures);
        var data = new io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData(
                io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData.Kind.MATERIAL_TEXTURES,
                3465, payload.toString());
        entity.loadWithComponents(payload, level.registryAccess());
        helper.assertTrue(FrontierV3AuthoredBlockData.matches(level, position, data),
                "source components unused by the native model do not block an unchanged authored cell");
        textures.putString("minecraft:block/dark_oak_planks", "minecraft:birch_planks");
        entity.loadWithComponents(payload, level.registryAccess());
        helper.assertTrue(!FrontierV3AuthoredBlockData.matches(level, position, data),
                "changing an actual visible material must still reject authored identity");
        helper.succeed();
    }

    @GameTest(batch="pm-frontier-v3-building-authoring", templateNamespace="minecraft",
            template="bastion/mobs/empty", timeoutTicks=30)
    public static void oldBannerPatternsAreMigratedAndRemainVisible(GameTestHelper helper) {
        var level = helper.getLevel();
        var position = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
        level.setBlock(position.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(position, net.minecraft.world.level.block.Blocks.WHITE_BANNER.defaultBlockState(), 3);
        var entity = (net.minecraft.world.level.block.entity.BannerBlockEntity) level.getBlockEntity(position);
        var data = new io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData(
                io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData.Kind.BANNER_PATTERNS,
                3465, "{Patterns:[{Color:15,Pattern:\"bo\"}]}");
        var payload = FrontierV3AuthoredBlockData.payload(data);
        helper.assertTrue(payload.contains("patterns"), "vanilla migration must retain the old nonempty pattern declaration: " + payload);
        entity.loadWithComponents(payload, level.registryAccess());
        helper.assertTrue(entity.getPatterns().layers().size() == 1, "import preserves the original visible banner pattern");
        helper.assertTrue(FrontierV3AuthoredBlockData.matches(level, position, data), "migrated pattern matches its native image");
        var empty = new io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData(
                io.farfrontier.palemirror.frontier.v3.model.AuthoredBlockData.Kind.BANNER_PATTERNS,
                3465, "{Patterns:[]}");
        helper.assertTrue(!FrontierV3AuthoredBlockData.matches(level, position, empty), "an empty source may not accept a different visible pattern");
        entity.loadWithComponents(FrontierV3AuthoredBlockData.payload(empty), level.registryAccess());
        // Native load of an absent field retains old state; use a fresh block entity as genesis does.
        level.setBlockEntity(new net.minecraft.world.level.block.entity.BannerBlockEntity(position, entity.getBlockState()));
        helper.assertTrue(FrontierV3AuthoredBlockData.matches(level, position, empty), "native omission of empty patterns is legitimate");
        helper.succeed();
    }

    private FrontierV3BuildingAuthoringGameTests() {}
}

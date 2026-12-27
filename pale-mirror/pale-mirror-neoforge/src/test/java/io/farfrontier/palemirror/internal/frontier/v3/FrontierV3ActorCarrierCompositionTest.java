package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.ActorLocation;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrapper;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.nio.file.Path;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3ActorCarrierCompositionTest {
    @Test void naturalReturnRequiresTheCurrentBodyOwnerAndGenerationEvenWithoutATombstone() {
        var world = new WorldId("test:body-return-owner");
        var actor = new SubjectId("resident:body-return");
        var id = new ActorBodyId(actor, 1);
        var physical = new CanonicalOwnerId(world,
                CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var vacant = new ActorBodyState(physical,
                ActorLocation.standingOn(
                        SurfaceAnchor.at(2, 63, 4), ActorKind.RESIDENT,
                        UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty());
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1);
        assertFalse(FrontierV3ActorBodyRecognition.declaration(vacant, declaration));
        var prepared = vacant.prepare(id);
        assertTrue(FrontierV3ActorBodyRecognition.declaration(prepared, declaration));
        assertTrue(FrontierV3ActorBodyRecognition.declaration(prepared.running(id), declaration));
        assertFalse(FrontierV3ActorBodyRecognition.declaration(prepared, declaration.inactiveCarrier()));
        var foreign = new SubjectId("resident:foreign-return");
        var foreignDeclaration = new FrontierV3ActorCarrierComposition.Declaration(foreign, ActorKind.RESIDENT,
                declaration.owner(), ActorBodyId.entityId(world, foreign),
                declaration.representation(), 0, 1);
        assertFalse(FrontierV3ActorBodyRecognition.declaration(prepared, foreignDeclaration));
        var location = prepared.location();
        var absence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded(id,
                location.body(), location.condition().health(), location.body(), location.condition().health(),
                java.util.Optional.empty(), location.departurePose(), location.departurePose());
        var savedAbsent = prepared.running(id).unloaded(absence,
                new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-10, -10, 30, 30));
        assertFalse(savedAbsent.recovery().tombstones().isEmpty());
        assertFalse(FrontierV3ActorBodyRecognition.declaration(savedAbsent, declaration));
        var retired = prepared.cancelPreparation(id);
        assertTrue(retired.recovery().tombstones().isEmpty());
        assertFalse(FrontierV3ActorBodyRecognition.declaration(retired, declaration));
        var successor = retired.prepare(new ActorBodyId(actor, 2));
        assertFalse(FrontierV3ActorBodyRecognition.declaration(successor, declaration));
        assertTrue(FrontierV3ActorBodyRecognition.declaration(successor, declaration.liveBody(declaration.owner(), 0, 2)));
        assertFalse(FrontierV3ActorBodyRecognition.declaration(successor, declaration.liveBody(declaration.owner(), 0, 3)));
    }

    @Test void reconstructionContactDistinguishesSpatialPoseFromKnownGroundWithoutHorizontalRelocation() {
        var pose = new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(0, 65, 0);
        var ground = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(0, 63, 0);
        var levels = new java.util.ArrayList<>(java.util.List.of(
                io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(0, 58, 0), ground));
        var geometry = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry() {
            public io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds() { return new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-8, -8, 16, 16); }
            public io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor supportAt(int x, int z) { return ground; }
            public java.util.List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> surfacesAt(int x, int z) {
                return java.util.List.copyOf(levels);
            }
            public boolean blocked(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor surface) { return false; }
        };
        assertEquals(java.util.Optional.of(ground), FrontierV3ActorBodyController.reconstructionContact(pose, geometry));
        assertTrue(FrontierV3ActorBodyController.reconstructionContact(pose, geometry,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                surface -> surface.equals(pose.supportingSurface())).isEmpty(),
                "a physically standing original pose cannot settle through its support toward older surveyed ground");
        assertEquals(java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(0, 58, 0)),
                FrontierV3ActorBodyController.reconstructionContact(
                        new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(0, 60, 0), geometry),
                "a higher independent floor cannot move reconstruction out of its actual layer");
        assertTrue(FrontierV3ActorBodyController.reconstructionContact(new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(0, 64, 0), geometry).isEmpty(),
                "a standing pose needs no alternate contact");
        assertEquals(java.util.Optional.of(ground), FrontierV3ActorBodyController.reconstructionContact(
                new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(0, 67, 0), geometry), "gravity may complete a harmless native fall");
        assertTrue(FrontierV3ActorBodyController.reconstructionContact(new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(0, 68, 0), geometry).isEmpty(),
                "a larger unknown fall cannot turn into relocation permission");
        assertTrue(FrontierV3ActorBodyController.reconstructionContact(new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(1, 65, 0), geometry).isEmpty(),
                "the contact must retain the exact column, even from a malformed provider");
        levels.add(pose.supportingSurface());
        assertTrue(FrontierV3ActorBodyController.reconstructionContact(pose, geometry).isEmpty(),
                "known road/floor contact takes precedence over natural ground one block below it");
    }

    @Test
    void declarationRequiresOwnerRepresentationRevisionAndEpochAtItsFirstBoundary() {
        SubjectId actor = new SubjectId("resident:xact-7");
        UUID entity = UUID.fromString("7f65aa31-f6d9-42f7-9e05-8d1fe830644a");
        assertThrows(IllegalArgumentException.class, () -> new FrontierV3ActorCarrierComposition.Declaration(actor,
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                entity, FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, -2L, 1L));
        FrontierV3ActorCarrierComposition.Declaration live = new FrontierV3ActorCarrierComposition.Declaration(actor,
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                entity, FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, 2L);
        assertEquals(FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, live.inactiveCarrier().representation());
        assertEquals(0L, live.liveBody(FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, 0L, 3L).authorityRevision());
    }

    static Set<String> methodCallBoundaries(Class<?> target, String method) {
        return methodCallBoundaries(target, method, descriptor -> true);
    }
    static Set<String> methodCallBoundaries(Class<?> target, String method,
                                           java.util.function.Predicate<String> descriptorPredicate) {
        try {
            Path classes = Path.of(FrontierV3ActorCarrierComposition.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path packageRoot = classes.resolve("io/farfrontier/palemirror");
            try (var paths = Files.walk(packageRoot)) {
                return paths.filter(path -> path.toString().endsWith(".class"))
                        .filter(path -> {
                            if (classBytesWithName(path).contains("net/neoforged/neoforge/gametest/GameTestHolder")) return false;
                            boolean[] found = { false };
                            try {
                                new org.objectweb.asm.ClassReader(Files.readAllBytes(path)).accept(
                                        new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                            @Override public org.objectweb.asm.MethodVisitor visitMethod(int access, String name,
                                                    String descriptor, String signature, String[] exceptions) {
                                                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                                    @Override public void visitMethodInsn(int opcode, String owner, String name,
                                                            String descriptor, boolean isInterface) {
                                                        if (owner.equals(target.getName().replace('.', '/')) && name.equals(method)
                                                                && descriptorPredicate.test(descriptor)) found[0] = true;
                                                    }
                                                };
                                            }
                                        }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
                            } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
                            return found[0];
                        })
                        .map(path -> classes.relativize(path).toString().replace('/', '.').replace('\\', '.').replaceAll("\\.class$", ""))
                        .collect(Collectors.toUnmodifiableSet());
            }
        } catch (java.io.IOException | URISyntaxException failure) { throw new IllegalStateException(failure); }
    }

    private static String classBytesWithName(Path path) {
        try { return new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.ISO_8859_1); }
        catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
    }
}

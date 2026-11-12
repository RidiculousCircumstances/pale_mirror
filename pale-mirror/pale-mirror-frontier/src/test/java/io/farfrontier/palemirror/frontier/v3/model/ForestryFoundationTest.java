package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ForestryFoundationTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("frontier:forest"), 126,
            FrontierRulesets.installed("frontier-v3-forestry-graybox-r28"));

    @Test void preparedWorkPreferenceTracksUsableAxesWithoutInspectingWorkerRoutes() throws Exception {
        var state = FrontierWorldState.initial(BOOTSTRAP);
        var home = BOOTSTRAP.ruleset().forestry().patches().getFirst().knownBy();
        var resident = state.humanPopulation().residentsIn(home).getFirst();
        var capabilities = new EnumMap<>(resident.capabilities()); capabilities.put(HumanCapability.EXTRACTION, 50);
        resident = resident.withCapabilities(capabilities);
        state = state.withHumanPopulation(state.humanPopulation().withProfile(resident));
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(resident.id(), 2), ResidentWorkKind.FORESTRY, Map.of(resident.id(), 1)), Map.of())));
        var selector = io.farfrontier.palemirror.frontier.v3.process.ResidentWorkComposition.SELECTION;
        try (var forbidden = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(
                (geometry, from, to) -> { throw new AssertionError("forestry preference started navigation"); })) {
            var absent = selector.readPreference(state, resident, ResidentWorkKind.GUARD, 0).orElseThrow();
            assertTrue(absent.preferred(), "known trees without an available axe cannot win work priority");
            var depot = FrontierWorldState.depotId(home);
            var axe = new ExactItemStack(new SubjectId("item:forestry-preference-axe"), home, "minecraft:iron_axe", 1,
                    new InventoryCustody.ContainerSlot(depot, state.inventory().firstFreeSlot(depot).orElseThrow()), new ItemCondition(250, 0));
            var supplied = state.withInventory(state.inventory().store(axe));
            assertFalse(absent.current(supplied, 1), "new local equipment invalidates the negative opportunity");
            var executable = selector.readPreference(supplied, resident, ResidentWorkKind.GUARD, 1).orElseThrow();
            assertFalse(executable.preferred());
            var taken = supplied.withInventory(supplied.inventory().moveObservedItem(axe.id(), axe.custody(), new InventoryCustody.Actor(resident.id())));
            assertFalse(executable.current(taken, 2), "an axe promised to another activity cannot retain priority");
            var foreign = BOOTSTRAP.settlements().stream().filter(value -> !value.id().equals(home)).findFirst().orElseThrow().id();
            var foreignDepot = FrontierWorldState.depotId(foreign);
            var other = new ExactItemStack(new SubjectId("item:forestry-preference-foreign-axe"), foreign, "minecraft:iron_axe", 1,
                    new InventoryCustody.ContainerSlot(foreignDepot, state.inventory().firstFreeSlot(foreignDepot).orElseThrow()), new ItemCondition(250, 0));
            assertTrue(executable.current(supplied.withInventory(supplied.inventory().store(other)), 2));
        }
    }

    @Test void knowledgeProofIncludesLocalAbsenceButNotForeignCapturesAndRejectsAnotherRuntime() {
        var state = FrontierWorldState.initial(BOOTSTRAP); var patch = BOOTSTRAP.ruleset().forestry().patches().getFirst();
        var home = BOOTSTRAP.settlements().stream().filter(value -> value.id().equals(patch.knownBy())).findFirst().orElseThrow();
        var foreign = BOOTSTRAP.settlements().stream().max(Comparator.comparingLong(value ->
                Math.abs((long)value.anchor().x()-home.anchor().x())+Math.abs((long)value.anchor().z()-home.anchor().z()))).orElseThrow();
        var prototype = firstTree(); var before = ForestKnowledge.prepareKnownBy(state,home.id());
        var away = new TreeDescriptor(new TreeId(UUID.fromString("f73c597c-279f-4c11-a672-fa95efb115db")),1,
                prototype.provider(),prototype.species(),new BlockPosition(foreign.anchor().x()+100,prototype.origin().y(),foreign.anchor().z()+1),prototype.logs());
        var foreignChanged = state.withChanges(FrontierWorldStateUpdate.begin().forest(state.forest().admit(away)));
        assertTrue(before.current(foreignChanged,home.id()));
        assertFalse(before.current(foreignChanged,foreign.id()));
        var here = new TreeDescriptor(new TreeId(UUID.fromString("26ac13e3-684c-435e-a65f-a95322e65e0f")),1,
                prototype.provider(),prototype.species(),new BlockPosition(home.anchor().x()+(patch.innerRadius()+patch.outerRadius())/2,
                prototype.origin().y(),home.anchor().z()+1),prototype.logs());
        var changed = foreignChanged.withChanges(FrontierWorldStateUpdate.begin().forest(foreignChanged.forest().admit(here)));
        assertFalse(before.current(changed,home.id()), "a newly captured local declaration changes negative knowledge");
        var after = ForestKnowledge.prepareKnownBy(changed,home.id());
        assertTrue(after.headers().stream().anyMatch(header -> header.tree().id().equals(here.id())));
        assertTrue(after.current(changed,home.id()));
        var reloaded = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(changed));
        assertFalse(after.current(reloaded,home.id()));
        assertEquals(after.headers(),ForestKnowledge.prepareKnownBy(reloaded,home.id()).headers());
    }
    @Test void immutableNaturalFactsAreSharedAcrossPreparationAndPublicationThreads() throws Exception {
        var state = FrontierWorldState.initial(BOOTSTRAP);
        var provider = new ForestryKnownGeometry();
        var snapshot = provider.snapshot(state);
        try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            assertSame(snapshot, worker.submit(() -> provider.snapshot(state)).get(),
                    "an unchanged forest must not invalidate all route views when the preparation thread changes");
            var tree = firstTree();
            var changed = state.withChanges(FrontierWorldStateUpdate.begin().forest(state.forest().admit(tree)));
            var next = worker.submit(() -> provider.snapshot(changed)).get();
            assertNotSame(snapshot, next, "a changed forest retains its own immutable geometry image");
            assertSame(snapshot, provider.snapshot(state), "a predecessor read cannot overwrite the successor image");
            assertSame(next, provider.snapshot(changed));
        }
    }
    @Test void authoredForestUsesThreeDeclaredHomesAndOneConsistentTreeAcrossChunkQueries() {
        var rules = BOOTSTRAP.ruleset().forestry(); var plan = GrayboxForestPlan.compile(BOOTSTRAP);
        var miners = GrayboxQuarryPlan.producerSettlements(BOOTSTRAP).stream().map(Settlement::id).collect(java.util.stream.Collectors.toSet());
        assertEquals(3, rules.patches().size());
        assertEquals(1, rules.patches().stream().filter(patch -> miners.contains(patch.knownBy())).count());
        var trees = new HashMap<TreeId, TreeDescriptor>();
        var images = new HashMap<ForestRegion, Map<BlockPosition, io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>>();
        for (var patch : rules.patches()) {
            var home = BOOTSTRAP.settlements().stream().filter(s -> s.id().equals(patch.knownBy())).findFirst().orElseThrow();
            int before = trees.size();
            for (int x = (home.anchor().x() - patch.outerRadius()) >> 4; x <= (home.anchor().x() + patch.outerRadius()) >> 4; x++)
                for (int z = (home.anchor().z() - patch.outerRadius()) >> 4; z <= (home.anchor().z() + patch.outerRadius()) >> 4; z++)
                    for (var tree : plan.touching(new ForestRegion(x, z))) {
                        var previous = trees.putIfAbsent(tree.id(), tree);
                        if (previous != null) assertEquals(previous, tree, "chunk query cannot change a tree's composition");
                    }
            assertTrue(trees.size() > before, "each declared home must have an actual usable forest");
        }
        for (var tree : trees.values()) for (int i = 0; i < tree.logs().size(); i++) {
            var position = tree.logs().position(tree.origin(), i); var region = ForestRegion.containing(position);
            assertTrue(plan.touching(region).contains(tree));
            assertEquals(tree.logs().block(i), images.computeIfAbsent(region, plan::blocksIn).get(position));
        }
    }
    @Test void aCapturedTreeOutsideAuthoredPatchesStillOverridesAnUnknownRegion() {
        var origin = new BlockPosition(BOOTSTRAP.bounds().minX() + 32, 64, BOOTSTRAP.bounds().minZ() + 32);
        var region = ForestRegion.containing(origin);
        assertFalse(GrayboxForestPlan.compile(BOOTSTRAP).mayTouch(region));
        var prototype = firstTree();
        var tree = new TreeDescriptor(new TreeId(UUID.fromString("bcc6524a-67a7-454d-a7ef-1cb9537e46f4")), 1,
                "minecraft:tree_feature", prototype.species(), origin, prototype.logs());
        var state = FrontierWorldState.initial(BOOTSTRAP);
        var provider = new ForestryKnownGeometry();
        var before = provider.snapshot(state);
        state = state.withChanges(FrontierWorldStateUpdate.begin().forest(state.forest().admit(tree)));
        var after = provider.snapshot(state);
        var base = new BoundedPedestrianApproach.SurveyedSurface() {
            public SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public java.util.OptionalInt uniformSupport(WorldBounds area) { return java.util.OptionalInt.of(63); }
        };
        var area = new WorldBounds(origin.x(), origin.z(), 1, 1);
        assertEquals(java.util.OptionalInt.of(63), before.overlay(base).uniformSupport(area));
        assertTrue(after.overlay(base).uniformSupport(area).isEmpty(), "new captured coverage revokes the old area certificate");
        assertEquals(java.util.OptionalInt.of(63), before.overlay(base).uniformSupport(area), "the old immutable image stays unchanged");
        var geometry = after.overlay((x, z) -> null);
        assertTrue(geometry.collisionAt(origin).isPresent(), "captured trees must not depend on initial forest coverage");
        assertTrue(geometry.collisionAt(origin.offset(0, -1, 0)).isEmpty(), "a sparse overlay cannot invent ground knowledge");
    }
    @Test void playerWithdrawalPersistsThroughUnrelatedUpdateAndRecoveryWithoutIssuingWood() {
        var initial = FrontierWorldState.initial(BOOTSTRAP); var tree = firstTree();
        var referenceBefore = TreeReference.declaredBy(tree);
        var header = ForestKnowledge.knownBy(initial, BOOTSTRAP.ruleset().forestry().patches().getFirst().knownBy())
                .stream().filter(value -> value.tree().equals(referenceBefore)).findFirst().orElseThrow();
        assertEquals(tree.species(), header.species());
        assertEquals(tree.logs().size(), ForestKnowledge.remaining(initial, header));
        var home = BOOTSTRAP.ruleset().forestry().patches().getFirst().knownBy();
        long total = ForestKnowledge.remaining(initial, home, tree.species());
        assertEquals(ForestKnowledge.knownBy(initial, home).stream().filter(value -> value.species().equals(tree.species()))
                .mapToLong(GrayboxForestPlan.Header::logs).sum(), total);
        assertEquals(0, ForestKnowledge.remaining(initial, home, "minecraft:birch"));
        var preparing = ForestrySourceCustody.apply(initial, ForestrySourceCustody.object(referenceBefore),
                new ForestrySourceBoundary(referenceBefore, ForestrySourceBoundary.Operation.PREPARE, 0, 0,
                        ForestrySourceCustody.fingerprint(ForestTree.initial(tree))), 1);
        initial = initial.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(preparing));
        var lease = preparing.custodyByScope().get(ForestrySourceCustody.scope(referenceBefore));
        var observation = new ForestObservation.Withdrawn(List.of(new ForestObservation.Withdrawal(tree, 1,
                lease.authorityEpoch(), lease.expectedReplicaRevision(), List.of(0))));
        var changed = ForestObservation.apply(initial, observation, 2);
        assertSame(initial.inventory(), changed.inventory(), "external removal is not a lumberjack receipt");
        var unrelated = changed.withHumanPopulation(changed.humanPopulation());
        var reference = TreeReference.declaredBy(tree);
        assertFalse(unrelated.forest().require(reference).present(0));
        var codec = new FrontierWorldStateCodec(); var restored = codec.decode(codec.encode(unrelated));
        assertEquals(changed.forest(), restored.forest());
        assertFalse(restored.forest().require(reference).present(0));
        assertEquals(tree.logs().size() - 1, ForestKnowledge.remaining(restored, header));
        assertEquals(total - 1, ForestKnowledge.remaining(restored, home, tree.species()));
        assertEquals(total, ForestKnowledge.remaining(FrontierWorldState.initial(BOOTSTRAP), home, tree.species()),
                "reading changed source facts must preserve the predecessor image");
        var stale = new GrayboxForestPlan.Header(new TreeReference(reference.id(), reference.generation() + 1, reference.region()),
                header.origin(), header.logs(), header.species(), header.operation());
        assertThrows(IllegalArgumentException.class, () -> ForestKnowledge.remaining(restored, stale));
        assertThrows(IllegalArgumentException.class, () -> ForestObservation.apply(restored, observation, 3));
        assertThrows(IllegalArgumentException.class, () -> restored.forest().require(new TreeReference(reference.id(),
                reference.generation() + 1, reference.region())));
        assertThrows(IllegalArgumentException.class, () -> restored.forest().replace(restored.forest().require(reference),
                new ForestTree(tree, 3, new long[Math.ceilDiv(tree.logs().size(), 64)])));
    }
    @Test void reserveStopsAtItsTargetAndRestartsOnlyBelowTheResumeThresholdAfterActualLoss() {
        var state = FrontierWorldState.initial(BOOTSTRAP); var home = new SubjectId("settlement:7");
        var rules = BOOTSTRAP.ruleset().forestry(); String kind = "minecraft:oak_log";
        var container = state.inventory().containers().values().stream().filter(record -> record.ownerId().equals(home)
                && record.storage().filter(policy -> policy.filter().accepts(kind)).isPresent()).findFirst().orElseThrow();
        var lot = new SubjectId("lot:forest-reserve-fixture"); var staging = new SubjectId("custody:forest-reserve-fixture");
        var existing = FungibleResourceCustodySupport.accountAtContainer(state, container.id());
        var account = existing.map(CustodyAccount::id).orElseGet(() -> ReferenceContainerCustody.scopeId(container.id()));
        var resources = state.inventory().fungibleResources().issue(new ResourceLot(lot, home, kind, rules.reserveItems(), "fixture:wood", List.of()),
                new CustodyAccount(staging, new ResourceCustody.Player(UUID.fromString("00000000-0000-0000-0000-000000000264")),
                        Map.of(lot, rules.reserveItems()), Map.of()));
        resources = existing.isPresent() ? resources.transfer(staging, account, Map.of(lot, rules.reserveItems()), Map.of())
                : resources.transferToNewAccount(staging, new CustodyAccount(account, new ResourceCustody.Container(container.id()),
                        Map.of(lot, rules.reserveItems()), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        assertFalse(ForestryStockDemand.requested(state, home, kind, Optional.empty()));
        resources = resources.destroy(account, Map.of(lot, rules.reserveItems()-rules.resumeBelowItems()), Map.of());
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        assertFalse(ForestryStockDemand.requested(state, home, kind, Optional.empty()), "small withdrawals must not restart harvesting");
        resources = resources.destroy(account, Map.of(lot, 1), Map.of());
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        assertTrue(ForestryStockDemand.requested(state, home, kind, Optional.empty()));
    }
    @Test void demandDrivenWoodKeepsRecipesButDoesNotCreateAnUnrequestedStockpile() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:demand-driven-wood"), 126,
                FrontierRulesets.installed("frontier-v3-wood-demand-graybox-r30"));
        var state = FrontierWorldState.initial(bootstrap); var home = new SubjectId("settlement:7");
        assertEquals(0, bootstrap.ruleset().forestry().reserveItems());
        assertEquals(0, bootstrap.ruleset().forestry().resumeBelowItems());
        assertEquals(0, ForestryStockDemand.target(state, home, "minecraft:oak_log"));
        assertFalse(ForestryStockDemand.requested(state, home, "minecraft:oak_log", Optional.empty()));
        assertEquals(2, bootstrap.ruleset().production().stockPolicies().size(), "recipe authority and capacity must remain installed");
        assertTrue(bootstrap.ruleset().production().stockPolicies().stream().allMatch(policy -> policy.outputReserve() == 0));
        var facts = new AttendedStockReserveSupply().read(state, home);
        assertEquals(2, facts.flows().size(), "downstream demand still expands into real raw material");
        assertTrue(facts.needs().values().stream().allMatch(need -> need.immediate() == 0
                && need.consumption().equals(io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO)));
        assertTrue(AttendedStockProduction.ready(state, home, 0).isEmpty());
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void axeUsesExistingIndividualManufactureRepairAndExplicitChopCapability() {
        var rules = BOOTSTRAP.ruleset(); var axe = rules.tools().require("minecraft:iron_axe");
        assertTrue(axe.supports(new ToolRequirement(ToolAbilities.CHOP, 1, 1)));
        assertFalse(rules.tools().require("minecraft:iron_pickaxe").supports(new ToolRequirement(ToolAbilities.CHOP, 1, 1)));
        var recipes = rules.production().recipes().stream().filter(recipe -> recipe.product().itemKind().equals(axe.itemKind())).toList();
        assertEquals(2, recipes.size());
        assertTrue(recipes.stream().allMatch(recipe -> recipe.singleIngredient().acceptedItems().equals(Set.of("minecraft:iron_ingot"))));
        assertEquals(ForestryRules.disabled(), FrontierRulesets.installed("frontier-v3-quarry-graybox-r27").forestry());
    }
    @Test void regrowthNeedsANewSourceAndCannotOverwriteAnUnsettledPriorGeneration() {
        var initial = FrontierWorldState.initial(BOOTSTRAP); var old = firstTree();
        var successor = new TreeDescriptor(new TreeId(UUID.fromString("137514d3-880a-477b-9651-182db2e97d5d")), 1,
                "minecraft:tree_feature", old.species(), old.origin(), old.logs());
        var observation = new ForestObservation.Generated(BOOTSTRAP.ruleset().contentSha256(), List.of(successor));
        assertThrows(IllegalArgumentException.class, () -> ForestObservation.apply(initial, observation, 1));
        var retired = ForestTree.initial(old);
        for (int log = 0; log < old.logs().size(); log++) retired = retired.external(log);
        var forest = initial.forest().admit(old); forest = forest.replace(forest.require(TreeReference.declaredBy(old)), retired);
        var withdrawn = initial.withChanges(FrontierWorldStateUpdate.begin().forest(forest));
        var regrown = ForestObservation.apply(withdrawn, observation, 2);
        assertSame(withdrawn.inventory(), regrown.inventory(), "growth registers a source, not harvested resources");
        assertEquals(0, regrown.forest().require(TreeReference.declaredBy(old)).remaining());
        assertEquals(successor.logs().size(), regrown.forest().require(TreeReference.declaredBy(successor)).remaining());
        assertEquals(TreeReference.declaredBy(successor), ForestKnowledge.at(regrown, successor.origin()).orElseThrow().tree());
        assertEquals(regrown, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(regrown)));
    }
    private static TreeDescriptor firstTree() {
        var plan = GrayboxForestPlan.compile(BOOTSTRAP); var patch = BOOTSTRAP.ruleset().forestry().patches().getFirst();
        var home = BOOTSTRAP.settlements().stream().filter(s -> s.id().equals(patch.knownBy())).findFirst().orElseThrow();
        for (int x = (home.anchor().x() - patch.outerRadius()) >> 4; x <= (home.anchor().x() + patch.outerRadius()) >> 4; x++)
            for (int z = (home.anchor().z() - patch.outerRadius()) >> 4; z <= (home.anchor().z() + patch.outerRadius()) >> 4; z++) {
                var trees = plan.touching(new ForestRegion(x, z)); if (!trees.isEmpty()) return trees.getFirst();
            }
        throw new AssertionError("declared forest is empty");
    }
}

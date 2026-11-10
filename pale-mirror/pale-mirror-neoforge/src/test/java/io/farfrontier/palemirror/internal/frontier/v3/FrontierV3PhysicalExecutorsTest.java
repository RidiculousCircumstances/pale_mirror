package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.CustodyAccount;
import io.farfrontier.palemirror.frontier.v3.model.FungibleResourceLedger;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyLease;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalCustodyLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalReplicaRecord;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackAddress;
import io.farfrontier.palemirror.frontier.v3.model.PhysicalStackBinding;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import io.farfrontier.palemirror.frontier.v3.model.ResourceLot;
import io.farfrontier.palemirror.frontier.v3.model.ReferenceContainerCustody;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3PhysicalExecutorsTest {
    @Test void independentlyServicedDefinitionsRejectUndeclaredServiceAndCrossLaneDependencies() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var stage = FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION;
        var admission = FrontierV3PhysicalExecutorRegistry.Admission.REQUIRED;
        FrontierV3PhysicalExecutorRegistry.Tick effect = (world, runtime) -> calls.incrementAndGet();
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class, () ->
                new FrontierV3PhysicalExecutorRegistry.Definition("unknown", stage, java.util.Set.of(), java.util.Set.of("unknown"), 1, null, admission, effect));
        var ordinary = new FrontierV3PhysicalExecutorRegistry.Definition("custody", stage, java.util.Set.of(), java.util.Set.of("custody"),
                1, FrontierV3PhysicalService.ORDINARY, admission, effect);
        var response = new FrontierV3PhysicalExecutorRegistry.Definition("contact", stage, java.util.Set.of("custody"), java.util.Set.of("contact"),
                1, FrontierV3PhysicalService.RESPONSIVE, admission, effect);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new FrontierV3PhysicalExecutorRegistry(List.of(ordinary, response)));
        var competing = new FrontierV3PhysicalExecutorRegistry.Definition("competitor", stage, java.util.Set.of(), java.util.Set.of("custody"),
                1, FrontierV3PhysicalService.RESPONSIVE, admission, effect);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new FrontierV3PhysicalExecutorRegistry(List.of(ordinary, competing)));
        org.junit.jupiter.api.Assertions.assertEquals(0, calls.get(), "invalid service composition fails before any native effect");
    }
    @Test void courtesyArbitratesBeforeActorGoalsWithinIndependentResponsiveService() {
        var diagnostics = FrontierV3PhysicalExecutors.registry().diagnostics();
        var ids = diagnostics.stream().map(FrontierV3PhysicalExecutorRegistry.Diagnostic::id).toList();
        assertTrue(ids.indexOf("pedestrian-courtesy") < ids.indexOf("ambient-actors"));
        var sceneStages = diagnostics.stream().filter(value -> value.stage() == FrontierV3PhysicalExecutorRegistry.Stage.SCENE).toList();
        assertTrue(sceneStages.stream().allMatch(value -> ids.indexOf("pedestrian-courtesy") < ids.indexOf(value.id())));
        org.junit.jupiter.api.Assertions.assertEquals(io.farfrontier.palemirror.frontier.v3.model.SceneCauseKind.values().length,
                sceneStages.size(), "every registered family needs its own resumable stage, not a hidden child pass");
        assertFalse(ids.contains("scenes"), "an aggregate turn must not consume an unfinished scene-family suffix");
        assertTrue(diagnostics.stream().filter(value -> value.id().equals("ambient-actors")).findFirst().orElseThrow()
                .dependencies().contains("pedestrian-courtesy"));
        for (String id : List.of("confirmed-native-events", "pedestrian-courtesy", "ambient-actors", "security-perception",
                "evasion-perception", "seat-contact", "resident-routines", "combat-ranged", "combat-melee"))
            org.junit.jupiter.api.Assertions.assertEquals(FrontierV3PhysicalService.RESPONSIVE,
                    diagnostics.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow().service());
        for (var definition : diagnostics) for (var dependency : definition.dependencies())
            org.junit.jupiter.api.Assertions.assertEquals(definition.service(), diagnostics.stream()
                    .filter(value -> value.id().equals(dependency)).findFirst().orElseThrow().service(),
                    "a custody predecessor cannot hide behind another independent service");
    }
    @Test
    void recoveredFungibleDepartureIsObservedBeforeTheGenericContainerAudit() {
        var diagnostics = FrontierV3PhysicalExecutors.registry().diagnostics();
        List<String> ids = diagnostics.stream()
                .map(FrontierV3PhysicalExecutorRegistry.Diagnostic::id).toList();
        int fungible = ids.indexOf("fungible-resource-observation");
        int container = ids.indexOf("container-surfaces");

        assertTrue(fungible >= 0 && container >= 0 && fungible < container,
                "the actual physical composition must recover an ordinary saved HOT split before stale canonical audit can fence it");
        assertTrue(dependsOn(diagnostics, "container-surfaces", "production-transformation")
                        && dependsOn(diagnostics, "container-surfaces", "fungible-resource-observation"),
                "both recovery predecessors must be connected by graph edges, including a declared intermediate removal observer");
    }

    @Test
    void unloadedRestartRetainsOnlyItsCurrentHotFungibleSourceForPhysicalRecovery() {
        SubjectId container = new SubjectId("container:depot");
        SubjectId account = new SubjectId("custody:container-depot");
        SubjectId lot = new SubjectId("lot:wheat");
        PhysicalCustodyLease lease = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(container), container,
                ReferenceContainerCustody.PROVIDER_ID, 7L, 10L, 3L, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        FungibleResourceLedger current = ledger(container, account, lot, 7L);
        FungibleResourceLedger stale = ledger(container, account, lot, 6L);

        Map<SubjectId, Long> noCurrentProcessObservation = Map.of();
        assertTrue(FrontierV3ReferenceContainerCustodyExecutor.retainsUnobservedRestartFungibleHot(noCurrentProcessObservation, current, lease),
                "a restart must preserve the exact saved HOT source until its naturally loaded player/container evidence is observed");
        assertFalse(FrontierV3ReferenceContainerCustodyExecutor.retainsUnobservedRestartFungibleHot(noCurrentProcessObservation, stale, lease),
                "an old physical epoch must not retain authority or bypass ordinary custody fencing");
        assertFalse(FrontierV3ReferenceContainerCustodyExecutor.retainsUnobservedRestartFungibleHot(Map.of(lease.scopeId(), lease.authorityEpoch()), current, lease),
                "ordinary observer loss after a current-process physical observation must checkpoint and release HOT custody");
    }

    @Test
    void unloadedChangedStationCannotRetireOldReplicaBeforeLoadedConfirmation() {
        SubjectId station = new SubjectId("container:bakery-station");
        PhysicalReplicaRecord replica = PhysicalReplicaRecord.expected(station, "container.production-station", 12L,
                "sha256:before", ReferenceContainerCustody.provenance(station))
                .observe(12L, "sha256:before", ReferenceContainerCustody.provenance(station), 12L);
        PhysicalCustodyLease checkpointed = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(station), station,
                ReferenceContainerCustody.PROVIDER_ID, 4L, 12L, replica.replicaRevision(),
                PhysicalCustodyLeaseStatus.CHECKPOINTED, null);
        assertTrue(FrontierV3ReferenceContainerCustodyExecutor.requiresLoadedMutationConfirmation(
                checkpointed, replica, "sha256:after"),
                "a saved bakery effect cannot release the old replica before the changed chest is observed");
        assertFalse(FrontierV3ReferenceContainerCustodyExecutor.requiresLoadedMutationConfirmation(
                checkpointed, replica, "sha256:before"),
                "unchanged unloaded chests keep the ordinary bounded release path");
    }


    private static boolean dependsOn(List<FrontierV3PhysicalExecutorRegistry.Diagnostic> graph, String root, String required) {
        var waiting = new java.util.ArrayDeque<String>(); waiting.add(root);
        var visited = new java.util.HashSet<String>();
        while (!waiting.isEmpty()) {
            var id = waiting.removeFirst();
            if (!visited.add(id)) continue;
            if (id.equals(required)) return true;
            waiting.addAll(graph.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow().dependencies());
        }
        return false;
    }

    private static FungibleResourceLedger ledger(SubjectId container, SubjectId account, SubjectId lot, long epoch) {
        ResourceLot resourceLot = new ResourceLot(lot, new SubjectId("settlement:one"), "minecraft:wheat", 64, "test", List.of());
        CustodyAccount custody = new CustodyAccount(account, new ResourceCustody.Container(container), Map.of(lot, 64), Map.of());
        PhysicalStackBinding binding = new PhysicalStackBinding(new SubjectId("binding:container-depot"), account,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, 0)), epoch, "minecraft:wheat", Map.of(lot, 64), Map.of());
        return new FungibleResourceLedger(Map.of(lot, resourceLot), Map.of(), Map.of(account, custody), Map.of(binding.id(), binding));
    }
}

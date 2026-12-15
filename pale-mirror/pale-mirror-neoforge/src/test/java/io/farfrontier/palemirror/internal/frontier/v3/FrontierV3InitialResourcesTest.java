package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3InitialResourcesTest {
    @Test void wholeImageReloadAndProviderReplacementCannotAuthorizeAnotherCreation() {
        var id = new SubjectId("container:initial-test"); var fingerprint = "a".repeat(64);
        var ledger = FrontierV3InitialSourceLedger.fresh(); var writes = new AtomicInteger();
        assertTrue(ledger.initialize(id, fingerprint, () -> { writes.incrementAndGet(); return true; }));
        var recovered = FrontierV3InitialSourceLedger.load(ledger.save(new CompoundTag(), null), null);
        assertTrue(recovered.initialize(id, fingerprint, () -> { writes.incrementAndGet(); return true; }));
        assertEquals(1, writes.get());
        assertThrows(IllegalArgumentException.class, () -> recovered.initialize(id, "b".repeat(64), () -> { writes.incrementAndGet(); return true; }));
        assertEquals(1, writes.get());
    }
    @Test void aConflictedSourceRemainsRefusedAfterImageReloadInsteadOfRefillingWhenCleared() {
        var id = new SubjectId("container:occupied-test"); var fingerprint = "c".repeat(64);
        var ledger = FrontierV3InitialSourceLedger.fresh();
        assertFalse(ledger.initialize(id, fingerprint, () -> false));
        var recovered = FrontierV3InitialSourceLedger.load(ledger.save(new CompoundTag(), null), null);
        assertFalse(recovered.initialize(id, fingerprint, () -> { fail("a refused source cannot be reinitialized"); return true; }));
    }
    @Test void currentGenesisTransfersAllFiniteStockWithoutMintingOrDroppingLots() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:initial-resource-test"), 139L, FrontierRulesets.installed("frontier-v3-textiles-terrain-r32"));
        var inventory = FrontierWorldState.initial(bootstrap).inventory();
        var initial = FrontierV3InitialResources.from(bootstrap, inventory);
        assertEquals(inventory.items(), initial.equipment().stream().collect(java.util.stream.Collectors.toMap(value -> value.item().id(), value -> value.item())));
        var lots = new HashMap<SubjectId, ResourceLot>(); var accounts = new HashMap<SubjectId, CustodyAccount>();
        initial.stock().forEach(stock -> { stock.resources().lots().forEach((id, lot) -> assertNull(lots.put(id, lot))); stock.resources().accounts().forEach((id, account) -> assertNull(accounts.put(id, account))); });
        assertEquals(inventory.fungibleResources().lots(), lots); assertEquals(inventory.fungibleResources().accounts(), accounts);
        for (var seed : initial.stock()) assertEquals(0, seed.resources().totalQuantity(seed.settlement(), bootstrap.ruleset().clinical().bandage()),
                "the actual genesis adapter must not invent bandages absent from its finite input");
        var fabric = FrontierGrayboxPlan.compileInitialSettlementFabric(bootstrap);
        for (var seed : initial.stock()) for (var source : seed.sources()) source.container().productionStation().ifPresent(station -> {
            var cell = fabric.cells().get(source.surface().position()); assertNotNull(cell, "a declared production inventory needs an initial physical source");
            assertEquals(station.facilityId(), cell.ownerId()); assertEquals(GrayboxSemanticPart.INSTALLED_EQUIPMENT, cell.semanticPart());
            assertEquals(station.equipmentType().value(), ((StructureMaterial.Authored) cell.material()).block().kind());
        });
    }
}

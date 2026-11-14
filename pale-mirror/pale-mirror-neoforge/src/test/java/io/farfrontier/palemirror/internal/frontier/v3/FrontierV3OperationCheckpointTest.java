package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OperationCheckpointTest {
    @BeforeAll static void version() { net.minecraft.SharedConstants.tryDetectVersion(); }
    @TempDir Path directory;
    private static final WorldId WORLD = new WorldId("frontier:checkpoint-test");
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");
    private static final FrontierV3OperationReceipt.Participant BODY = new FrontierV3OperationReceipt.Participant(
            FrontierV3OperationReceipt.Medium.ENTITIES,"d0da2312-c112-4b2e-9a9e-f12dc413a800",7);
    private static FrontierV3OperationReceipt.Declaration declaration(String name,boolean checkpoint) {
        return new FrontierV3OperationReceipt.Declaration(checkpoint ? FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER
                : FrontierV3OperationReceipt.Protocol.MEAL_TAKE,new SubjectId("owner:exact"),name,"exact-"+name,Set.of(BODY));
    }
    private FrontierV3OperationLedger fresh(Path path) throws Exception {
        var ledger=FrontierV3OperationLedger.inMemory();
        ledger.attachJournal(path,WORLD,DIMENSION,ledger.openJournal(path)); ledger.finish(); return ledger;
    }
    private FrontierV3OperationLedger reopen(Path path) throws Exception {
        var ledger=FrontierV3JournaledSavedData.readFile(path,WORLD.value(),DIMENSION.toString(),
                FrontierV3OperationLedger::inMemory,FrontierV3OperationLedger::load,null);
        ledger.attachJournal(path,WORLD,DIMENSION,ledger.openJournal(path)); return ledger;
    }
    @Test void effectAwaitingItsOwnerSurvivesJointPointWithoutIndividualWritesOrReplay() throws Exception {
        var path=directory.resolve("operations.dat"); var ledger=fresh(path);
        var operation=ledger.prepare(declaration("issue",true));
        assertTrue(ledger.beginCheckpointAttempt(operation.ticket()));
        ledger.applied(operation.nativeReceipt(BODY)); ledger.finishAttempt(operation.ticket());
        assertFalse(ledger.isDirty(),"the native outcome must not request a physical journal write");
        ledger.persistAsync().join();
        var disk=ledger.openJournal(path);
        assertEquals(Set.of("$meta"),disk.image().keySet(),"neither preparation nor outcome belongs in the old journal");
        assertThrows(IllegalStateException.class,()->ledger.writeStoppedCheckpoint(path,null));
        ledger.beforeShutdown(); ledger.finish(); ledger.writeStoppedCheckpoint(path,null);
        var recovered=reopen(path);
        assertTrue(recovered.nativeOutcomeAvailable(operation.ticket()));
        assertFalse(recovered.beginCheckpointAttempt(operation.ticket()),"result delivery cannot grant another item movement");
        assertEquals(operation.declaration().participants(),recovered.require(operation.ticket()).applied());
        assertTrue(recovered.require(operation.ticket()).saved().isEmpty(),"joint recovery needs no independent body save proof");
        recovered.closeOwner(operation.ticket()); recovered.forgetCheckpoint(operation.ticket());
        recovered.beforeShutdown(); recovered.finish(); recovered.writeStoppedCheckpoint(path,null);
        var again=reopen(path);
        assertTrue(again.find(operation.ticket()).isEmpty(),"accepted outcomes do not accumulate forever");
        assertTrue(again.prepare(declaration("return",true)).sequence()>operation.sequence());
    }
    @Test void legacyWritesDoNotSerializeCheckpointRowsAndUnusedWorkCanResumeOnce() throws Exception {
        var path=directory.resolve("mixed.dat"); var ledger=fresh(path);
        var unused=ledger.prepare(declaration("not-yet-executed",true));
        var legacy=ledger.prepare(declaration("legacy-meal",false)); ledger.finish();
        var rows=ledger.openJournal(path).image();
        assertTrue(rows.keySet().stream().anyMatch(key->key.contains(legacy.ticket().toString())));
        assertFalse(rows.keySet().stream().anyMatch(key->key.contains(unused.ticket().toString())));
        ledger.beforeShutdown(); ledger.finish(); ledger.writeStoppedCheckpoint(path,null);
        var recovered=reopen(path);
        assertTrue(recovered.beginCheckpointAttempt(unused.ticket()));
        assertFalse(recovered.beginCheckpointAttempt(unused.ticket()));
        recovered.applied(unused.nativeReceipt(BODY)); recovered.finishAttempt(unused.ticket());
        assertFalse(recovered.nativeOutcomeAvailable(legacy.ticket()),"the unconverted protocol retains its old contract");
    }
    @Test void lostOrPartialEffectCannotBecomeAnUnusedContinuationAtTheNextPoint() throws Exception {
        var path=directory.resolve("unknown.dat"); var ledger=fresh(path);
        var unknown=ledger.prepare(declaration("unknown",true));
        assertTrue(ledger.beginCheckpointAttempt(unknown.ticket())); ledger.finishAttempt(unknown.ticket());
        assertThrows(IllegalStateException.class,ledger::beforeShutdown);
        assertThrows(IllegalStateException.class,()->ledger.writeStoppedCheckpoint(path,null));
    }
    @Test void completedStrikeRetainsItsExactImpactAndTimeUntilOwnerAcceptance() throws Exception {
        var path=directory.resolve("strike.dat");var ledger=fresh(path);
        var declaration=new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_MELEE_ATTACK,
                new SubjectId("owner:guard"),"strike-1","captured-strike",Set.of(BODY));
        var operation=ledger.prepare(declaration);
        var outcome=new FrontierV3OperationLedger.CheckpointResult(1,417);
        assertThrows(IllegalArgumentException.class,()->ledger.retainCheckpointResult(operation.ticket(),outcome));
        assertTrue(ledger.beginCheckpointAttempt(operation.ticket()));
        ledger.applied(operation.nativeReceipt(BODY));ledger.finishAttempt(operation.ticket());
        assertThrows(IllegalStateException.class,ledger::beforeShutdown,"an applied strike alone does not distinguish hit from miss");
        ledger.retainCheckpointResult(operation.ticket(),outcome);
        assertFalse(ledger.isDirty(),"the hit result must not force a per-strike physical write");
        ledger.beforeShutdown();ledger.finish();ledger.writeStoppedCheckpoint(path,null);
        var recovered=reopen(path);
        assertEquals(Optional.of(outcome),recovered.checkpointResult(operation.ticket()));
        assertFalse(recovered.beginCheckpointAttempt(operation.ticket()),"lost reply cannot permit another hit");
        recovered.retainCheckpointResult(operation.ticket(),outcome);
        assertThrows(IllegalStateException.class,()->recovered.retainCheckpointResult(operation.ticket(),
                new FrontierV3OperationLedger.CheckpointResult(2,418)),"a retry must retain both the original impact and its time");
        recovered.closeOwner(operation.ticket());recovered.forgetCheckpoint(operation.ticket());
        recovered.beforeShutdown();recovered.finish();recovered.writeStoppedCheckpoint(path,null);
        assertTrue(reopen(path).find(operation.ticket()).isEmpty(),"accepted results must be discarded with their operation");
    }
}

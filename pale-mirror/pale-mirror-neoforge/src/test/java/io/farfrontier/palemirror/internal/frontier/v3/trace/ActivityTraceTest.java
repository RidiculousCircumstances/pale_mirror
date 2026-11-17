package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ActivityTraceTest {
    private static final ActivityTrace.Scope SCOPE = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:activity"), new SubjectId("settlement:1"));
    private static ActorExecutionId execution(ActorActivityKind kind, int id) {
        return new ActorExecutionId(new SubjectId("resident:"+id),kind,new SubjectId("activity:"+id),1);
    }
    private static ActivityTrace.Session start(Path file) throws java.io.IOException {
        return ActivityTrace.start(SCOPE,file,Duration.ofMinutes(1),1024*1024,Map.of("fixture",true));
    }
    @Test void commandConsumesNamespacedHomeBeforeOptionalRetentionArguments() throws Exception {
        var root=io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ActivityTrace.branch().build();
        var argument=(com.mojang.brigadier.tree.ArgumentCommandNode<?,?>)root.getChild("start").getChild("settlement");
        var reader=new com.mojang.brigadier.StringReader("settlement:1 120 64");
        assertEquals("settlement:1",argument.getType().parse(reader).toString());
        reader.skipWhitespace();
        assertEquals("120 64",reader.getRemaining());
        assertNotNull(argument.getCommand());
        assertNotNull(argument.getChild("minutes").getCommand());
        assertNotNull(argument.getChild("minutes").getChild("mib").getCommand());
    }
    @Test void concurrentOwnersAreFilteredByIncarnationAndHomeAndFinishKeepsTheirEffects(@TempDir Path dir) throws Exception {
        var file=dir.resolve("concurrent.jfr");
        try(var trace=start(file);var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var wrong=new ActivityTrace.Scope(UUID.randomUUID(),SCOPE.world(),SCOPE.settlement());
            var otherHome=new ActivityTrace.Scope(SCOPE.incarnation(),SCOPE.world(),new SubjectId("settlement:2"));
            ActivityTrace.record(wrong,null,"wrong",ActivityTrace.Kind.EVENT,"APPLIED","","wrong",0,0,"",Map.of());
            ActivityTrace.record(otherHome,null,"wrong",ActivityTrace.Kind.EVENT,"APPLIED","","wrong",0,0,"",Map.of());
            var a=pool.submit(()->emit(execution(ActorActivityKind.FIELD_HARVEST,1)));
            var b=pool.submit(()->emit(execution(ActorActivityKind.FORESTRY,2)));
            a.get(5,TimeUnit.SECONDS);b.get(5,TimeUnit.SECONDS);
            trace.finish();trace.finish();assertEquals(true,trace.status().get("closed"));
        }
        var report=ActivityTraceReport.write(file);
        assertTrue(report.get("completeCapture").getAsBoolean());
        assertEquals(500,report.getAsJsonObject("confirmedEvents").get("work:APPLIED:").getAsInt());
        assertEquals(502,report.get("events").getAsInt());
        assertTrue(RecordingFile.readAllEvents(file).stream().noneMatch(e->e.getEventType().getName().equals("pale_mirror.ResidentActivity") && e.getString("component").equals("wrong")));
    }
    private static void emit(ActorExecutionId execution) {
        for(int i=0;i<250;i++)ActivityTrace.record(SCOPE,execution,"work",ActivityTrace.Kind.EVENT,"APPLIED","","effect:"+i,i,i,"COLD",Map.of());
    }
    @Test void liveWindowAndRepeatedOrConflictingReceiptsCannotPretendToBeCompleteWork(@TempDir Path dir) throws Exception {
        var file=dir.resolve("effects.jfr");var execution=execution(ActorActivityKind.FIELD_HARVEST,1);
        try(var trace=start(file)) {
            ActivityTrace.record(SCOPE,execution,"job",ActivityTrace.Kind.STATE,"WORK","","job",0,1,"",Map.of());
            ActivityTrace.record(SCOPE,execution,"job",ActivityTrace.Kind.STATE,"WORK","","job",1,1,"",Map.of());
            var snapshot=ActivityTraceReport.write(trace.dump(dir.resolve("live.jfr")));
            assertFalse(snapshot.get("containsEnd").getAsBoolean());assertFalse(snapshot.get("completeCapture").getAsBoolean());
            assertEquals(0,snapshot.getAsJsonObject("confirmedEvents").size());
            for(int quantity:List.of(3,3,4))ActivityTrace.record(SCOPE,execution,"transfer",ActivityTrace.Kind.EVENT,"OWNER_CLOSED","APPLIED","operation:1",2,2,"COLD",
                    Map.of("direction","PLACE","item","minecraft:wheat","quantity",quantity));
        }
        var report=ActivityTraceReport.write(file);
        assertEquals(3,report.getAsJsonObject("confirmedPlacedItems").get("minecraft:wheat").getAsInt());
        assertEquals(2,report.get("duplicateEffects").getAsInt());assertEquals(1,report.get("conflictingEffects").getAsInt());
        assertFalse(report.get("completeCapture").getAsBoolean());
    }
    @Test void separateBurnsAtOneStationStayDistinctWhileRedeliveryOfOneBurnIsStillDetected(@TempDir Path dir) throws Exception {
        var stock = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SCOPE.settlement());
        var spec = new ProductionStationSpec(new SubjectId("station:oven"), new SubjectId("facility:oven"), new SubjectId("container:oven"), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("oven"), SurfaceAnchor.at(0, 64, 0), SurfaceAnchor.at(0, 64, 1), FacilityFacing.NORTH, 0, 1, 2);
        var producer = new CanonicalOwnerId(SCOPE.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, spec.id());
        var source = ResourceStockSource.fresh(stock, spec.containerId());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), spec.custody(ActorContainerItemOrder.StationPort.FUEL),
                Map.of(new SubjectId("lot:coal"), 2), Map.of());
        var first = new StationStockUse.Fuel(producer, spec, fuel, new ProductionStationFuelBurn(spec.id(), spec.containerId(), fuel.id(), 1, 0,
                "minecraft:coal", Map.of(new SubjectId("lot:coal"), 1), 1600, List.of(), 0));
        var second = new StationStockUse.Fuel(producer, spec, fuel, new ProductionStationFuelBurn(spec.id(), spec.containerId(), fuel.id(), 2, 0,
                "minecraft:coal", Map.of(new SubjectId("lot:coal"), 1), 1600, List.of(), 1600));
        var file = dir.resolve("station.jfr");
        try (var trace = start(file)) {
            for (var use : List.of(first, second, first)) {
                var request = new StationStockCold(stock, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_STATION_USE, use.burn().machineRevision()), use, source);
                ActivityTraceOwners.stock(SCOPE, request, use.burn().machineRevision());
            }
        }
        var report = ActivityTraceReport.write(file);
        assertEquals(2, report.getAsJsonObject("confirmedEvents").get("resource:STATION_FUEL:APPLIED").getAsInt());
        assertEquals(1, report.get("duplicateEffects").getAsInt()); assertEquals(0, report.get("conflictingEffects").getAsInt());
    }
    @Test void diagnosticLossAndDamagedFilesAreVisibleInsteadOfAHealthySummary(@TempDir Path dir) throws Exception {
        var file=dir.resolve("loss.jfr");
        try(var trace=start(file)) {
            ActivityTrace.record(SCOPE,null,"job",ActivityTrace.Kind.STATE,"WORK","","",0,0,"",Map.of("tooLarge","x".repeat(5000)));
            ActivityTrace.record(SCOPE,null,"capture",ActivityTrace.Kind.CAPTURE,"SAMPLE_FAILED","test","",0,0,"",Map.of());
        }
        var report=ActivityTraceReport.write(file);
        assertEquals(2,report.get("producerErrors").getAsInt());assertFalse(report.get("completeCapture").getAsBoolean());
        var damaged=dir.resolve("damaged.jfr");var bytes=Files.readAllBytes(file);Files.write(damaged,Arrays.copyOf(bytes,50));
        assertThrows(java.io.IOException.class,()->ActivityTraceReport.write(damaged));
        assertFalse(Files.exists(Path.of(damaged+".summary.json")));
    }
}

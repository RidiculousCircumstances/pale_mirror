package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CpuServiceSchedulerTest {
    @Test void completedTransientOwnersReleaseCapacityWithoutLosingMeasuredCpu() {
        var scheduler=new CpuServiceScheduler<String>(1,1);
        long total=0;
        for(int i=0;i<20;i++) {
            var owner="column-"+i;
            var lease=scheduler.select(List.of(request(owner,CpuServiceScheduler.Service.BACKGROUND))).orElseThrow();
            assertThrows(IllegalStateException.class,()->scheduler.retire(owner));
            assertEquals(1,scheduler.snapshot().retainedAccounts());
            scheduler.complete(lease,100+i);total+=100+i;
            scheduler.retire(owner);
            assertEquals(0,scheduler.snapshot().retainedAccounts());
        }
        assertEquals(total,scheduler.snapshot().cpuNanos());
        assertEquals(total,scheduler.snapshot().cpuByService().get(CpuServiceScheduler.Service.BACKGROUND));
        assertEquals(20,scheduler.snapshot().slices());
    }
    private static CpuServiceScheduler.Request<String> request(String owner,CpuServiceScheduler.Service service) {
        return new CpuServiceScheduler.Request<>(owner,service,1);
    }
    @Test void unequalMessageCostIsBalancedByCpuRatherThanMessageCount() {
        var scheduler=new CpuServiceScheduler<String>(8,100);
        var cheap=request("cheap",CpuServiceScheduler.Service.ORDINARY);
        var expensive=request("expensive",CpuServiceScheduler.Service.ORDINARY);
        long cheapCpu=0,expensiveCpu=0;int cheapMessages=0,expensiveMessages=0;
        for(int i=0;i<4000;i++) {
            var lease=scheduler.select(List.of(cheap,expensive)).orElseThrow();
            long cost=lease.request().equals(cheap)?50_000:900_000;
            if(lease.request().equals(cheap)){cheapCpu+=cost;cheapMessages++;}else{expensiveCpu+=cost;expensiveMessages++;}
            scheduler.complete(lease,cost);
        }
        assertTrue(Math.abs(cheapCpu-expensiveCpu)<=1_800_000,"owners receive approximately equal CPU despite 18x different message cost");
        assertTrue(cheapMessages>10*expensiveMessages);
        assertEquals(cheapCpu+expensiveCpu,scheduler.snapshot().cpuNanos());
    }
    @Test void sustainedCombatLeavesGuaranteedOrdinaryAndBackgroundService() {
        var scheduler=new CpuServiceScheduler<String>(8,100);
        var ready=Arrays.stream(CpuServiceScheduler.Service.values()).map(service->request(service.name(),service)).toList();
        var cpu=new EnumMap<CpuServiceScheduler.Service,Long>(CpuServiceScheduler.Service.class);
        var last=new EnumMap<CpuServiceScheduler.Service,Integer>(CpuServiceScheduler.Service.class);
        int longestGap=0;
        for(int i=0;i<12000;i++) {
            var lease=scheduler.select(ready).orElseThrow();var service=lease.request().service();
            long cost=switch(service){case COMBAT->200_000;case ORDINARY->1_200_000;case BACKGROUND->1_500_000;};
            cpu.merge(service,cost,Long::sum);
            longestGap=Math.max(longestGap,i-last.getOrDefault(service,0));last.put(service,i);
            scheduler.complete(lease,cost);
        }
        long total=cpu.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(8.0/12,cpu.get(CpuServiceScheduler.Service.COMBAT)/(double)total,.02);
        assertEquals(3.0/12,cpu.get(CpuServiceScheduler.Service.ORDINARY)/(double)total,.02);
        assertEquals(1.0/12,cpu.get(CpuServiceScheduler.Service.BACKGROUND)/(double)total,.02);
        assertTrue(longestGap<200,"continuous urgent traffic cannot indefinitely postpone another class");
    }
    @Test void ownerWeightsDivideCpuInsideAClassIndependentlyOfMessageCosts() {
        var scheduler=new CpuServiceScheduler<String>(8,100);
        var a=new CpuServiceScheduler.Request<>("a",CpuServiceScheduler.Service.ORDINARY,4);
        var b=new CpuServiceScheduler.Request<>("b",CpuServiceScheduler.Service.ORDINARY,1);
        long aCpu=0,bCpu=0;
        for(int i=0;i<4000;i++) {
            var lease=scheduler.select(List.of(a,b)).orElseThrow();
            long cost=lease.request().equals(a)?400_000:700_000;
            if(lease.request().equals(a))aCpu+=cost;else bCpu+=cost;
            scheduler.complete(lease,cost);
        }
        assertEquals(4.0,aCpu/(double)bCpu,.05);
    }
    @Test void sleepingAndRecreatingAnOperationCannotEraseItsOwnersServiceDebt() {
        var scheduler=new CpuServiceScheduler<String>(8,100);
        var a=request("a",CpuServiceScheduler.Service.ORDINARY);var b=request("b",CpuServiceScheduler.Service.ORDINARY);
        var first=scheduler.select(List.of(a,b)).orElseThrow();assertEquals(a,first.request());scheduler.complete(first,2_000_000);
        for(int i=0;i<10;i++)scheduler.complete(scheduler.select(List.of(b)).orElseThrow(),50_000);
        var woken=scheduler.select(List.of(request("a",CpuServiceScheduler.Service.ORDINARY),b)).orElseThrow();
        assertEquals(b,woken.request(),"new operation and external wake use the same owner CPU account");scheduler.complete(woken,50_000);
        assertEquals(2,scheduler.snapshot().retainedAccounts());
    }
    @Test void parallelLeasesReserveServiceAndReconcileCancellationWithoutCpuCharges() {
        var scheduler=new CpuServiceScheduler<String>(2,2);
        var a=request("a",CpuServiceScheduler.Service.ORDINARY);var b=request("b",CpuServiceScheduler.Service.ORDINARY);
        var first=scheduler.select(List.of(a,b)).orElseThrow();var second=scheduler.select(List.of(a,b)).orElseThrow();
        assertNotEquals(first.request(),second.request(),"another worker sees already reserved service");
        assertTrue(scheduler.select(List.of(a)).isEmpty());
        scheduler.complete(first,0);scheduler.complete(second,0);
        assertEquals(0,scheduler.snapshot().outstandingLeases());assertEquals(0,scheduler.snapshot().cpuNanos());
        assertThrows(IllegalArgumentException.class,()->scheduler.complete(first,1));
    }
    @Test void serviceBorrowedWithoutCompetitionDoesNotPenalizeAnOwnerAgainstFutureArrivals() {
        var scheduler=new CpuServiceScheduler<String>(2,10);
        var established=request("established",CpuServiceScheduler.Service.COMBAT);
        var initial=scheduler.select(List.of(established)).orElseThrow();
        assertTrue(scheduler.select(List.of()).isEmpty(),"executor may find no ready heads while its sole owner runs");
        scheduler.complete(initial,40_000_000);
        var newcomer=request("newcomer",CpuServiceScheduler.Service.COMBAT);
        var next=scheduler.select(List.of(newcomer,established)).orElseThrow();
        assertEquals(newcomer,next.request());scheduler.complete(next,100_000);
        var following=scheduler.select(List.of(newcomer,established)).orElseThrow();
        assertEquals(established,following.request(),"past sole-owner work creates no debt to the new owner");
        scheduler.complete(following,100_000);
    }
    @Test void queuedSiblingKeepsItsEntitlementWhenOnlyAnotherOwnerCanRun() {
        var scheduler=new CpuServiceScheduler<String>(4,8);
        var ordinary=request("serialized",CpuServiceScheduler.Service.ORDINARY);
        var background=request("serialized",CpuServiceScheduler.Service.BACKGROUND);
        var other=request("other",CpuServiceScheduler.Service.ORDINARY);
        var first=scheduler.select(List.of(ordinary,background),List.of(ordinary,background)).orElseThrow();
        assertEquals(ordinary,first.request());
        var second=scheduler.select(List.of(other),List.of(background,other)).orElseThrow();
        // Both runnable threads are busy, but the sibling remains queued. A
        // temporary exclusion must not convert it into a newly awakened sleeper.
        scheduler.complete(first,1_000_000);
        var resumed=scheduler.select(List.of(ordinary,background),List.of(ordinary,background)).orElseThrow();
        assertEquals(background,resumed.request());
        scheduler.complete(resumed,10_000);scheduler.complete(second,50_000);
        assertEquals(0,scheduler.snapshot().outstandingLeases());
    }
    @Test void resourceLedgersRejectForeignReturnsAndCapacityChecksDoNotPartiallyAdmit() {
        var worker=new CpuServiceScheduler<String>(1,1);var writer=new CpuServiceScheduler<String>(1,1);
        var request=request("a",CpuServiceScheduler.Service.COMBAT);
        assertThrows(IllegalArgumentException.class,()->worker.select(List.of(request,request)));
        assertEquals(0,worker.snapshot().retainedAccounts());
        var workerLease=worker.select(List.of(request)).orElseThrow();var writerLease=writer.select(List.of(request)).orElseThrow();
        assertThrows(IllegalArgumentException.class,()->writer.complete(workerLease,10));
        worker.complete(workerLease,10);writer.complete(writerLease,20);
        assertThrows(IllegalStateException.class,()->worker.select(List.of(request("b",CpuServiceScheduler.Service.COMBAT))));
        assertEquals(1,worker.snapshot().retainedAccounts());assertEquals(10,worker.snapshot().cpuNanos());assertEquals(20,writer.snapshot().cpuNanos());
    }
}

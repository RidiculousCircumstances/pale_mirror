package io.farfrontier.palemirror.frontier.v3.worldgen;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.worldgen.NaturalTerrainSearch.*;

class NaturalTerrainSearchTest {
    private static Source source(java.util.function.BiFunction<Integer,Integer,Biome> biome,
                                 java.util.function.IntBinaryOperator height) {
        return new Source() {
            public Biome biome(int x, int z) { return biome.apply(x,z); }
            public int firstAir(int x, int z) { return height.applyAsInt(x,z); }
            public int seaLevel() { return 63; }
        };
    }
    private static final Biome LAND = new Biome("test:plain", false, true);
    private static Policy policy(int heightBudget) { return new Policy(512,128,32,16,12,4,2,60,20,4096,heightBudget,4,128); }
    @Test void broaderDefaultCoverageStillFitsTheSameFiniteProbeBudgets() {
        var policy=Policy.initialSlice();
        long side=2L*(policy.patchRadius()/policy.patchStep())+1;
        assertTrue(policy.heightCandidates()*9L+policy.refinedCandidates()*side*side<=policy.heightBudget());
        assertTrue(policy.heightCandidates()<=128);assertEquals(60,policy.minimumConnectedPercent());
    }
    @Test void dryAgriculturalButFragmentedTerrainIsNotASuitableTownCandidate() {
        var source=new Source() {
            public Biome biome(int x,int z){return new Biome("test:plain",false,true);}
            public int firstAir(int x,int z){return 64+8*Math.floorMod(Math.floorDiv(x,16)+Math.floorDiv(z,16),2);}
            public int seaLevel(){return 63;}
        };
        var loose=policy(4096);
        var strict=new Policy(loose.radius(),loose.coarseStep(),loose.patchRadius(),loose.patchStep(),loose.heightCandidates(),
                loose.refinedCandidates(),loose.maximumStepRise(),loose.minimumDryPercent(),loose.minimumAgriculturalPercent(),
                loose.biomeBudget(),loose.heightBudget(),loose.results(),loose.separation(),90);
        assertFalse(NaturalTerrainSearch.search(new Point(0,0),loose,source,()->false).candidates().isEmpty());
        var result=NaturalTerrainSearch.search(new Point(0,0),strict,source,()->false);
        assertEquals(Completion.COMPLETE,result.completion());assertTrue(result.candidates().isEmpty());
        assertFalse(result.assessments().isEmpty());
        assertTrue(result.assessments().stream().allMatch(a->a.rejections().contains(Rejection.FRAGMENTED_GENTLE_LAND)));
        assertTrue(result.heightProbes()<=strict.heightBudget());
    }
    @Test void repeatableBoundedSearchCoversTheWindowWithoutChunkAccess() {
        var count = new AtomicInteger();
        var terrain = source((x,z) -> LAND, (x,z) -> { count.incrementAndGet(); return 64; });
        var a = search(new Point(0,0),policy(1000),terrain,()->false);
        assertEquals(a.heightProbes(),count.get()); assertEquals(Completion.COMPLETE,a.completion());
        assertEquals(a,search(new Point(0,0),policy(1000),terrain,()->false));
        assertEquals(4,a.candidates().size());
        assertTrue(a.candidates().stream().anyMatch(c -> Math.abs(c.center().x()) >= 384));
        assertTrue(a.candidates().stream().allMatch(c -> c.connectedPercent()==100));
        assertTrue(a.heightProbes() <= 1000); assertTrue(a.biomeProbes() <= 4096);
    }
    @Test void biomeRejectionAvoidsEveryExpensiveColumnProbe() {
        var water = source((x,z)->new Biome("test:ocean",true,false),(x,z)->{throw new AssertionError("must not probe");});
        var r=search(new Point(0,0),policy(1000),water,()->false);
        assertTrue(r.candidates().isEmpty()); assertEquals(0,r.heightProbes()); assertEquals(81,r.biomeProbes());
    }
    @Test void adjoiningDryForestDoesNotFragmentOtherwiseConnectedAgriculturalTerrain() {
        var mixed=source((x,z)->Math.floorMod(Math.floorDiv(x,16),2)==0?LAND:new Biome("test:forest",false,false),(x,z)->64);
        var loose=policy(1000);
        var strict=new Policy(loose.radius(),loose.coarseStep(),loose.patchRadius(),loose.patchStep(),loose.heightCandidates(),
                loose.refinedCandidates(),loose.maximumStepRise(),loose.minimumDryPercent(),loose.minimumAgriculturalPercent(),
                loose.biomeBudget(),loose.heightBudget(),loose.results(),loose.separation(),90);
        var result=search(new Point(0,0),strict,mixed,()->false);
        assertEquals(Completion.COMPLETE,result.completion());assertFalse(result.candidates().isEmpty());
        assertTrue(result.candidates().stream().allMatch(c->c.connectedPercent()==100 && c.agriculturalPercent()==60));
    }
    @Test void exhaustingBudgetIsExplicitAndDoesNotPublishAnIncompletePatch() {
        var calls=new AtomicInteger(); var terrain=source((x,z)->LAND,(x,z)->{calls.incrementAndGet();return 64;});
        var r=search(new Point(0,0),policy(3),terrain,()->false);
        assertEquals(Completion.BUDGET_EXHAUSTED,r.completion()); assertEquals(3,calls.get()); assertTrue(r.candidates().isEmpty());
    }
    @Test void equalBiomePercentageDoesNotJoinCliffSeparatedLand() {
        // Four cliffs split each refined patch into strips although every sample is dry farmland.
        var r=search(new Point(0,0),policy(1000),source((x,z)->LAND,(x,z)->64+Math.floorMod(Math.floorDiv(x,16),2)*10),()->false);
        assertFalse(r.candidates().isEmpty());
        assertTrue(r.candidates().stream().allMatch(c->c.agriculturalPercent()==100 && c.connectedPercent() <= 20));
    }
    @Test void belowSeaLandAndCancelledRequestsDoNotBecomeSites() {
        var terrain=source((x,z)->LAND,(x,z)->40);
        assertTrue(search(new Point(0,0),policy(1000),terrain,()->false).candidates().isEmpty());
        assertThrows(CancellationException.class,()->search(new Point(0,0),policy(1000),terrain,()->true));
    }
    @Test void rejectsUnboundedPoliciesAndCoordinateOverflow() {
        assertThrows(IllegalArgumentException.class,()->new Policy(16384,16,32,16,12,4,2,80,20,4096,1000,4,128));
        assertThrows(ArithmeticException.class,()->search(new Point(Integer.MAX_VALUE,0),policy(1000),source((x,z)->LAND,(x,z)->64),()->false));
    }
}

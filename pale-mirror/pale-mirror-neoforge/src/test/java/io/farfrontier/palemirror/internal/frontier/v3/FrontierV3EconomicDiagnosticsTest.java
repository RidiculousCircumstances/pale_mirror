package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3EconomicDiagnosticsTest {
    @Test void exclusivePhaseCostDoesNotCountNestedMarketTwice() {
        var nanos = new AtomicLong(0);
        var metrics = new FrontierV3PerformanceMetrics(true, nanos::get);
        var home = new SubjectId("settlement:1");
        try (var allocation = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.ALLOCATION, home)) {
            nanos.set(10);
            try (var capture = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.CAPTURE, home)) {
                nanos.set(15);
                try (var market = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.MARKET, home)) {
                    nanos.set(20);
                }
                nanos.set(25);
            }
            nanos.set(40);
        }
        var samples = metrics.snapshot().stages();
        assertEquals(3, samples.size());
        assertEquals(25L, samples.stream().filter(row -> row.kind().endsWith("/allocation")).findFirst().orElseThrow().totalNanos());
        assertEquals(10L, samples.stream().filter(row -> row.kind().endsWith("/capture")).findFirst().orElseThrow().totalNanos());
        assertEquals(5L, samples.stream().filter(row -> row.kind().endsWith("/market")).findFirst().orElseThrow().totalNanos());
        assertEquals(40L, samples.stream().mapToLong(row -> row.totalNanos()).sum());
    }

    @Test void inclusiveServiceCostIncludesNestedPhaseAndKeepsHomeIdentity() {
        var nanos = new AtomicLong(0);
        var metrics = new FrontierV3PerformanceMetrics(true, nanos::get);
        var first = new SubjectId("settlement:1");
        var second = new SubjectId("settlement:2");
        try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.AUDIT, first)) {
            nanos.set(5);
            try (var phase = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.ALLOCATION, first)) {
                nanos.set(30);
            }
            nanos.set(40);
        }
        try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.ORDINARY, second)) {
            nanos.set(43);
        }
        var samples = metrics.snapshot().stages();
        assertEquals(40, samples.stream().filter(row -> row.kind().equals("economy-step/audit") && row.owner().equals(first.value())).findFirst().orElseThrow().totalNanos());
        assertEquals(3, samples.stream().filter(row -> row.kind().equals("economy-step/ordinary") && row.owner().equals(second.value())).findFirst().orElseThrow().totalNanos());
        assertEquals(25, samples.stream().filter(row -> row.kind().equals("economy-exclusive/allocation")).findFirst().orElseThrow().totalNanos());
    }

    @Test void areaCostsAndSharedServiceOverheadBalanceTheSameParentSpan() {
        var nanos = new AtomicLong();
        var metrics = new FrontierV3PerformanceMetrics(true, nanos::get);
        var home = new SubjectId("settlement:1");
        try (var service = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.ORDINARY)) {
            nanos.set(3);
            try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.AUDIT, home)) {
                nanos.set(13);
            }
            nanos.set(15);
            try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.ORDINARY, home)) {
                nanos.set(22);
            }
            nanos.set(25);
        }
        var samples = metrics.snapshot().stages();
        assertEquals(25, samples.stream().filter(row -> row.kind().equals("economy-service/ordinary")).findFirst().orElseThrow().totalNanos());
        assertEquals(8, samples.stream().filter(row -> row.kind().equals("economy-overhead/ordinary")).findFirst().orElseThrow().totalNanos());
        assertEquals(17, samples.stream().filter(row -> row.kind().startsWith("economy-step/")).mapToLong(row -> row.totalNanos()).sum());
    }

    @Test void detailedCurrentCostsDistinguishReadyAndClockWithoutInflatingHostResponse() {
        var nanos = new AtomicLong();
        var metrics = new FrontierV3PerformanceMetrics(true, nanos::get);
        var home = new SubjectId("settlement:1");
        try (var phase = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.READY)) {
            try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.CURRENT, home)) {
                nanos.set(10);
            }
            nanos.set(13);
        }
        try (var phase = metrics.economicService(FrontierV3PerformanceMetrics.EconomicService.CLOCK)) {
            try (var step = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.CURRENT, home)) {
                nanos.set(33);
            }
            nanos.set(35);
        }
        assertTrue(metrics.hostSnapshot().stages().isEmpty());
        var local = metrics.economicServiceSamples(home.value());
        assertEquals(Map.of("economy-step/current_ready", 10L, "economy-step/current", 20L), local.stream()
                .collect(java.util.stream.Collectors.toMap(row -> row.kind(), row -> row.totalNanos())));
        var world = metrics.economicServiceSamples("world");
        assertEquals(Map.of("economy-service/ready", 13L, "economy-overhead/ready", 3L,
                "economy-service/clock", 22L, "economy-overhead/clock", 2L), world.stream()
                .collect(java.util.stream.Collectors.toMap(row -> row.kind(), row -> row.totalNanos())));
        assertEquals(local.size() + world.size(), metrics.economicServiceSamples("all").size());
        assertTrue(FrontierV3DiagnosticView.accepts("economic_service", home.value()));
        assertFalse(FrontierV3DiagnosticView.accepts("economic_service", ""));
    }

    @Test void budgetAndDisabledProfilingAreDiagnosticOnly() {
        var metrics = new FrontierV3PerformanceMetrics(true, () -> 0L);
        metrics.completedNativeBudget(9, 12);
        metrics.completedNativeBudget(9, 5);
        var stats = metrics.economicBudgetDiagnostic();
        assertEquals(2L, stats.get("completedBudgetTicks"));
        assertEquals(1L, stats.get("exceededBudgetTicks"));
        assertEquals(3L, stats.get("exceededBudgetNanos"));
        assertEquals(4L, stats.get("remainingBudgetNanos"));
        var disabled = new FrontierV3PerformanceMetrics(false, () -> fail("disabled clock must not run"));
        try (var ignored = disabled.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.CAPTURE,
                new SubjectId("settlement:1"))) { }
        try (var ignored = disabled.economicStep(FrontierV3PerformanceMetrics.EconomicStep.ORDINARY, new SubjectId("settlement:1"))) { }
        disabled.completedNativeBudget(9, 12);
        assertTrue(disabled.snapshot().stages().isEmpty());
        assertEquals(Map.of("enabled", false), disabled.economicBudgetDiagnostic());
    }

    private record Entry(String home, String key, long signal) { }
    @Test void readyPressureDistinguishesPendingAndServicedKeysByHome() {
        var pressure = new FrontierV3ReadyPressureDiagnostic();
        pressure.taken("a", 10, 20);
        pressure.taken("a", 30, 31);
        var cut = pressure.snapshot(List.of(new Entry("a", "second", 40), new Entry("a", "oldest", 32),
                new Entry("b", "only", 45)), Entry::home, Entry::key, Entry::signal, 50);
        var a = (Map<?, ?>) cut.get("a");
        assertEquals(2, a.get("depth"));
        assertEquals(2L, a.get("taken"));
        assertEquals(10L, a.get("firstSignalNanos"));
        assertEquals(20L, a.get("firstServiceNanos"));
        assertEquals("oldest", a.get("oldestReadyKey"));
        assertEquals(18L, a.get("oldestWaitNanos"));
        var b = (Map<?, ?>) cut.get("b");
        assertEquals(1, b.get("depth"));
        assertEquals(0L, b.get("taken"));
        assertFalse(b.containsKey("firstServiceNanos"));
    }

    @Test void duplicateCurrentSignalDoesNotResetAge() {
        var ready = new FrontierV3ReadyResults<>(java.util.Set.of("a"), java.util.Set.of("a"), ignored -> "home");
        assertTrue(ready.requestCurrent("a"));
        var before = (Map<?, ?>) ready.diagnostic().get("home");
        assertTrue(ready.requestCurrent("a"));
        var after = (Map<?, ?>) ready.diagnostic().get("home");
        assertEquals(1, ready.pending());
        assertEquals(before.get("oldestSignalNanos"), after.get("oldestSignalNanos"));
        var budget = new FrontierV3PhysicalTransitionBudget(1, () -> 0L);
        ready.resume((key, admitted) -> assertEquals("a", key), budget);
        var completed = (Map<?, ?>) ready.diagnostic().get("home");
        assertEquals(0, ready.pending());
        assertEquals(1L, completed.get("taken"));
    }
    @Test void completeTickHistogramRetainsIndependentCumulativeCounts() {
        var metrics = new FrontierV3PerformanceMetrics();
        var host = io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics.Stage.HOST_TICK;
        var before = metrics.completeTickHistogram();
        assertEquals(64, before.length);
        assertEquals(0, java.util.Arrays.stream(before).sum());
        metrics.begin(host, "minecraft-complete-tick", "world").close();
        metrics.begin(host, "minecraft-complete-tick", "world").close();
        var after = metrics.completeTickHistogram();
        assertEquals(2, java.util.Arrays.stream(after).sum());
        java.util.Arrays.fill(after, 0L);
        assertEquals(2, java.util.Arrays.stream(metrics.completeTickHistogram()).sum());
    }
}

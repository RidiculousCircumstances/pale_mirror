package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

class ProtectionObligationsTest {
    @Test @Timeout(15) void independentYieldedCursorsPublishOnlyCompleteImmutableTargets() throws Exception {
        var state = initial("concurrent"); var home = state.bootstrap().settlements().getFirst().id();
        var field = field(state, home); state = authorize(state, field);
        var first = ProtectionObligations.prepare(state, home); var second = ProtectionObligations.prepare(state, home);
        assertThrows(IllegalStateException.class, first::result);
        assertThrows(IllegalStateException.class, second::result);
        var entered = new CountDownLatch(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> finish(first, entered)); var b = workers.submit(() -> finish(second, entered));
            var left = a.get(10, TimeUnit.SECONDS); var right = b.get(10, TimeUnit.SECONDS);
            assertEquals(left.targets(), right.targets());
            assertTrue(left.targets().stream().anyMatch(value -> value.id().equals(field.id()) && value.kind() == ProtectedTarget.Kind.CULTIVATION_SITE));
            assertTrue(left.current(state, home)); assertTrue(right.current(state, home));
            assertThrows(UnsupportedOperationException.class, () -> left.targets().clear());
        }
    }
    private static ProtectionObligations.Read finish(ProtectionObligations.Calculation calculation, CountDownLatch entered) throws Exception {
        assertFalse(calculation.advance(PreparationSliceBudget.bounded(1)));
        assertThrows(IllegalStateException.class, calculation::result);
        entered.countDown(); assertTrue(entered.await(5, TimeUnit.SECONDS));
        try (var grant = PreparationSliceBudget.bind(() -> false)) {
            for (int count = 0; count < 100_000; count++)
                if (calculation.advance(PreparationSliceBudget.bounded(8))) return calculation.result();
        }
        throw new AssertionError("a renewed minimum grant must eventually finish the retained cursor");
    }
    private static ProtectionObligations.Read finishInline(FrontierWorldState state, SubjectId home) {
        var calculation = ProtectionObligations.prepare(state, home);
        assertTrue(calculation.advance(PreparationSliceBudget.inline())); return calculation.result();
    }
    private static FrontierWorldState initial(String name) {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:protection-"+name),126,
                FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")));
    }
    private static ResourceSite field(FrontierWorldState state, SubjectId home) {
        return state.resourceSiteDescriptors().values().stream().filter(value -> value.settlementId().equals(home))
                .sorted(Comparator.comparing(ResourceSite::id)).findFirst().orElseThrow();
    }
    private static FrontierWorldState authorize(FrontierWorldState state, ResourceSite field) {
        var cells = field.layout().cells(); var home = field.settlementId();
        var min = new BlockPosition(cells.stream().mapToInt(value -> value.crop().x()).min().orElseThrow(),
                cells.stream().mapToInt(value -> value.crop().y()).min().orElseThrow(),cells.stream().mapToInt(value -> value.crop().z()).min().orElseThrow());
        var max = new BlockPosition(cells.stream().mapToInt(value -> value.crop().x()).max().orElseThrow(),
                cells.stream().mapToInt(value -> value.crop().y()).max().orElseThrow(),cells.stream().mapToInt(value -> value.crop().z()).max().orElseThrow());
        var id = new SubjectId("protection-area:"+field.id().value().replace(':','-')); var rights = state.siteUses();
        var areas = new HashMap<>(rights.areas()); areas.put(id,new SiteUseState.Area(id, SiteUseState.Kind.CULTIVATION,new BlockVolume(min,max),Set.of(home)));
        var expanded = new SiteUseState(rights.revision()+1,areas,rights.grants(),rights.operations());
        var admitted = expanded.acquire(id,SiteUseState.Kind.CULTIVATION,home,expanded.revision());
        admitted = admitted.bind(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION,field.id()),admitted.grants().get(id));
        return state.withChanges(FrontierWorldStateUpdate.begin().siteUses(admitted));
    }
}

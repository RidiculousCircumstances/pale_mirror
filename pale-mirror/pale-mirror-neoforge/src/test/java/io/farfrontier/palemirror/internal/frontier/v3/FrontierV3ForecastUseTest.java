package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.OptionalLong;
import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3ForecastUseTest {
    @Test void actualConsumersAndAgeAreSeparateFromMissingForecastsAndRepeatedReads() {
        var use = new FrontierV3ForecastUse(true);
        var a = new SubjectId("settlement:1"); var b = new SubjectId("settlement:2");
        use.read(FrontierV3ForecastUse.Kind.GROUP_SOURCE, a, 100, OptionalLong.empty(), false);
        use.read(FrontierV3ForecastUse.Kind.GROUP_SOURCE, a, 100, OptionalLong.of(50), true);
        use.read(FrontierV3ForecastUse.Kind.GROUP_SOURCE, a, 110, OptionalLong.of(50), true);
        use.read(FrontierV3ForecastUse.Kind.GROUP_SOURCE, b, 120, OptionalLong.of(50), false);
        use.forecastOnlyRation();
        var diagnostic = use.diagnostic();
        var counters = (Map<?, ?>) ((Map<?, ?>) diagnostic.get("consumers")).get("GROUP_SOURCE");
        assertEquals(Map.of("reads", 4L, "current", 3L, "nonempty", 2L, "totalAgeTicks", 180L,
                "maximumAgeTicks", 70L, "distinctConsumers", 2, "distinctSupportedConsumers", 1), counters);
        assertEquals(1L, diagnostic.get("forecastOnlyRationFilters"));
    }
}

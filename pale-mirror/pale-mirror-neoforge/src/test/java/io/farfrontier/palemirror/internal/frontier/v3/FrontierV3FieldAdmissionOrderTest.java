package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationWorkSelection;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationWorkSelection.FieldDeparture;

class FrontierV3FieldAdmissionOrderTest {
    @Test void independentPreparedSowingPrecedesAnOptionalToolLoan() {
        var wheat = new SubjectId("site:wheat");
        var cotton = new SubjectId("site:cotton");
        var seeds = new SubjectId("site:another-cotton");
        var order = CultivationWorkSelection.fieldDepartures(List.of(wheat, cotton, seeds), Set.of(wheat)::contains);
        assertEquals(List.of(new FieldDeparture(wheat, false, false),
                new FieldDeparture(cotton, true, false), new FieldDeparture(seeds, true, false),
                new FieldDeparture(cotton, false, true), new FieldDeparture(seeds, false, true),
                new FieldDeparture(wheat, true, true)), order);
    }

    @Test void currentCropDemandKeepsEquippedWorkBeforeDirectSowing() {
        var first = new SubjectId("site:first"); var second = new SubjectId("site:second");
        assertEquals(List.of(new FieldDeparture(first, false, false), new FieldDeparture(second, false, false),
                new FieldDeparture(first, true, true), new FieldDeparture(second, true, true)),
                CultivationWorkSelection.fieldDepartures(List.of(first, second), site -> true));
    }
}

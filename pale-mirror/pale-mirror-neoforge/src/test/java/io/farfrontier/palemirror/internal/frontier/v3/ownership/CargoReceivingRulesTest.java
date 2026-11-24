package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.ownership.CargoReceivingRules.*;

class CargoReceivingRulesTest {
    private static final SubjectId LOT = new SubjectId("lot:bread"), STORE = new SubjectId("container:pantry");
    private static final Receiver OPEN = new Receiver(STORE, true, true, false);
    private static final Approach ROUTE = new Approach(STORE, SurfaceAnchor.at(5, 70, 3), true);
    private static Cargo remaining(int amount) { return new Cargo(Map.of(LOT, amount), false, true); }

    @Test void consumptionKeepsTheReceiverAndNewFactsReplacePreviouslyDerivedAdvice() {
        try (var rules = new CargoReceivingRules()) {
            assertEquals(Action.KEEP, rules.update(new Cargo(Map.of(LOT, 16), true, true), OPEN, ROUTE));
            assertEquals(Action.REFRESH_MANIFEST, rules.update(remaining(15), OPEN, ROUTE));
            long updates = rules.updates();
            assertEquals(Action.REFRESH_MANIFEST, rules.update(remaining(15), OPEN, ROUTE));
            assertEquals(updates, rules.updates(), "equal publications do not evaluate the same receiving decision again");
            assertEquals(Action.SELECT_RECEIVER, rules.update(remaining(15), new Receiver(STORE, true, false, false), ROUTE),
                    "the former refresh permission must disappear when its receiver is refused");
            assertEquals(Action.REFRESH_MANIFEST, rules.update(remaining(14), OPEN, ROUTE));
            assertEquals(Action.KEEP, rules.update(new Cargo(Map.of(LOT, 14), true, true), OPEN, ROUTE),
                    "adopting the remaining manifest completes advice without selecting another receiver");
        }
    }
    @Test void temporaryCapacityWaitKeepsItsContactButWithdrawnCapacityAndInvalidGeometryRetractIt() {
        try (var rules = new CargoReceivingRules()) {
            var pending = new Receiver(STORE, true, false, true);
            var load = new Cargo(Map.of(LOT, 16), true, true);
            assertEquals(Action.WAIT_FOR_CAPACITY, rules.update(load, pending, ROUTE));
            assertEquals(Action.SELECT_RECEIVER, rules.update(load, pending, new Approach(STORE, ROUTE.station(), false)),
                    "capacity waiting cannot certify an invalidated approach");
            assertEquals(Action.WAIT_FOR_CAPACITY, rules.update(load, pending, ROUTE));
            assertEquals(Action.KEEP, rules.update(load, OPEN, ROUTE), "actual room resumes the retained receiving without a new source search");
            assertEquals(Action.WAIT_FOR_CAPACITY, rules.update(load, pending, ROUTE));
            assertEquals(Action.SELECT_RECEIVER, rules.update(load, new Receiver(STORE, true, false, false), ROUTE),
                    "a withdrawn production wait must not hold the courier forever");
        }
    }
    @Test void unobservedReceiverRetractsAdviceWithoutTreatingMissingKnowledgeAsARejectedPath() {
        try (var rules = new CargoReceivingRules()) {
            rules.update(remaining(15), OPEN, ROUTE);
            assertEquals(Action.WAIT, rules.update(remaining(15), new Receiver(STORE, false, false, false), ROUTE));
            assertEquals(Action.REFRESH_MANIFEST, rules.update(remaining(15), OPEN, ROUTE));
        }
    }
    @Test void invalidApproachAndChangedCargoIdentityRequirePreparationRatherThanManifestRefresh() {
        try (var rules = new CargoReceivingRules()) {
            assertEquals(Action.SELECT_RECEIVER, rules.update(remaining(15), OPEN, new Approach(STORE, ROUTE.station(), false)));
            assertEquals(Action.SELECT_RECEIVER, rules.update(remaining(15), OPEN,
                    new Approach(new SubjectId("container:other"), ROUTE.station(), true)));
            assertEquals(Action.SELECT_RECEIVER, rules.update(new Cargo(Map.of(LOT, 15), false, false), OPEN, ROUTE));
        }
    }
}

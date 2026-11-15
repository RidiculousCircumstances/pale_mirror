package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Regression for the actual R16 guard restart on a completed farmer's tool
 * pickup. A common item publication is not this domain's transfer. */
class GuardForeignEquipmentPublicationTest {
    @Test void farmerPickupAndReturnDoNotRequireGuardRolesOrSettleAnyGuardDuty() {
        var f = CompletedWorkConsequenceTest.fixture(); var control = f.grant().controller();
        var security = GuardRecruitmentState.fresh(new CanonicalOwnerId(control.world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, control.subject()),
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var stored = ExactEquipmentState.fresh(f.tool().owner(), f.claim().expectedItem(), f.tool().permittedUses()).apply(f.claim());
        var actuation = new ActorActuationId(new ActorBodyId(f.grant().execution().actorId(), 1), f.grant().execution());
        var at = f.claim().source().station(); var position = new FixedPosition(new FixedScalar((long) at.x() * FixedScalar.SCALE),
                new FixedScalar((long) (at.y() + 1) * FixedScalar.SCALE), new FixedScalar((long) at.z() * FixedScalar.SCALE));
        for (var direction : new PhysicalIntentKind[]{PhysicalIntentKind.EQUIPMENT_ISSUE, PhysicalIntentKind.EQUIPMENT_RETURN}) {
            var request = OwnedFieldEquipmentVisit.transfer(direction == PhysicalIntentKind.EQUIPMENT_ISSUE ? stored : f.tool(), f.grant(), f.claim().operation(), actuation,
                    f.claim().source(), (InventoryCustody.ContainerSlot) f.claim().expectedItem().custody(), f.sourceCustody(), position, direction, 3, 1);
            assertFalse(assertDoesNotThrow(() -> PersistentSettlementSecurity.currentTransfer(security, request)));
        }
        assertTrue(security.appointments().isEmpty());
    }
}

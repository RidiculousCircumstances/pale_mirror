package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.EntityJoinAdmission;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.JoinFirewallProof;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3EntityJoinFirewallTest {
    @Test
    void onlyAnExactVerifiedCarrierCanEnterAsAMob() {
        assertTrue(new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false).rejectsMob(true));
        assertTrue(new JoinFirewallProof(EntityJoinAdmission.DUPLICATE_UNINDEXED, true).rejectsMob(true),
                "even a carrier proof cannot admit a duplicate body");
        assertFalse(new JoinFirewallProof(EntityJoinAdmission.RETAINED, true).rejectsMob(true));
    }

    @Test
    void actorCustodyDoesNotCancelNonMobIngress() {
        assertFalse(new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false).rejectsMob(false));
        assertFalse(new JoinFirewallProof(EntityJoinAdmission.DUPLICATE_UNINDEXED, false).rejectsMob(false));
    }
}

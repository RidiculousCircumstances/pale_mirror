package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BodyPresentationBoundaryTest {
    @Test void closedSupportEdgeUsesActualNativeColumnAlsoAtTheUnadvancedColdJourneyOrigin() {
        for (int boundary : new int[] {16, -16, 2448}) {
          for (double overhang : new double[] {0, .0814755005763}) {
            var support = SurfaceAnchor.at(0, 63, boundary - 1);
            var id = new ActorBodyId(new SubjectId("resident:boundary"), 1);
            var pose = new ActorDeparturePose(id, new NavigationContact(support, .5, 64, boundary + overhang));
            var location = new ActorLocation(support.standingBody(), ActorCondition.HEALTHY, ActorKind.RESIDENT,
                    UnitNavigationProfile.VILLAGER, Optional.of(pose));
            int nativeColumn = Math.floorDiv(boundary, 16);
            assertNotEquals(nativeColumn, Math.floorDiv(support.z(), 16));
            assertEquals(nativeColumn, Math.floorDiv(FrontierV3SceneDemand.presentationPosition(location).z(), 16));
            assertEquals(nativeColumn, Math.floorDiv(FrontierV3SceneDemand.presentationPosition(location.withBody(support.standingBody())).z(), 16),
                    "COLD index zero must not checkpoint into the old support column and reincarnate again");
            var moved = location.withBody(support.offset(0, 0, 1).standingBody());
            assertTrue(moved.departurePose().isEmpty());
            assertEquals(boundary, FrontierV3SceneDemand.presentationPosition(moved).z());
          }
        }
    }
}

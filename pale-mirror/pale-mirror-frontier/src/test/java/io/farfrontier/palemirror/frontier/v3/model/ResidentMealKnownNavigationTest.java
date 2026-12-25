package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResidentMealKnownNavigationTest {
    @Test void warehouseMealsPreferNearbyZonesAndKeepEveryDeclaredFallback() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:dining-order"),
                139L, FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst().id(); var areas = ResidentDiningPlaces.in(state, home);
        var preferred = areas.getFirst().facilityId();
        var other = areas.stream().filter(area -> !area.equals(areas.getFirst())).findFirst().orElseThrow();
        var origin = ResidentDiningPlaces.hint(state, home, other);
        var atSourceFacility = ResidentDiningPlaces.nearby(state, home, origin, Optional.of(preferred));
        assertEquals(preferred, atSourceFacility.getFirst().facilityId());
        assertEquals(new java.util.HashSet<>(areas), new java.util.HashSet<>(atSourceFacility), "a full kitchen must retain every declared fallback");
        assertEquals(other, ResidentDiningPlaces.nearby(state, home, origin, Optional.empty()).getFirst(),
                "generic warehouse meals prefer nearby dining, not the first facility identifier");
        var warehouse = state.bootstrap().settlements().getFirst().structures().stream()
                .filter(building -> areas.stream().noneMatch(area -> area.facilityId().equals(building.id()))).findFirst().orElseThrow();
        assertEquals(other, ResidentDiningPlaces.nearby(state, home, origin, Optional.of(warehouse.id())).getFirst(),
                "a source building without dining keeps the nearest real dining-zone fallback");
    }

    @Test void idleDestinationsCannotBuildADenseRingAroundAnotherResident() {
        var occupied = java.util.Set.of(SurfaceAnchor.at(128, 63, 12));
        assertTrue(!ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(129, 63, 12), occupied));
        assertTrue(!ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(129, 64, 13), occupied));
        assertTrue(ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(130, 63, 12), occupied));
    }
}

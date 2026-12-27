package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementActivityState;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** A personal meal here uses an observed resting pose; assigned dining keeps exact station arrival. */
final class FrontierV3MealContact {
    private FrontierV3MealContact() { }
    static boolean arrived(ServerLevel level, Mob resident, SettlementActivityState.Meal meal) {
        if (meal.activity().phase() == ResidentMeal.Phase.CONSUME && meal.seat().isPresent()) {
            var seat = meal.seat().orElseThrow();
            return seat.phase() == SeatUse.Phase.SEATED && seat.pendingBody().isEmpty()
                    && FrontierV3SeatProvider.find(seat.place().kind()).filter(provider -> provider.seated(seat, resident)).isPresent();
        }
        return standingAt(level, resident, meal.activity(), meal.station());
    }
    /** Standing contact only. A seated diner never satisfies it: gates on a retained meal use {@link #arrived}. */
    static boolean standingAt(ServerLevel level, Mob resident, ResidentMeal meal, SurfaceAnchor station) {
        return meal.portable() && meal.destination() instanceof MealDestination.Here
                ? FrontierV3SemanticMovement.at(level, resident, station) == SemanticTraversalArrival.Disposition.ARRIVED
                : FrontierV3SemanticMovement.arrived(level, resident, station);
    }
    static boolean clearOfPickup(ResourceStockGenesis.Source source, SurfaceAnchor at) {
        return source == null || StorageInteractionStations.boundary(source.surface().position()).cleared(at.standingBody());
    }
    static boolean safeParking(FrontierWorldState geometry, UnitNavigationProfile profile, ResourceStockGenesis.Source source, SurfaceAnchor at) {
        return clearOfPickup(source, at) && ServiceClearanceRoutes.publicParkingPosition(geometry, profile, at);
    }
}

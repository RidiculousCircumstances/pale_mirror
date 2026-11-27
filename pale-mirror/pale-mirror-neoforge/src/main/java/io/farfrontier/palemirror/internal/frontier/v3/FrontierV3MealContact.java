package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** A personal meal here uses an observed resting pose; assigned dining keeps exact station arrival. */
final class FrontierV3MealContact {
    private FrontierV3MealContact() { }
    static boolean arrived(ServerLevel level, Mob resident, ResidentMeal meal, SurfaceAnchor station) {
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

package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.WorkingSurfaceTransition;
import java.util.*;

/** Mining-owned current effect constraints; pure geometry owns contact/edge preservation. */
public final class ExtractionWorkSafety {
    private record View(Set<BlockPosition> held, Map<TerrainColumn, SurfaceAnchor> current, Set<SurfaceAnchor> surfaces) {
        boolean available(ExtractionLayout.Cell cell) {
            if (held.contains(cell.source())) return false;
            var contact = current.get(new TerrainColumn(cell.source().x(), cell.source().z()));
            if (contact == null || !contact.support().equals(cell.source())) return true;
            var lower = SurfaceAnchor.at(contact.x(), contact.y() - 1, contact.z());
            return surfaces.contains(lower) && WorkingSurfaceTransition.preservesAccess(lower, current, ignored -> true, held);
        }
    }
    private static final ImmutableKeyedInputView<io.farfrontier.palemirror.frontier.v3.api.SubjectId, View> VIEWS =
            new ImmutableKeyedInputView<>(ExtractionSiteState.MAX_WORK);
    private ExtractionWorkSafety() { }
    public static boolean available(FrontierWorldState state, ExtractionDeposit deposit, ExtractionLayout.Cell cell) {
        var geometry = KnownPedestrianRouteKnowledge.forFrontier(state)
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER).geometry();
        return VIEWS.get(state.bootstrap(), deposit.site().id(), List.of(state.bootstrap(), state.actorLocations(), deposit.site().layout(), deposit.cells(),
                deposit.geometry(), geometry), () -> read(state, deposit, geometry)).available(cell);
    }
    private static View read(FrontierWorldState state, ExtractionDeposit deposit,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry) {
        var held = new HashSet<BlockPosition>();
        state.actorLocations().values().forEach(actor -> held.add(actor.supportingSurface().support()));
        deposit.site().layout().cells().stream().filter(source -> deposit.cells().get(source.id()).disposition()
                == ExtractionDeposit.Disposition.PRESENT).forEach(source -> held.add(source.workstation().support()));
        // A geological exclusion withdraws mining authority, not another owner's
        // current walking facts. The local block reader cannot classify a field
        // or building in the contact's collision halo; omitting that contact here
        // would silently remove its existing exit from the preservation check.
        var current = new LinkedHashMap<TerrainColumn, SurfaceAnchor>();
        for (var surface : deposit.site().layout().accessSurfaces()) {
            if (!geometry.clearStation(surface)) continue;
            current.merge(new TerrainColumn(surface.x(), surface.z()), surface,
                    (left, right) -> left.y() >= right.y() ? left : right);
        }
        return new View(Set.copyOf(held), Map.copyOf(current), Set.copyOf(deposit.site().layout().accessSurfaces()));
    }
}

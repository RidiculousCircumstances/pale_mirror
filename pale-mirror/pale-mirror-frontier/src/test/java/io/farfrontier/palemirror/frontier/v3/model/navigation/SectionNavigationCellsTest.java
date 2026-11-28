package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionNavigationCellsTest {
    @Test void independentViewsAndNegativeSectionBoundariesKeepExactCellFacts() {
        var knownAir = new BlockPosition(-1, -1, -1);
        var knownSolid = new BlockPosition(-17, -5, -17);
        var cells = new SectionNavigationCells(position -> {
            if (position.equals(knownAir)) return Optional.of(NavigationCell.AIR);
            if (position.equals(knownSolid)) return Optional.of(NavigationCell.SOLID);
            return Optional.empty();
        });

        var changed = new SectionNavigationCells(position -> Optional.of(NavigationCell.SOLID));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.SOLID), cells.cell(knownSolid));
        assertEquals(Optional.empty(), cells.cell(knownAir.offset(0, -16, -16)));
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(knownAir.offset(0, -16, -16)));
    }
}

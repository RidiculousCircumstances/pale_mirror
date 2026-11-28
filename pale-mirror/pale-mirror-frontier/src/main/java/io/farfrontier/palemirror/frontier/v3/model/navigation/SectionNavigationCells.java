package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Function;

/** Disposable cell index. A section keeps only derived values and an opaque
 * view identity, so the shared bound never holds an old geometry view alive. */
final class SectionNavigationCells {
    private static final int SECTION_CAPACITY = 2_048;
    private static final int CELLS_PER_SECTION = 16 * 16 * 16;
    private static final BoundedValueMemo<Address, Section> SECTIONS = BoundedValueMemo.readMostly(SECTION_CAPACITY);
    private static final ThreadLocal<Section> RECENT = new ThreadLocal<>();

    private record Address(Object view, int x, int y, int z) { }

    private static final class Section {
        private final Address address;
        private final AtomicReferenceArray<Optional<NavigationCell>> cells = new AtomicReferenceArray<>(CELLS_PER_SECTION);

        private Section(Address address) {
            this.address = address;
        }

        private boolean matches(Object view, int x, int y, int z) {
            return address.view() == view && address.x() == x && address.y() == y && address.z() == z;
        }
    }

    private final Object view = new Object();
    private final Function<BlockPosition, Optional<NavigationCell>> load;

    SectionNavigationCells(Function<BlockPosition, Optional<NavigationCell>> load) {
        this.load = load;
    }

    Optional<NavigationCell> cell(BlockPosition position) {
        int x = position.x() >> 4, y = position.y() >> 4, z = position.z() >> 4;
        var section = RECENT.get();
        if (section == null || !section.matches(view, x, y, z)) {
            var address = new Address(view, x, y, z);
            section = SECTIONS.get(address, () -> new Section(address));
            RECENT.set(section);
        }
        int offset = ((position.y() & 15) << 8) | ((position.z() & 15) << 4) | (position.x() & 15);
        var value = section.cells.get(offset);
        if (value != null) return value;

        // Concurrent misses read the same immutable source. A detached
        // section may finish independently after eviction.
        value = load.apply(position);
        section.cells.set(offset, value);
        return value;
    }
}

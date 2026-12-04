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
    private static final ThreadLocal<RecentSections> RECENT = ThreadLocal.withInitial(RecentSections::new);

    /** Body halos alternate between neighbouring sections. Keep the bounded
     * neighbourhood on the worker, without a ThreadLocal.set on every switch.
     * Entries retain opaque view identities and derived cells, never loaders. */
    private static final class RecentSections {
        private final Section[] sections = new Section[8];
        private Section last;
        private int next;

        Section find(Object view, int x, int y, int z) {
            if (last != null && last.matches(view, x, y, z)) return last;
            for (var section : sections)
                if (section != null && section.matches(view, x, y, z)) return last = section;
            return null;
        }

        void remember(Section section) {
            sections[next] = section;
            next = (next + 1) & (sections.length - 1);
            last = section;
        }
    }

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
        return cell(position.x(), position.y(), position.z());
    }

    Optional<NavigationCell> cell(int blockX, int blockY, int blockZ) {
        int x = blockX >> 4, y = blockY >> 4, z = blockZ >> 4;
        var recent = RECENT.get();
        var section = recent.find(view, x, y, z);
        if (section == null) {
            var address = new Address(view, x, y, z);
            section = SECTIONS.get(address, () -> new Section(address));
            recent.remember(section);
        }
        int offset = ((blockY & 15) << 8) | ((blockZ & 15) << 4) | (blockX & 15);
        var value = section.cells.get(offset);
        if (value != null) return value;

        // Concurrent misses read the same immutable source. A detached
        // section may finish independently after eviction.
        value = load.apply(new BlockPosition(blockX, blockY, blockZ));
        section.cells.set(offset, value);
        return value;
    }
}

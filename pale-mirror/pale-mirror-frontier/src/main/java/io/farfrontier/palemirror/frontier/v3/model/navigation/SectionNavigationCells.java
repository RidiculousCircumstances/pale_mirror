package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.AtomicLongFieldUpdater;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView.PreparedVolume;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape;
import java.util.function.Function;

/** Disposable cell index shared by exact local facts. Static entries retain
 * neither a geometry reader nor its whole-world scope or revision directory. */
final class SectionNavigationCells {
    private static final int SECTION_CAPACITY = 2_048;
    private static final int CELLS_PER_PAGE = 64;
    private static final int PAGES_PER_SECTION = 16 * 16 * 16 / CELLS_PER_PAGE;
    private static final BoundedValueMemo<Address, Section> SECTIONS = BoundedValueMemo.readMostly(SECTION_CAPACITY);
    private static final ThreadLocal<RecentSections> RECENT = ThreadLocal.withInitial(RecentSections::new);
    private record Scope(Object geometry, Object baseline, WorldBounds bounds) {
        @Override public int hashCode() {
            return 31 * (31 * geometry.hashCode() + System.identityHashCode(baseline)) + bounds.hashCode();
        }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof Scope scope && geometry.equals(scope.geometry)
                    && baseline == scope.baseline && bounds.equals(scope.bounds);
        }
    }
    private static final com.google.common.collect.Interner<Scope> SCOPES =
            com.google.common.collect.Interners.newWeakInterner();
    private static final com.google.common.cache.Cache<Scope, Object> EPOCHS =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(256).weakKeys().build();

    /** Body halos alternate between neighbouring sections. Keep the bounded
     * neighbourhood on the worker, without a ThreadLocal.set on every switch.
     * Entries retain opaque view identities and derived cells, never loaders. */
    private static final class RecentSections {
        private record Read(Object view, Section section) {
            boolean matches(Object input, int x, int y, int z) {
                return view == input && section.matches(x, y, z);
            }
        }
        // Two ways per indexed set bound a miss to two exact comparisons.
        // A body halo can span more than eight sections across active views.
        private final Read[] sections = new Read[32];
        private Read last;
        private static int slot(Object view, int x, int y, int z) {
            int hash = System.identityHashCode(view) ^ x * 0x9e3779b9 ^ y * 0x85ebca6b ^ z * 0xc2b2ae35;
            return ((hash ^ (hash >>> 16)) & 15) << 1;
        }
        Section find(Object view, int x, int y, int z) {
            if (last != null && last.matches(view, x, y, z)) return last.section();
            int at = slot(view, x, y, z);
            var first = sections[at]; var second = sections[at + 1];
            if (first != null && first.matches(view, x, y, z)) { last = first; return first.section(); }
            if (second != null && second.matches(view, x, y, z)) {
                sections[at + 1] = first; sections[at] = second; last = second; return second.section();
            }
            return null;
        }
        void remember(Object view, Section section) {
            var address = section.address;
            int at = slot(view, address.x(), address.y(), address.z());
            var read = new Read(view, section);
            sections[at + 1] = sections[at]; sections[at] = read; last = read;
        }
    }

    private record Address(Object epoch, Object localFacts, int x, int y, int z) { }

    /** Lazy fixed-size pages avoid allocating 4096 references for a section
     * when a narrow body/edge reads only a few of its rows. */
    private static final class CellPage {
        private static final AtomicLongFieldUpdater<CellPage> REGULAR =
                AtomicLongFieldUpdater.newUpdater(CellPage.class, "regular");
        private static final AtomicLongFieldUpdater<CellPage> BLOCKING =
                AtomicLongFieldUpdater.newUpdater(CellPage.class, "blocking");
        private final AtomicReferenceArray<Optional<NavigationCell>> cells = new AtomicReferenceArray<>(CELLS_PER_PAGE);
        private volatile long regular;
        private volatile long blocking;

        private void prepare(int offset, Optional<NavigationCell> value) {
            if (value.isEmpty()) return;
            var cell = value.orElseThrow();
            if (cell.passageShape().isPresent()) return;
            boolean cube = cell.shape().equals(NavigationShape.FULL);
            if (!cube && !cell.shape().equals(NavigationShape.EMPTY)) return;
            // Publish the blocking bit before the regular bit: another worker
            // must never observe a prepared solid cell as empty.
            if (cube || !cell.dry()) set(BLOCKING, this, offset);
            set(REGULAR, this, offset);
        }
        private static void set(AtomicLongFieldUpdater<CellPage> word, CellPage page, int offset) {
            long bit = 1L << offset;
            long prior;
            do { prior = word.get(page); if ((prior & bit) != 0) return; }
            while (!word.compareAndSet(page, prior, prior | bit));
        }
    }

    private static final class Section {
        private final Address address;
        // Compiled bits live in the same lazy pages and share exact revision,
        // publication and eviction. No extra point-query cache or source owner.
        private final AtomicReferenceArray<CellPage> pages = new AtomicReferenceArray<>(PAGES_PER_SECTION);

        private Section(Address address) {
            this.address = address;
        }

        private boolean matches(int x, int y, int z) {
            return address.x() == x && address.y() == y && address.z() == z;
        }
    }

    private final Object view = new Object();
    private final Function<BlockPosition, Optional<NavigationCell>> load;
    // Keep the weak canonical key alive only while this actual reader exists.
    // Epoch and local-fact keys in static sections have no backlink to it.
    private final Scope scope;
    private final Object epoch;
    private final PedestrianGeometryRevision revision;

    SectionNavigationCells(Function<BlockPosition, Optional<NavigationCell>> load) {
        this.load = load; scope = null; epoch = view; revision = null;
    }

    SectionNavigationCells(Function<BlockPosition, Optional<NavigationCell>> load,
            PedestrianGeometryRevision revision, WorldBounds bounds) {
        this.load = load; this.revision = revision;
        scope = SCOPES.intern(new Scope(revision.geometryScope(), revision.baseline(), bounds));
        try { epoch = EPOCHS.get(scope, Object::new); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
    }

    Optional<NavigationCell> cell(BlockPosition position) {
        return cell(position.x(), position.y(), position.z());
    }

    Optional<NavigationCell> cell(int blockX, int blockY, int blockZ) {
        var section = section(blockX >> 4, blockY >> 4, blockZ >> 4, true);
        int offset = ((blockY & 15) << 8) | ((blockZ & 15) << 4) | (blockX & 15);
        int index = offset >>> 6;
        var page = section.pages.get(index);
        if (page == null) {
            var created = new CellPage();
            page = section.pages.compareAndSet(index, null, created) ? created : section.pages.get(index);
        }
        int within = offset & 63;
        var value = page.cells.get(within);
        if (value != null) return value;

        // Concurrent misses read the same immutable source. A detached
        // section may finish independently after eviction.
        value = load.apply(new BlockPosition(blockX, blockY, blockZ));
        page.cells.set(within, value);
        page.prepare(within, value);
        return value;
    }

    private Section section(int x, int y, int z, boolean create) {
        var recent = RECENT.get();
        var section = recent.find(view, x, y, z);
        if (section == null) {
            // The exact immutable regional proof includes local support,
            // obstacles, permissions and contextual collision dependencies.
            var fact = revision == null ? null : revision.at(x, z);
            // Static cache keys must not pin even historical local fact maps.
            // Only canonical exact proofs expose a payload-free cache address;
            // a conservative producer without one stays isolated to this view.
            var identity = fact instanceof RegionalFactVersion proof ? proof.cacheIdentity()
                    : revision == null || fact == revision.baseline() ? null : view;
            var address = new Address(epoch, identity, x, y, z);
            section = SECTIONS.getIfPresent(address);
            if (section == null && create) section = SECTIONS.get(address, () -> new Section(address));
            if (section == null) return null;
            recent.remember(view, section);
        }
        return section;
    }

    PreparedVolume preparedVolume(double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ) {
        int left = (int) Math.floor(minX) - 1, right = (int) Math.floor(maxX - 1e-7) + 1;
        int bottom = (int) Math.floor(minY) - 1, top = (int) Math.floor(maxY - 1e-7) + 1;
        int back = (int) Math.floor(minZ) - 1, front = (int) Math.floor(maxZ - 1e-7) + 1;
        for (int sx = left >> 4; sx <= right >> 4; sx++)
            for (int sz = back >> 4; sz <= front >> 4; sz++)
                for (int sy = bottom >> 4; sy <= top >> 4; sy++) {
                    var section = section(sx, sy, sz, false);
                    if (section == null) return PreparedVolume.UNPREPARED;
                    int x0 = Math.max(left, sx << 4), x1 = Math.min(right, (sx << 4) + 15);
                    int y0 = Math.max(bottom, sy << 4), y1 = Math.min(top, (sy << 4) + 15);
                    int z0 = Math.max(back, sz << 4), z1 = Math.min(front, (sz << 4) + 15);
                    long row = (1L << (x1 - x0 + 1)) - 1;
                    for (int y = y0; y <= y1; y++)
                        for (int z = z0; z <= z1; z++) {
                            int offset = ((y & 15) << 8) | ((z & 15) << 4) | (x0 & 15);
                            long mask = row << (offset & 63);
                            var page = section.pages.get(offset >>> 6);
                            if (page == null || (page.regular & mask) != mask)
                                return PreparedVolume.UNPREPARED;
                            // Same epsilon and relative coordinates as Box.overlaps;
                            // avoid rounding a body touching a cube into that cube.
                            if (!(1 > minY - y + 1e-7 && 0 < maxY - y - 1e-7
                                    && 1 > minZ - z + 1e-7 && 0 < maxZ - z - 1e-7)) continue;
                            long cubes = (page.blocking & mask) >>> (offset & 63);
                            while (cubes != 0) {
                                int x = x0 + Long.numberOfTrailingZeros(cubes);
                                if (1 > minX - x + 1e-7 && 0 < maxX - x - 1e-7)
                                    return PreparedVolume.BLOCKED;
                                cubes &= cubes - 1;
                            }
                        }
                }
        return PreparedVolume.CLEAR;
    }
}

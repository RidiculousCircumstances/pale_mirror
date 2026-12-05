package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Function;

/** Disposable cell index shared by exact local facts. Static entries retain
 * neither a geometry reader nor its whole-world scope or revision directory. */
final class SectionNavigationCells {
    private static final int SECTION_CAPACITY = 2_048;
    private static final int CELLS_PER_SECTION = 16 * 16 * 16;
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

    private static final class Section {
        private final Address address;
        private final AtomicReferenceArray<Optional<NavigationCell>> cells = new AtomicReferenceArray<>(CELLS_PER_SECTION);

        private Section(Address address) {
            this.address = address;
        }

        private boolean matches(int x, int y, int z) {
            return address.x() == x && address.y() == y && address.z() == z;
        }
    }

    private final Object view = new Object();
    private final io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyFacts.Reader bodyFacts;
    private final Function<BlockPosition, Optional<NavigationCell>> load;
    // Keep the weak canonical key alive only while this actual reader exists.
    // Epoch and local-fact keys in static sections have no backlink to it.
    private final Scope scope;
    private final Object epoch;
    private final PedestrianGeometryRevision revision;

    SectionNavigationCells(Function<BlockPosition, Optional<NavigationCell>> load) {
        this.load = load; scope = null; epoch = view; revision = null; bodyFacts = null;
    }

    SectionNavigationCells(Function<BlockPosition, Optional<NavigationCell>> load,
            PedestrianGeometryRevision revision, WorldBounds bounds) {
        this.load = load; this.revision = revision;
        scope = SCOPES.intern(new Scope(revision.geometryScope(), revision.baseline(), bounds));
        try { epoch = EPOCHS.get(scope, Object::new); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
        bodyFacts = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyFacts.Reader(revision, epoch);
    }

    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyFacts.Reader bodyFacts() { return bodyFacts; }

    Optional<NavigationCell> cell(BlockPosition position) {
        return cell(position.x(), position.y(), position.z());
    }

    Optional<NavigationCell> cell(int blockX, int blockY, int blockZ) {
        int x = blockX >> 4, y = blockY >> 4, z = blockZ >> 4;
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
            if (section == null) section = SECTIONS.get(address, () -> new Section(address));
            recent.remember(view, section);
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

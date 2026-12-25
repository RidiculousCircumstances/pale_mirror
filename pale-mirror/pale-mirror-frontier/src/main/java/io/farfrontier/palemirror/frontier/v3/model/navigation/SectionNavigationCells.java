package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockFacts;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryBand;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Function;

/** Disposable cell index shared by exact local facts. Static entries retain
 * neither a geometry reader nor its whole-world scope or revision directory. */
final class SectionNavigationCells {
    private static final int SECTION_CAPACITY = 2_048;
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
        private final AtomicReferenceArray<Band> bands = new AtomicReferenceArray<>(4);

        private Band band(int y) {
            var ready = bands.get(y);
            if (ready != null) return ready;
            var fresh = new Band();
            return bands.compareAndSet(y, null, fresh) ? fresh : bands.get(y);
        }

        private Section(Address address) {
            this.address = address;
        }

        private boolean matches(int x, int y, int z) {
            return address.x() == x && address.y() == y && address.z() == z;
        }
    }

    /** Sparse reads stay cheap. Only a bulk consumer materializes a band;
     * publication drops the sparse array and its duplicate fact objects. */
    private static final class Band {
        private volatile AtomicReferenceArray<NavigationBlockFacts> sparse =
                new AtomicReferenceArray<>(NavigationGeometryBand.SIZE);
        private volatile NavigationGeometryBand compact;

        NavigationBlockFacts facts(int at, Function<BlockPosition, NavigationBlockFacts> load, int x, int y, int z) {
            var values = sparse;
            if (values == null) return compact.facts(at);
            var ready = values.get(at);
            if (ready != null) return ready;
            var value = java.util.Objects.requireNonNull(load.apply(new BlockPosition(x, y, z)));
            return values.compareAndSet(at, null, value) ? value : values.get(at);
        }

        synchronized NavigationGeometryBand compact(Function<BlockPosition, NavigationBlockFacts> load, int x, int y, int z) {
            if (compact == null) {
                compact = NavigationGeometryBand.capture(i -> facts(i, load,
                        x + (i & 15), y + (i >>> 8), z + ((i >>> 4) & 15)));
                sparse = null;
            }
            return compact;
        }
    }

    private final Object view = new Object();
    private final Function<BlockPosition, NavigationBlockFacts> load;
    // Keep the weak canonical key alive only while this actual reader exists.
    // Epoch and local-fact keys in static sections have no backlink to it.
    private final Scope scope;
    private final Object epoch;
    private final PedestrianGeometryRevision revision;

    SectionNavigationCells(Function<BlockPosition, NavigationBlockFacts> load) {
        this.load = load; scope = null; epoch = view; revision = null;
    }

    SectionNavigationCells(Function<BlockPosition, NavigationBlockFacts> load,
            PedestrianGeometryRevision revision, WorldBounds bounds) {
        this.load = load; this.revision = revision;
        scope = SCOPES.intern(new Scope(revision.geometryScope(), revision.baseline(), bounds));
        try { epoch = EPOCHS.get(scope, Object::new); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
    }

    Object snapshotIdentity(int x, int y, int z) { return address(x >> 4, y >> 4, z >> 4); }
    private Address address(int x, int y, int z) {
        // The exact immutable regional proof includes local support,
        // obstacles, permissions and contextual collision dependencies.
        var fact = revision == null ? null : revision.at(x, z);
        // Static cache keys must not pin even historical local fact maps.
        // Only canonical exact proofs expose a payload-free cache address;
        // a conservative producer without one stays isolated to this view.
        var identity = fact instanceof RegionalFactVersion proof ? proof.cacheIdentity()
                : revision == null || fact == revision.baseline() ? null : view;
        return new Address(epoch, identity, x, y, z);
    }

    Optional<NavigationCell> cell(BlockPosition position) {
        return cell(position.x(), position.y(), position.z());
    }

    Optional<NavigationCell> cell(int x, int y, int z) {
        return facts(x, y, z).collision();
    }

    NavigationBlockFacts facts(int x, int y, int z) {
        var section = section(x >> 4, y >> 4, z >> 4);
        int at = ((y & 3) << 8) | ((z & 15) << 4) | (x & 15);
        return section.band((y & 15) >>> 2).facts(at, load, x, y, z);
    }

    NavigationGeometryBand band(int x, int y, int z) {
        return section(x, y >> 2, z).band(y & 3).compact(load, x * 16,
                y * NavigationGeometryBand.HEIGHT, z * 16);
    }

    private Section section(int x, int y, int z) {
        var recent = RECENT.get();
        var section = recent.find(view, x, y, z);
        if (section == null) {
            var address = address(x, y, z);
            section = SECTIONS.getIfPresent(address);
            if (section == null) section = SECTIONS.get(address, () -> new Section(address));
            recent.remember(view, section);
        }
        return section;
    }
}

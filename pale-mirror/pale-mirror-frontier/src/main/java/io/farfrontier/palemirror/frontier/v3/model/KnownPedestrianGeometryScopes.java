package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalSurfaceMap;
import io.farfrontier.palemirror.frontier.v3.model.geometry.ImmutableRegionMap;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion;
import java.util.*;

/** Bounded derived lineage of explicit geometry views; no world/task mutation or route selection. */
final class KnownPedestrianGeometryScopes {
    private static final int MAX_SCOPES = 256;
    private record Scope(RegionalBlockSet hard, RegionalSurfaceMap overlay, RegionalBlockSet accessRestrictions,
                         PedestrianGeometryRevision ground, PedestrianGeometryRevision revision) { }
    private record ScopeIdentity(Object epoch, Object view) { }
    /** Reconstructible facts: cache eviction cannot manufacture a terrain change. */
    private record RegionFacts(Object ground, Object hard, Object overlay, Object accessRestrictions) { }
    private static final class Working {
        // A scope is a disposable composition hint, not a reader's geometry
        // authority. Keep one strong current seed; old task hints must not pin
        // hundreds of whole-world historical maps on every computing thread.
        final com.google.common.cache.Cache<Object, Scope> scopes = com.google.common.cache.CacheBuilder.newBuilder()
                .maximumSize(MAX_SCOPES).weakValues().build();
        Scope compositionBasis;
    }
    private static final ThreadLocal<Working> WORKING = ThreadLocal.withInitial(Working::new);
    // One immutable composition seed, not another per-task cache or permission authority.
    // A new/evicted query compares every input against this seed and replaces exact changed
    // regions. It need not reconstruct all world facts merely because its own key is absent.
    private KnownPedestrianGeometryScopes() { }

    static PedestrianGeometryRevision revision(Object key, RegionalBlockSet hard,
            Map<TerrainColumn, List<SurfaceAnchor>> overlayMap, RegionalBlockSet accessRestrictions, PedestrianGeometryRevision capturedGround) {
        var working = WORKING.get();
        var overlay = RegionalSurfaceMap.copyOf(overlayMap);
        var ground = capturedGround;
        var prior = working.scopes.getIfPresent(key);
        if (prior != null && !prior.ground().scope().equals(ground.scope())) prior = null;
        var basis = prior != null ? prior : working.compositionBasis;
        if (basis != null && !basis.ground().scope().equals(ground.scope())) basis = null;
        var changed = new HashSet<PedestrianGeometryRevision.Region>();
        if (basis != null) {
            changed.addAll(ground.changesSince(basis.ground()));
            changed.addAll(hard.changesFrom(basis.hard())); changed.addAll(overlay.changesFrom(basis.overlay()));
            changed.addAll(accessRestrictions.changesFrom(basis.accessRestrictions()));
            if (prior != null && changed.isEmpty()) {
                var revision = prior.revision().publishedAt(ground.publicationOrder());
                working.compositionBasis = new Scope(hard, overlay, accessRestrictions, ground, revision);
                working.scopes.put(key, working.compositionBasis);
                return revision;
            }
        } else {
            changed.addAll(hard.regions());
            changed.addAll(overlay.regions()); changed.addAll(accessRestrictions.regions());
        }
        // Facts are chunk-indexed once per changed view. A reconstructed view
        // has equal regional tokens even when its bounded cache entry was lost.
        // The bootstrap epoch still fences worlds; current ground tokens fence
        // genuine support/obstacle changes, including changes outside overlays.
        var tokens = ImmutableRegionMap.copyOf(basis == null ? ground.revisions() : basis.revision().revisions());
        var updates = new HashMap<PedestrianGeometryRevision.Region, Optional<Object>>();
        for (var region : changed) {
            var localLevels = overlay.in(region);
            if (hard.in(region).isEmpty() && localLevels.isEmpty() && accessRestrictions.in(region).isEmpty()) {
                updates.put(region, Optional.ofNullable(ground.revisions().get(region)));
            } else updates.put(region, Optional.of(RegionalFactVersion.of(new RegionFacts(ground.at(region.x(), region.z()), hard.token(region), overlay.token(region), accessRestrictions.token(region)))));
        }
        // Query identity retains its declared passages. Graphs may be shared across
        // queries only where the complete local facts (including denied passages)
        // are equal, within the same explicit terrain epoch.
        var revision = prior != null ? prior.revision().withRevisions(tokens.with(updates))
                : new PedestrianGeometryRevision(new ScopeIdentity(ground.scope(), key),
                ground.geometryScope(), ground.baseline(), tokens.with(updates));
        revision = revision.publishedAt(ground.publicationOrder());
        working.compositionBasis = new Scope(hard, overlay, accessRestrictions, ground, revision);
        working.scopes.put(key, working.compositionBasis); return revision;
    }

}

package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.frontier.v3.model.ImmutableInputView;
import io.farfrontier.palemirror.frontier.v3.model.Settlement;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.LandUseOwnerState;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLandUse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Spatial eligibility shared by economic native surveys and their readback scope. */
final class FrontierV3ResourceProspecting {
    private FrontierV3ResourceProspecting() { }
    /** Demand-owned survey order. An unavailable request keeps its current
     * column; a completed observation advances into a new finite annulus. */
    static final class Columns {
        private final WorldBounds bounds;
        private final BlockPosition origin;
        record Progress(int radius, int index, long observations) { }
        private final int initialRadius;
        private final int increment;
        private final int maximumRadius;
        private int radius;
        private int index;
        private long observations;
        private List<Region> pending;

        Columns(FrontierBootstrap bootstrap, Settlement home) {
            this(bootstrap, home, columns(bootstrap, home));
        }

        Columns(FrontierBootstrap bootstrap, Settlement home, List<Region> initial) {
            this(bootstrap.bounds(), home.anchor(),
                    bootstrap.ruleset().genesis().natural().orElseThrow().settlementSurveyRadius()
                            + 2 * bootstrap.ruleset().genesis().natural().orElseThrow().landParcelChunks() * 16,
                    bootstrap.ruleset().genesis().natural().orElseThrow().landParcelChunks() * 16, initial);
        }

        Columns(WorldBounds bounds, BlockPosition origin, int radius, int increment, List<Region> initial) {
            if (radius < 0 || increment < 16 || !bounds.contains(origin))
                throw new IllegalArgumentException("invalid source survey envelope");
            this.bounds = bounds;
            this.origin = origin;
            this.increment = increment;
            this.initialRadius = radius;
            this.radius = radius;
            maximumRadius = Math.max(Math.max(origin.x() - bounds.minX(), bounds.maxXExclusive() - 1 - origin.x()),
                    Math.max(origin.z() - bounds.minZ(), bounds.maxZExclusive() - 1 - origin.z()));
            pending = List.copyOf(initial);
        }

        Progress progress() { return new Progress(radius, index, observations); }

        void resume(Progress saved) {
            if (saved.index() < 0 || saved.observations() < 0 || saved.radius() < initialRadius) return;
            if (saved.radius() > initialRadius) {
                if (saved.radius() > maximumRadius || saved.radius() != maximumRadius
                        && (saved.radius() - initialRadius) % increment != 0) return;
                int previous = initialRadius + ((saved.radius() - initialRadius - 1) / increment) * increment;
                var ring = annulus(previous, saved.radius());
                if (saved.index() > ring.size()) return;
                pending = ring;
                radius = saved.radius();
            } else if (saved.index() > pending.size()) return;
            index = saved.index();
            observations = saved.observations();
        }

        Optional<Region> current() {
            if (index < pending.size()) return Optional.of(pending.get(index));
            if (radius >= maximumRadius) return Optional.empty();
            int previous = radius;
            radius = Math.min(maximumRadius, Math.addExact(radius, increment));
            pending = annulus(previous, radius);
            index = 0;
            return pending.isEmpty() ? Optional.empty() : Optional.of(pending.getFirst());
        }

        Optional<Region> nextUnknown(java.util.function.Predicate<Region> observed, int budget) {
            for (int i = 0; i < budget; i++) {
                var candidate = current();
                if (candidate.isEmpty() || !observed.test(candidate.orElseThrow())) return candidate;
                observed(candidate.orElseThrow());
            }
            return Optional.empty();
        }

        void observed(Region region) {
            if (current().filter(region::equals).isEmpty())
                throw new IllegalArgumentException("survey completion changed its requested column");
            index++;
            observations++;
        }

        private List<Region> annulus(int before, int after) {
            int left = (origin.x() - before) >> 4, right = (origin.x() + before) >> 4;
            int front = (origin.z() - before) >> 4, back = (origin.z() + before) >> 4;
            var result = new ArrayList<Region>();
            for (int x = (origin.x() - after) >> 4; x <= (origin.x() + after) >> 4; x++) {
                for (int z = (origin.z() - after) >> 4; z <= (origin.z() + after) >> 4; z++) {
                    if (x >= left && x <= right && z >= front && z <= back) {
                        z = back;
                        continue;
                    }
                    if (bounds.contains(new BlockPosition(x * 16, 0, z * 16))
                            && bounds.contains(new BlockPosition(x * 16 + 15, 0, z * 16 + 15))) result.add(new Region(x, z));
                }
            }
            result.sort(Comparator.comparingInt((Region point) -> Math.abs(point.x() - (origin.x() >> 4))
                    + Math.abs(point.z() - (origin.z() >> 4))).thenComparingInt(Region::x).thenComparingInt(Region::z));
            return List.copyOf(result);
        }
    }

    static final class Survey {
        private final SubjectId home;
        private final FrontierBootstrap bootstrap;
        private final Map<String, Columns> searches = new HashMap<>();
        private final ImmutableInputView<List<SiteUseState.Area>> knownParcels = new ImmutableInputView<>();
        private final FrontierV3ProspectingProgress progress;
        private Map<String, Columns> activeSearches = Map.of();
        private SiteUseState.Kind activeKind;
        private Region requestedRegion;
        private long next;
        private CompletableFuture<FrontierV3NavigationTerrain.Prospect> loading;
        private CompletableFuture<PersistentLandUse.Receipt> saving;

        Survey(FrontierBootstrap bootstrap, SubjectId home, FrontierV3ProspectingProgress progress) {
            this.progress = progress;
            this.home = home;
            this.bootstrap = bootstrap;
        }

        boolean busy() { return loading != null || saving != null; }

        void request(Set<String> interests, SiteUseState.Kind kind, LandUseOwnerState known, long tick,
                FrontierV3ResidentEnvironment environment, Runnable ready) {
            if (busy() || tick < next || bootstrap.ruleset().genesis().natural().isEmpty()) return;
            var active = new HashMap<String, Columns>();
            Columns leastSurveyed = null;
            for (String interest : new TreeSet<>(interests)) {
                var cursor = searches.computeIfAbsent(interest, unused -> {
                    var created = new Columns(bootstrap,
                            io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateSupport.settlement(bootstrap, home));
                    progress.read(home, kind, interest).ifPresent(created::resume);
                    return created;
                });
                // After a restart the cursor starts at home, but the land owner's observations survive.
                // Both the captured tile and this town's prior discovery of the whole parcel are needed.
                // Bound replay even when most of the annulus has already been observed.
                if (cursor.nextUnknown(region -> alreadySurveyed(known, kind, region), 8).isEmpty()) continue;
                active.put(interest, cursor);
                if (leastSurveyed == null || cursor.observations < leastSurveyed.observations) leastSurveyed = cursor;
            }
            if (leastSurveyed == null) return;
            var selected = leastSurveyed.current().orElseThrow();
            var request = environment.prospect(selected, true);
            if (request.isEmpty()) return;
            requestedRegion = selected;
            active.values().removeIf(cursor -> !cursor.current().orElseThrow().equals(selected));
            activeSearches = active;
            activeKind = kind;
            next = tick + environment.geometry().bootstrap().ruleset().cadence().strategicReviewInterval();
            loading = request.orElseThrow();
            loading.whenComplete((value, failure) -> ready.run());
        }

        boolean advance(SiteUseState.Kind kind, java.util.function.Predicate<SurveyedTerrain> useful,
                FrontierV3SecurityOwners.LandHandle land, ActorSystem<?> system, Runnable ready) {
            if (saving != null) {
                if (!saving.isDone()) return false;
                var pending = saving;
                saving = null;
                if (pending.isCompletedExceptionally()) return false;
                var receipt = pending.join();
                land.published(new PersistentLandUse.Projection(receipt.state().rights().revision(), receipt.state()));
                // The land owner has evaluated this observation. A definite refusal (for
                // example a competing parcel or oversized tile) must not pin the survey
                // cursor. Only a missing reply retries the same column.
                observed();
                return receipt.accepted();
            }
            if (loading == null || !loading.isDone()) return false;
            var pending = loading;
            loading = null;
            if (pending.isCompletedExceptionally()) return false;
            var prospect = pending.join();
            if (prospect.terrain().isEmpty()) return false;
            if (!prospect.region().equals(requestedRegion)) throw new IllegalStateException("survey result changed column");
            var terrain = prospect.terrain().filter(useful).orElse(null);
            if (terrain == null) { observed(); return false; }
            var area = area(kind, terrain, prospect.region(), land.state().orElseThrow().rights(), home);
            if (area.isEmpty()) { observed(); return false; }
            saving = AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land.actor, reply ->
                    new PersistentLandUse.Discover(new LandUseOwnerState.Discover(home, area.orElseThrow(), Optional.of(terrain)), reply),
                    Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            saving.whenComplete((value, failure) -> ready.run());
            return false;
        }
        private boolean alreadySurveyed(LandUseOwnerState known, SiteUseState.Kind kind, Region region) {
            var terrain = known.surveys().get(region);
            if (terrain == null) return false;
            var min = new BlockPosition(region.x() * 16, terrain.minY(), region.z() * 16);
            var max = new BlockPosition(min.x() + 15, terrain.maxY() - 1, min.z() + 15);
            var areas = known.rights().areas();
            var local = knownParcels.get(List.of(areas, kind), () -> areas.values().stream()
                    .filter(area -> area.kind() == kind && area.knownBy().contains(home)).toList());
            return local.stream().anyMatch(area -> area.extent().contains(min) && area.extent().contains(max));
        }
        private void observed() {
            activeSearches.forEach((interest, cursor) -> {
                cursor.observed(requestedRegion);
                progress.record(home, activeKind, interest, cursor.progress());
            });
            activeSearches = Map.of();
        }
    }

    private static Optional<SiteUseState.Area> area(SiteUseState.Kind kind, SurveyedTerrain terrain, Region region,
            SiteUseState rights, SubjectId home) {
        int x = region.x() * 16, z = region.z() * 16;
        var column = new BlockVolume(new BlockPosition(x, terrain.minY(), z), new BlockPosition(x + 15, terrain.maxY() - 1, z + 15));
        var prior = rights.areas().values().stream().filter(area -> area.kind() == kind && area.extent().overlaps(column)).findFirst();
        if (prior.isPresent()) {
            var area = prior.orElseThrow();
            var grant = rights.grants().get(area.id());
            if (grant != null && !grant.holder().equals(home)) return Optional.empty();
            if (!area.extent().contains(column.min()) || !area.extent().contains(column.max())) return Optional.empty();
            return Optional.of(new SiteUseState.Area(area.id(), area.kind(), area.extent(), Set.of(home)));
        }
        var id = new SubjectId("natural:scouted-" + kind.name().toLowerCase(Locale.ROOT) + "-" + region.x() + "-" + region.z());
        return Optional.of(new SiteUseState.Area(id, kind, column, Set.of(home)));
    }

    static List<Region> columns(FrontierBootstrap bootstrap, Settlement home) {
        var natural = bootstrap.ruleset().genesis().natural();
        if (natural.isEmpty()) return List.of();
        var survey = natural.orElseThrow();
        int radius = survey.settlementSurveyRadius() + 2 * survey.landParcelChunks() * 16;
        int cx = home.anchor().x() >> 4, cz = home.anchor().z() >> 4;
        var bounds = bootstrap.bounds();
        var known = bootstrap.terrain().surveyedTerrain().orElseThrow().tiles();
        var result = new ArrayList<Region>();
        for (int x = (home.anchor().x() - radius) >> 4; x <= (home.anchor().x() + radius) >> 4; x++) {
            for (int z = (home.anchor().z() - radius) >> 4; z <= (home.anchor().z() + radius) >> 4; z++) {
                if (bounds.contains(new BlockPosition(x * 16, 0, z * 16))
                        && bounds.contains(new BlockPosition(x * 16 + 15, 0, z * 16 + 15)))
                    result.add(new Region(x, z));
            }
        }
        result.sort(Comparator.comparing((Region area) -> known.containsKey(area))
                .thenComparingInt(area -> Math.abs(area.x() - cx) + Math.abs(area.z() - cz))
                .thenComparingInt(Region::x).thenComparingInt(Region::z));
        return List.copyOf(result);
    }
}

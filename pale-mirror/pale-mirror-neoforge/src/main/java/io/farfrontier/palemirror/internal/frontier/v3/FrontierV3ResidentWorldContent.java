package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/** Derived geometry and immutable generation provenance; no engine, domain command or file WAL.
 * Resident authority/resources come from their persistent owners, never this geometry carrier. */
final class FrontierV3ResidentWorldContent {
    private final FrontierBootstrap bootstrap;
    private volatile FrontierWorldState geometry;
    private final RegionalBlockMap<GrayboxCell> fabric;
    private final Map<LevelChunk, Boolean> admitted = new WeakHashMap<>();
    private final LinkedHashSet<BlockPosition> dirty = new LinkedHashSet<>();
    private final Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Seen> seen = new HashMap<>();
    private Iterator<BlockPosition> demandCursor = Collections.emptyIterator();
    private int actorCursor;
    private final Map<SubjectId, Map<SubjectId, ExtractionOwnerState.Source>> miningSources = new HashMap<>();
    private long observedAt = Long.MIN_VALUE;
    private long unloadedDemands, unloadedDirty;
    private int lastCaptured;
    private record Seen(BodyPosition position, java.lang.ref.WeakReference<LevelChunk> chunk) { }
    private static final int MAX_PENDING = 8192;
    private final FrontierV3NavigationTerrain terrain = new FrontierV3NavigationTerrain();

    FrontierV3ResidentWorldContent(FrontierV3WorldGenesis.Prepared genesis, NavigationGeometryState observation) {
        bootstrap = genesis.bootstrap();
        if (!bootstrap.hive().seedNests().isEmpty() || !bootstrap.hive().bioforms().isEmpty())
            throw new IllegalArgumentException("resident-only world cannot declare an active hive");
        geometry = FrontierWorldState.initial(bootstrap, genesis.forest());
        var catalog = observation;
        if (bootstrap.terrain().surveyedTerrain().isPresent())
            catalog = registerSurveyDefinitions(catalog, bootstrap.terrain().surveyedTerrain().orElseThrow().data());
        for (var survey : observation.surveys().values()) catalog = registerSurveyDefinitions(catalog, survey);
        if (!catalog.equals(NavigationGeometryState.empty()))
            geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(catalog));
        fabric = RegionalBlockMap.copyOf(FrontierGrayboxPlan.compileInitialSettlementFabric(bootstrap).cells());
    }
    /** Blueprint overlays reconstruct future blocks by state, even with no loaded chunks.
     * Ask the native declaration reader for those states; a shape observed only at
     * one position cannot become a global rule. Existing explicit unknowns win. */
    private static NavigationGeometryState registerSurveyDefinitions(NavigationGeometryState prior, SurveyedTerrain survey) {
        var definitions = prior.definitions();
        if (definitions.size() == NavigationGeometryState.MAX_DEFINITIONS || definitions.keySet().containsAll(survey.states()))
            return prior;
        var expanded = new HashMap<>(definitions);
        for (var cell : survey.palette()) {
            var descriptor = cell.observedState().orElse(null);
            if (descriptor == null || expanded.containsKey(descriptor)) continue;
            var nativeState = FrontierV3BlockStates.resolve(descriptor);
            var declaration = FrontierV3NavigationShapes.declared(nativeState, new BlockPosition(0, 64, 0),
                    survey.maxY() - survey.minY(), survey.minY());
            expanded.put(descriptor, declaration);
            if (expanded.size() == NavigationGeometryState.MAX_DEFINITIONS) break;
        }
        return new NavigationGeometryState(Math.incrementExact(prior.revision()), prior.cells(), expanded, prior.surveys(), prior.passages());
    }

    private static NavigationGeometryState addSurvey(NavigationGeometryState prior, SurveyedTerrain survey) {
        return registerSurveyDefinitions(prior.surveyed(survey), survey);
    }
    FrontierWorldState geometry() { return geometry; }
    Optional<java.util.concurrent.CompletableFuture<FrontierV3NavigationTerrain.Prospect>> prospect(Region region, boolean ground) {
        return terrain.prospect(region, ground);
    }
    Optional<java.util.concurrent.CompletableFuture<FrontierV3NavigationTerrain.Prospect>> geometry(Region region, Set<BlockPosition> points) {
        return terrain.geometry(region, points);
    }
    void learnPassage(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea passage) {
        if (!bootstrap.bounds().contains(passage.attemptedFrom().support()) || !bootstrap.bounds().contains(passage.attemptedTo().support()))
            throw new IllegalArgumentException("learned local passage leaves the registered world");
        var before = geometry.navigationGeometry(); var next = before.learn(passage);
        if (next != before) geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(next));
    }
    private Map<Region, io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> projectedSurveys = Map.of();
    void projectLand(FrontierV3SecurityOwners.Bindings bindings, FrontierV3ResidentEnvironment environment) {
        var surveys = bindings.landSurveys();
        if (projectedSurveys.equals(surveys)) return;
        var previous = geometry.navigationGeometry();
        var next = previous;
        var added = new HashSet<Region>();
        for (var entry : surveys.entrySet()) {
            if (!projectedSurveys.containsKey(entry.getKey())) {
                next = addSurvey(next, entry.getValue());
                added.addAll(entry.getValue().tiles().keySet());
            }
        }
        projectedSurveys = surveys;
        if (next == previous) return;
        geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(next));
        FrontierV3ResidentNavigation.coverageObserved(environment, added);
    }
    /** Derived spatial data only. Keep real source rights consistent with the
     * represented declarations, without importing household jobs or authority. */
    Set<BlockPosition> unprojectedMiningSupports(ExtractionOwnerState state) {
        var projected = miningSources.getOrDefault(state.owner().subject(), Map.of());
        var result = new HashSet<BlockPosition>();
        for (var source : state.sources().values()) {
            var prior = Optional.ofNullable(projected.get(source.deposit().site().id())).map(ExtractionOwnerState.Source::deposit);
            result.addAll(MiningSurface.unprojectedSupports(prior, source.deposit()));
        }
        return Set.copyOf(result);
    }
    void projectMining(FrontierV3SecurityOwners.Bindings bindings, FrontierV3ResidentEnvironment environment) {
        var land = bindings.land().flatMap(FrontierV3SecurityOwners.LandHandle::state).orElse(null); if (land == null) return;
        var deposits = geometry.extractionSites().deposits(); var changed = new HashSet<BlockPosition>();
        var blocked = new HashSet<BlockPosition>(); var seenSources = new HashMap<SubjectId, Map<SubjectId, ExtractionOwnerState.Source>>();
        for (var handle : bindings.extractions().values()) {
            var state = handle.state().orElse(null); if (state == null || miningSources.get(handle.owner.subject()) == state.sources()) continue;
            for (var source : state.sources().values()) {
                var before = deposits.get(source.deposit().site().id());
                if (!source.deposit().equals(before)) {
                    if (!land.rights().operations().getOrDefault(source.operation(), Set.of()).equals(source.grants()))
                        return; // The land publication may follow the source reply; retain the previous spatial view until it arrives.
                    if (before != null) changed.addAll(MiningSurface.footprint(before));
                    changed.addAll(MiningSurface.footprint(source.deposit()));
                    deposits = ImmutableLookupMap.withEntry(deposits, source.deposit().site().id(), source.deposit());
                }
                source.surface().ifPresent(surface -> blocked.addAll(surface.blocked()));
            }
            seenSources.put(handle.owner.subject(), state.sources());
        }
        // Retain revoked baseline facts. A source capture/load change alone does
        // not invalidate routes; paid depletion or foreign geometry does.
        var sites = geometry.extractionSites(); var exclusions = sites.geologicalExclusions().invalidate(blocked);
        if (deposits == sites.deposits() && exclusions == sites.geologicalExclusions()) {
            miningSources.putAll(seenSources);
            if (!seenSources.isEmpty()) bindings.miningSupportChanged();
            return;
        }
        var next = new ExtractionSiteState(deposits, Map.of(), 1, exclusions, sites.geology(), sites.knowledge());
        var operations = new HashMap<>(geometry.siteUses().operations());
        for (var deposit : deposits.values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, deposit.site().id());
            var rights = land.rights().operations().get(operation);
            if (rights == null) throw new IllegalStateException("projected mine lost its operating right");
            operations.put(operation, rights);
        }
        var grants = new HashMap<SubjectId, SiteUseState.Grant>(); operations.values().forEach(rights -> rights.forEach(grant -> {
            if (!grant.equals(land.rights().grants().get(grant.area()))) throw new IllegalStateException("projected geometry retained an obsolete land grant");
            grants.put(grant.area(), grant);
        }));
        var rights = new SiteUseState(land.rights().revision(), land.rights().areas(), grants, operations);
        var nav = geometry.navigationGeometry();
        var publication = new NavigationGeometryState(Math.incrementExact(nav.revision()), nav.cells(), nav.definitions(), nav.surveys(), nav.passages());
        geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().siteUses(rights).extractionSites(next).navigationGeometry(publication));
        miningSources.putAll(seenSources);
        bindings.miningSupportChanged();
        changed.addAll(blocked);
        if (!changed.isEmpty()) FrontierV3ResidentNavigation.geometryObserved(environment, changed);
    }
    void observe(ServerLevel level, Collection<FrontierV3ResidentOwners.ResidentHandle> residents, FrontierV3ResidentEnvironment environment) {
        // Ready callbacks reuse this native tick's observation allowance.
        if (observedAt == level.getGameTime()) return;
        observedAt = level.getGameTime();
        var demands = FrontierV3ResidentNavigation.knowledgeDemands(environment);
        var optionalSurveys = FrontierV3ResidentNavigation.optionalKnowledgeDemands(environment);
        terrain.advance(level, environment, demands, optionalSurveys,
                FrontierV3ResidentNavigation.liveKnowledgeConsumers(environment),
                region -> FrontierV3ResidentNavigation.knowledgeConsumers(environment, region),
                this::needsTerrainSurvey,
                column -> presentationReady(level, column), survey -> {
                    // Admission checked this exact complete column against the
                    // immutable bounds. Do not rescan every prior atlas/cell here.
                    var next = addSurvey(geometry.navigationGeometry(), survey);
                    geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(next));
                    FrontierV3ResidentNavigation.coverageObserved(environment, survey.tiles().keySet());
                    var region = survey.tiles().keySet().iterator().next();
                    var changed = java.util.stream.Stream.concat(demands.stream(), optionalSurveys.stream())
                            .filter(p -> p.x() >> 4 == region.x() && p.z() >> 4 == region.z())
                            .collect(java.util.stream.Collectors.toSet());
                    FrontierV3ResidentNavigation.shortcutGeometryObserved(changed);
                    FrontierV3ResidentNavigation.geometryObserved(environment, changed);
                }, this::enqueue);
        if (!demandCursor.hasNext()) demandCursor = java.util.stream.Stream.concat(demands.stream(), optionalSurveys.stream()).iterator();
        for (int i = 0; i < 125 && demandCursor.hasNext() && dirty.size() < MAX_PENDING; i++) {
            var point = demandCursor.next();
            // A coarse sample addresses a whole missing column. Observing its
            // single representative cell first would invalidate the dependency
            // and cancel the full-column snapshot before it can publish.
            if (needsTerrainSurvey(new Region(point.x() >> 4, point.z() >> 4))) continue;
            // The planner retains the missing fact. An unavailable native column
            // must not occupy the observation window and starve a loaded body.
            if (level.getChunkSource().getChunkNow(point.x() >> 4, point.z() >> 4) != null) enqueue(point);
            else unloadedDemands++;
        }
        var roster = List.copyOf(residents);
        for (int i = 0; i < Math.min(8, roster.size()); i++) {
            actorCursor = Math.floorMod(actorCursor, roster.size()); var resident = roster.get(actorCursor++);
            var body = resident.bodyView().map(value -> value.state().body()).orElse(null); if (body == null) continue;
            var position = body.location().body();
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), resident.declaration().id()));
            if (entity instanceof net.minecraft.world.entity.Mob mob && mob.isAlive()
                    && FrontierV3ActorBodyRecognition.recorded(level, body, mob)) {
                var p = mob.blockPosition(); position = new BodyPosition(p.getX(), p.getY(), p.getZ());
            }
            var chunk = level.getChunkSource().getChunkNow(position.x() >> 4, position.z() >> 4);
            var prior = seen.get(resident.declaration().id());
            if (chunk == null || prior != null && prior.position().equals(position) && prior.chunk().get() == chunk) continue;
            int radius = Math.max(2, body.location().navigationProfile().footprintRadius() + 1);
            int top = body.location().navigationProfile().bodyLayers() + 1;
            if (dirty.size() + (radius * 2 + 1) * (radius * 2 + 1) * (top + 3) > MAX_PENDING) break;
            for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) for (int y = -2; y <= top; y++)
                enqueue(new BlockPosition(position.x() + x, position.y() + y, position.z() + z));
            seen.put(resident.declaration().id(), new Seen(position, new java.lang.ref.WeakReference<>(chunk)));
        }
        var batch = dirty.stream().limit(FrontierV3NavigationObservation.BATCH_SIZE).toList();
        for (var p : batch) {
            dirty.remove(p);
            if (level.getChunkSource().getChunkNow(p.x() >> 4, p.z() >> 4) != null) dirty.add(p);
            else unloadedDirty++; // Later load/body observation or retained demand re-enqueues it.
        }
        var observations = FrontierV3NavigationObservation.captureAvailable(batch,
                p -> level.getChunkSource().getChunkNow(p.x() >> 4, p.z() >> 4) != null,
                p -> presentationReady(level, new ChunkPos(p.x() >> 4, p.z() >> 4)), p -> FrontierV3NavigationShapes.capture(level, p));
        lastCaptured = observations.size();
        if (observations.isEmpty()) return;
        publish(environment, observations); dirty.removeAll(observations.keySet());
        if (!optionalSurveys.isEmpty()) {
            var confirmed = new HashSet<BlockPosition>();
            for (var marker : optionalSurveys) {
                var observation = observations.get(marker);
                if (observation != null && observation.cell().isPresent()) confirmed.add(marker);
            }
            FrontierV3ResidentNavigation.shortcutGeometryObserved(confirmed);
        }
        terrain.observed(observations.keySet());
    }
    Map<String, Object> diagnostic() {
        return Map.of("pendingCells", dirty.size(), "unloadedDemandsSkipped", unloadedDemands,
                "unloadedDirtyReleased", unloadedDirty, "lastCaptured", lastCaptured, "terrain", terrain.diagnostic(),
                "surveyedColumns", geometry.navigationGeometry().surveys().size(), "economicSurveyedColumns", projectedSurveys.size());
    }
    private void enqueue(BlockPosition position) { if (bootstrap.bounds().contains(position) && dirty.size() < MAX_PENDING) dirty.add(position); }
    private boolean needsTerrainSurvey(Region region) {
        return !geometry.navigationGeometry().surveys().containsKey(region)
                && bootstrap.terrain().surveyedTerrain().map(value -> !value.tiles().containsKey(region)).orElse(false);
    }
    void changed(FrontierV3ResidentEnvironment environment, BlockPos position) {
        terrain.changed(position.getX(), position.getZ());
        var unknown = new LinkedHashMap<BlockPosition, NavigationObservation>();
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            var p = new BlockPosition(position.getX() + x, position.getY() + y, position.getZ() + z);
            if (bootstrap.bounds().contains(p)) { enqueue(p); unknown.put(p, NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)); }
        }
        if (!unknown.isEmpty()) publish(environment, unknown);
    }
    void close() { terrain.close(); }
    private void publish(FrontierV3ResidentEnvironment environment, Map<BlockPosition, NavigationObservation> observations) {
        var before = geometry.navigationGeometry(); var after = before.observe(before.revision(), observations);
        var unsupported = new HashMap<BlockPosition, NavigationObservation.Kind>();
        observations.forEach((point, observation) -> {
            if (!observation.kind().retryable()) unsupported.put(point, observation.kind());
        });
        // Close an impossible knowledge wait before ordinary invalidation removes
        // its identity. A limitation is not collision evidence or NO_PATH.
        if (!unsupported.isEmpty()) FrontierV3ResidentNavigation.geometryUnavailable(environment, unsupported);
        if (after != before) {
            geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(after));
            FrontierV3ResidentNavigation.geometryObserved(environment, observations.keySet());
        } else {
            var confirmed = observations.entrySet().stream().filter(entry -> entry.getValue().cell().isPresent())
                    .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
            if (!confirmed.isEmpty()) FrontierV3ResidentNavigation.geometryObserved(environment, confirmed);
        }
    }
    /** Receipt validation is independent of subsequent player block changes. Never force-load. */
    boolean presentationReady(ServerLevel level, ChunkPos column) {
        var chunk = level.getChunkSource().getChunkNow(column.x, column.z);
        if (chunk == null) return false;
        if (admitted.containsKey(chunk)) return true;
        var expected = fabric.in(new Region(column.x, column.z));
        if (!expected.isEmpty()) {
            var receipt = FrontierV3GeneratedStructures.loaded(level, new BlockPos(column.getMinBlockX(), 0, column.getMinBlockZ())).orElse(null);
            if (receipt == null) return false;
            FrontierV3GenerationConfiguration.require(bootstrap, receipt.seed(), receipt.configuration());
            if (receipt.cells().size() != expected.size() || expected.entrySet().stream().anyMatch(entry -> {
                var p = entry.getKey(); return !entry.getValue().equals(receipt.cells().get(new BlockPos(p.x(), p.y(), p.z())));
            })) throw new IllegalStateException("generated settlement fabric differs from its declared genesis");
        }
        admitted.put(chunk, Boolean.TRUE); return true;
    }
}

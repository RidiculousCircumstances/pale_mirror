package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.Map;

/** Crop adapter to territorial conditions; no inventory, scheduling or physical mutation authority. */
public final class FieldAgronomy {
    private interface Policy {
        int yield(FrontierBootstrap bootstrap,ResourceSiteKind crop,BlockPosition position);
        int growthPeriods(FrontierBootstrap bootstrap,BlockPosition position);
        int maximumYield(FrontierBootstrap bootstrap,ResourceSiteKind crop);
        boolean economicEnvironmentKnown(FrontierBootstrap bootstrap);
    }
    private static final java.util.Map<FieldBalance.AgronomySource,Policy> POLICIES=java.util.Map.of(
            FieldBalance.AgronomySource.LEGACY_TERRITORY,new Policy() {
                public int yield(FrontierBootstrap b,ResourceSiteKind crop,BlockPosition p) {return b.ruleset().fields().agriculture().map(r->r.yield(crop.resourceKind(),p.x(),p.z())).orElse(1);}
                public int growthPeriods(FrontierBootstrap b,BlockPosition p) {return b.ruleset().fields().agriculture().map(r->r.environmentAt(p.x(),p.z()).growthPeriods()).orElse(1);}
                public int maximumYield(FrontierBootstrap b,ResourceSiteKind crop) {
                    return b.ruleset().fields().agriculture().map(r->r.biomes().keySet().stream()
                            .mapToInt(biome->r.yieldInBiome(crop.resourceKind(),biome)).max().orElseThrow()).orElse(1);
                }
                public boolean economicEnvironmentKnown(FrontierBootstrap b) {return b.ruleset().fields().agriculture().isPresent();}
            },
            FieldBalance.AgronomySource.SURVEYED_RAINFED,new Policy() {
                private java.util.Optional<io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate> climate(FrontierBootstrap b,BlockPosition crop) {
                    return b.terrain().surveyedTerrain().orElseThrow(()->new IllegalArgumentException("rain-fed agronomy requires an owned native survey"))
                            .climateAt(new SurfaceAnchor(crop.offset(0,-1,0)));
                }
                public int yield(FrontierBootstrap b,ResourceSiteKind crop,BlockPosition p) {
                    var rules=b.ruleset().fields().rainfed().orElseThrow();int yield=rules.yield(crop);
                    return climate(b,p).filter(rules::suitable).map(ignored->yield).orElse(0);
                }
                public int growthPeriods(FrontierBootstrap b,BlockPosition p) {
                    return b.ruleset().fields().rainfed().orElseThrow().growthPeriods(climate(b,p).orElseThrow(()->new IllegalArgumentException("crop climate is unknown")));
                }
                public int maximumYield(FrontierBootstrap b,ResourceSiteKind crop) {return b.ruleset().fields().rainfed().orElseThrow().yield(crop);}
                public boolean economicEnvironmentKnown(FrontierBootstrap b) {return b.terrain().surveyedTerrain().isPresent();}
            });
    static {
        if(!POLICIES.keySet().equals(java.util.EnumSet.allOf(FieldBalance.AgronomySource.class)))throw new ExceptionInInitializerError("incomplete agronomy owners");
    }
    private FieldAgronomy() { }
    private static Policy policy(FrontierBootstrap bootstrap) {return POLICIES.get(bootstrap.ruleset().fields().agronomySource());}
    public static boolean supportsEconomicPlanning(FrontierBootstrap bootstrap) {return policy(bootstrap).economicEnvironmentKnown(bootstrap);}
    public static int yield(FrontierBootstrap bootstrap, BlockPosition crop) {return FieldAgronomy.yield(bootstrap,ResourceSiteKind.WHEAT_FIELD,crop);}
    public static int yield(FrontierBootstrap bootstrap,ResourceSiteKind kind,BlockPosition crop) {return policy(bootstrap).yield(bootstrap,kind,crop);}
    public static int growthPeriods(FrontierBootstrap bootstrap,BlockPosition crop) {return policy(bootstrap).growthPeriods(bootstrap,crop);}
    public static boolean admitsProspectedLand(FrontierBootstrap bootstrap, SurveyedTerrain survey) {
        var rainfed = bootstrap.ruleset().fields().rainfed();
        if (rainfed.isEmpty()) return false;
        var start = survey.tiles().keySet().iterator().next();
        for (int x = start.x() * 16; x < start.x() * 16 + 16; x++) {
            for (int z = start.z() * 16; z < start.z() * 16 + 16; z++) {
                var ground = survey.groundAt(x, z);
                if (ground.isEmpty()) continue;
                var support = new BlockPosition(x, ground.getAsInt(), z);
                if (survey.climateAt(new SurfaceAnchor(support)).filter(rainfed.orElseThrow()::suitable).isPresent()
                        && survey.cellAt(support).flatMap(cell -> cell.observedState())
                            .filter(state -> ResourceFieldCycle.Soil.fromBlock(state.kind()) != null).isPresent()
                        && survey.cellAt(support.offset(0, 1, 0)).flatMap(cell -> cell.observedState())
                            .filter(state -> state.kind().equals("minecraft:air")).isPresent()) return true;
            }
        }
        return false;
    }
    public static int yield(FrontierBootstrap bootstrap, ResourceSiteKind kind, BlockPosition crop, Map<Region, SurveyedTerrain> surveys) {
        var tile = surveys.get(new Region(crop.x() >> 4, crop.z() >> 4));
        if (tile == null || bootstrap.ruleset().fields().agronomySource() != FieldBalance.AgronomySource.SURVEYED_RAINFED)
            return FieldAgronomy.yield(bootstrap, kind, crop);
        var rules = bootstrap.ruleset().fields().rainfed().orElseThrow();
        return tile.climateAt(new SurfaceAnchor(crop.offset(0, -1, 0)))
                .map(climate -> rules.suitable(climate) ? rules.yield(kind) : 0)
                .orElseGet(() -> FieldAgronomy.yield(bootstrap, kind, crop));
    }
    public static int growthPeriods(FrontierBootstrap bootstrap, BlockPosition crop, Map<Region, SurveyedTerrain> surveys) {
        var tile = surveys.get(new Region(crop.x() >> 4, crop.z() >> 4));
        if (tile == null || bootstrap.ruleset().fields().agronomySource() != FieldBalance.AgronomySource.SURVEYED_RAINFED)
            return growthPeriods(bootstrap, crop);
        var rules = bootstrap.ruleset().fields().rainfed().orElseThrow();
        return tile.climateAt(new SurfaceAnchor(crop.offset(0, -1, 0)))
                .map(rules::growthPeriods).orElseGet(() -> growthPeriods(bootstrap, crop));
    }
    public static int maximumYield(FrontierBootstrap bootstrap) {return maximumYield(bootstrap,ResourceSiteKind.WHEAT_FIELD);}
    public static int maximumYield(FrontierBootstrap bootstrap,ResourceSiteKind kind) {return policy(bootstrap).maximumYield(bootstrap,kind);}
    /** Count all crossed environmental stage boundaries when owner signals coalesce. */
    public static long growthStagesBetween(FrontierBootstrap bootstrap, BlockPosition crop, long afterTick, long throughTick) {
        return growthStagesBetween(bootstrap, crop, afterTick, throughTick, Map.of());
    }
    public static long growthStagesBetween(FrontierBootstrap bootstrap, BlockPosition crop, long afterTick, long throughTick,
            Map<Region, SurveyedTerrain> surveys) {
        if (afterTick < 0 || throughTick < afterTick) throw new IllegalArgumentException("invalid plant clock interval");
        if (bootstrap.ruleset().fields().agronomySource()==FieldBalance.AgronomySource.SURVEYED_RAINFED
                && FieldAgronomy.yield(bootstrap,ResourceSiteKind.WHEAT_FIELD,crop,surveys)<=0) return 0;
        long period = Math.multiplyExact(bootstrap.ruleset().cadence().resourceGrowthStageInterval(), growthPeriods(bootstrap, crop, surveys));
        return Math.floorDiv(throughTick, period) - Math.floorDiv(afterTick, period);
    }
    public static ResourceFieldCycle grow(FrontierWorldState state, ResourceFieldCycle cycle, long atTick) {
        long interval = state.bootstrap().ruleset().cadence().resourceGrowthStageInterval();
        return cycle.advanceGrowthStage(state.resourceSites().growthProtectedCells(cycle.siteId()),
                cell -> Math.floorDiv(atTick, interval) % growthPeriods(state.bootstrap(), cell.crop()) == 0);
    }
    public static long fullGrowthTicks(FrontierBootstrap bootstrap, ResourceFieldLayout layout) {
        int longest = layout.cells().stream().mapToInt(cell -> growthPeriods(bootstrap, cell.crop())).max().orElseThrow();
        return Math.multiplyExact(Math.multiplyExact(longest, ResourceSiteLifecycle.MATURE_STAGE),
                bootstrap.ruleset().cadence().resourceGrowthStageInterval());
    }
    public static long expectedYield(FrontierBootstrap bootstrap, ResourceFieldCycle cycle) {
        return expectedYield(bootstrap, ResourceSiteKind.WHEAT_FIELD, cycle);
    }
    public static long expectedYield(FrontierBootstrap bootstrap, ResourceSiteKind kind, ResourceFieldCycle cycle) {
        return cycle.layout().cells().stream().filter(cell -> {
            var soil = cycle.cell(cell.id()).soil();
            return soil.cultivable();
        }).mapToLong(cell -> FieldAgronomy.yield(bootstrap, kind, cell.crop())).sum();
    }
}

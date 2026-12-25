package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;

/** Synthetic input for the surveyed ruleset. Never a receipt from an actual game world. */
final class AuthoredTerrain {
    private AuthoredTerrain() { }

    static FrontierBootstrap plain(FrontierRuleset profile, boolean timber) {
        return plain(profile, timber, 0);
    }

    static FrontierBootstrap plain(FrontierRuleset profile, boolean timber, int settlement) {
        var id = new WorldId(settlement == 0 ? "offline:authored-plain" : "offline:isolated-plain-" + settlement);
        var policy = profile.genesis().natural().orElseThrow();
        var geography = profile.worldLayout();
        if (settlement < 0 || settlement >= geography.settlements().size())
            throw new IllegalArgumentException("unknown workshop settlement");
        var site = geography.settlements().get(settlement);
        var regions = new TreeMap<Region, SurveyedTerrain.Tile>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
        int[] offsets = new int[257];
        short[] limits = new short[768], states = new short[768], surface = new short[256];
        for (int column = 0; column < 256; column++) {
            int base = 3 * column;
            offsets[column] = base;
            limits[base] = 63;
            limits[base + 1] = 64;
            limits[base + 2] = 320;
            states[base + 1] = 1;
            states[base + 2] = 2;
            surface[column] = 63;
        }
        offsets[256] = limits.length;
        var tile = new SurveyedTerrain.Tile(55, 320, offsets, limits, states, surface, new short[256]);
        for (var region : NaturalPreparationAreas.compile(geography.bounds(), geography.settlements(), profile.genesis().hiveAnchors(), policy))
            regions.put(region, tile);
        var face = site.offset(12, 0, 0);
        var quarry = new Region(face.x() >> 4, face.z() >> 4);
        var bed = states.clone();
        int support = ((face.x() & 15) * 16 + (face.z() & 15)) * 3;
        bed[support] = 1;
        bed[support + 1] = 0;
        regions.put(quarry, new SurveyedTerrain.Tile(55, 320, offsets, limits, bed, surface, new short[256]));
        var source = profile.extraction().source().before();
        var palette = new ArrayList<>(List.of(
                new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState(source.kind(), source.properties()))),
                new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:dirt", Map.of()))),
                new NavigationCell(NavigationShape.EMPTY, true, Optional.of(new NavigationBlockState("minecraft:air", Map.of())))));
        if (timber) {
            var oak = WorkshopGrove.TRUNK;
            palette.add(new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState(oak.kind(), oak.properties()))));
            var root = WorkshopGrove.origin(site);
            var key = new Region(root.x() >> 4, root.z() >> 4);
            var localStates = regions.get(key).cells();
            int column = (root.x() & 15) * 16 + (root.z() & 15);
            int[] starts = offsets.clone();
            for (int i = column + 1; i < starts.length; i++) starts[i]++;
            short[] ends = new short[limits.length + 1], indices = new short[limits.length + 1];
            int split = offsets[column] + 2;
            System.arraycopy(limits, 0, ends, 0, split);
            System.arraycopy(localStates, 0, indices, 0, split);
            ends[split] = (short) (64 + WorkshopGrove.HEIGHT);
            indices[split] = 3;
            System.arraycopy(limits, split, ends, split + 1, limits.length - split);
            System.arraycopy(localStates, split, indices, split + 1, states.length - split);
            regions.put(key, new SurveyedTerrain.Tile(55, 320, starts, ends, indices, surface, new short[256]));
        }
        var climate = new SurfaceClimate("minecraft:plains", 800, 400, true, false);
        var terrain = new SurveyedTerrain(-64, 320, palette, List.of(climate), regions);
        var survey = new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, id, policy.seed(), terrain.sha256(), terrain);
        return FrontierBootstrapper.create(id, policy.seed(), profile, TerrainSurfacePlan.surveyed(survey));
    }
}

package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable, fresh-world-only v3 bootstrap manifest. */
public record FrontierBootstrap(WorldId worldId, long seed, WorldBounds bounds, List<Settlement> settlements, Hive hive, FrontierRuleset ruleset,
                                TerrainSurfacePlan terrain, Map<SubjectId, ResourceFieldLayout> initialFieldLayouts,
                                Set<SubjectId> independentlyOwnedResidents) {
    public FrontierBootstrap(WorldId worldId, long seed, WorldBounds bounds, List<Settlement> settlements, Hive hive,
            FrontierRuleset ruleset, TerrainSurfacePlan terrain, Map<SubjectId, ResourceFieldLayout> initialFieldLayouts) {
        this(worldId, seed, bounds, settlements, hive, ruleset, terrain, initialFieldLayouts, Set.of());
    }
    public FrontierBootstrap(WorldId worldId, long seed, WorldBounds bounds, List<Settlement> settlements, Hive hive) {
        this(worldId, seed, bounds, settlements, hive, FrontierRulesets.production(), TerrainSurfacePlan.uniform(63));
    }
    public FrontierBootstrap(WorldId worldId, long seed, WorldBounds bounds, List<Settlement> settlements, Hive hive, FrontierRuleset ruleset) {
        this(worldId, seed, bounds, settlements, hive, ruleset, TerrainSurfacePlan.uniform(63));
    }
    public FrontierBootstrap(WorldId worldId, long seed, WorldBounds bounds, List<Settlement> settlements, Hive hive,
                             FrontierRuleset ruleset, TerrainSurfacePlan terrain) {
        this(worldId, seed, bounds, settlements, hive, ruleset, terrain, Map.of());
    }
    public FrontierBootstrap {
        Objects.requireNonNull(worldId, "world id");
        Objects.requireNonNull(bounds, "bounds");
        settlements = List.copyOf(settlements);
        Objects.requireNonNull(hive, "hive");
        ruleset = Objects.requireNonNull(ruleset, "ruleset");
        terrain = Objects.requireNonNull(terrain, "terrain surface plan");
        if(terrain.preparation()!=ruleset.genesis().sitePreparation())throw new IllegalArgumentException("bootstrap terrain has foreign site preparation permission");
        initialFieldLayouts = Map.copyOf(Objects.requireNonNull(initialFieldLayouts, "initial field layouts"));
        independentlyOwnedResidents = Set.copyOf(Objects.requireNonNull(independentlyOwnedResidents));
        var declaredResidents = settlements.stream().flatMap(home -> home.residents().stream()).map(Resident::id)
                .collect(java.util.stream.Collectors.toSet());
        if (!declaredResidents.containsAll(independentlyOwnedResidents))
            throw new IllegalArgumentException("independent resident owner must name an exact genesis resident");
        if (initialFieldLayouts.size() > Math.multiplyExact(settlements.size(), ruleset.fields().crops().size()))
            throw new IllegalArgumentException("initial field layout manifest exceeds settlement count");
        for (var entry : initialFieldLayouts.entrySet()) {
            if (!entry.getKey().value().startsWith("site:") || entry.getValue().revision() != 1)
                throw new IllegalArgumentException("initial field layout requires an exact site and first revision");
        }
        if (bounds.width() != ruleset.worldLayout().bounds().width() || bounds.depth() != ruleset.worldLayout().bounds().depth())
            throw new IllegalArgumentException("bootstrap bounds disagree with declared world layout");
        if (settlements.size() != ruleset.worldLayout().settlements().size())
            throw new IllegalArgumentException("bootstrap cardinality differs from its declared world layout");
        Set<SubjectId> ids = new HashSet<>();
        for (Settlement settlement : settlements) {
            if (!bounds.contains(settlement.anchor())) throw new IllegalArgumentException("settlement anchor is outside frontier bounds");
            add(ids, settlement.id());
            settlement.residents().forEach(resident -> { add(ids, resident.id()); require(bounds, resident.home()); });
            settlement.structures().forEach(structure -> { add(ids, structure.id()); require(bounds, structure.anchor()); });
        }
        add(ids, hive.id());
        hive.seedNests().forEach(nest -> { add(ids, nest.id()); require(bounds, nest.anchor()); });
        hive.organs().forEach(organ -> { add(ids, organ.id()); require(bounds, organ.anchor()); });
        hive.bioforms().forEach(bioform -> { add(ids, bioform.id()); require(bounds, bioform.position()); });
        if(terrain.surveyedTerrain().isPresent() && ruleset.worldLayout().terrain()==FrontierWorldLayout.Terrain.RELIEF)
            throw new IllegalArgumentException("surveyed natural terrain cannot inherit synthetic relief");
        terrain.surveyedTerrain().ifPresent(survey -> survey.requireWorld(worldId,seed));
        var naturalPreparation=ruleset.genesis().natural();
        if(naturalPreparation.isPresent() && (naturalPreparation.orElseThrow().seed()!=seed || terrain.surveyedTerrain().isEmpty()))
            throw new IllegalArgumentException("natural bootstrap requires its exact seed and owned survey");
        terrain.surveyedTerrain().ifPresent(survey -> survey.tiles().keySet().forEach(region -> {
            require(bounds,new BlockPosition(Math.multiplyExact(region.x(),16),0,Math.multiplyExact(region.z(),16)));
            require(bounds,new BlockPosition(Math.addExact(Math.multiplyExact(region.x(),16),15),0,
                    Math.addExact(Math.multiplyExact(region.z(),16),15)));
        }));
        TerrainSurfacePlan surfacePlan = terrain;
        surfacePlan.surveyedSupportY().keySet().forEach(column -> require(bounds,
                new BlockPosition(column.x(), surfacePlan.baselineSupportY(), column.z())));
    }

    public int residentCount() { return settlements.stream().mapToInt(settlement -> settlement.residents().size()).sum(); }
    public int bioformCount() { return hive.bioforms().size(); }
    public boolean independentResidentLife() { return independentlyOwnedResidents.size() == residentCount(); }
    /** Immutable owner assignment, never a copy of another owner's current facts. */
    public FrontierBootstrap withIndependentResidents(Set<SubjectId> residents) {
        return new FrontierBootstrap(worldId, seed, bounds, settlements, hive, ruleset, terrain, initialFieldLayouts, residents);
    }
    public List<Resident> legacyResidents(Settlement settlement) {
        return settlement.residents().stream().filter(resident -> !independentlyOwnedResidents.contains(resident.id())).toList();
    }
    /** These initial home slots belong to the independent owner, including while it is unavailable. */
    public int independentHomeReservations(SubjectId settlement) {
        return settlements.stream().filter(home -> home.id().equals(settlement)).flatMap(home -> home.residents().stream())
                .map(Resident::id).filter(independentlyOwnedResidents::contains).mapToInt(ignored -> 1).sum();
    }

    /** Stable digest for golden tests and bootstrap diagnostics, independent of collection iteration. */
    public String canonicalSha256() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalText().getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", impossible);
        }
    }

    private String canonicalText() {
        StringBuilder text = new StringBuilder(worldId.value()).append('|').append(seed).append('|')
                .append(bounds.minX()).append(',').append(bounds.minZ()).append(',').append(bounds.width()).append(',').append(bounds.depth())
                .append('|').append(ruleset.id()).append(':').append(ruleset.schemaVersion()).append(':').append(ruleset.contentSha256())
                .append('|').append(terrain.canonicalText());
        for (Settlement settlement : settlements) {
            append(text, settlement.id(), settlement.anchor());
            text.append('|').append(settlement.displayName());
            text.append('|').append(java.util.Base64.getEncoder().encodeToString(SettlementLayoutFormat.encode(new SettlementLayoutPlanner.Result(settlement.structures(),settlement.layout()))));
            settlement.residents().forEach(resident -> { append(text, resident.id(), resident.home()); text.append(':').append(resident.role()); });
            settlement.structures().forEach(structure -> { append(text, structure.id(), structure.anchor()); text.append(':').append(structure.kind()).append(':').append(structure.facing())
                    .append(':').append(structure.building().style().value())
                    .append(':').append(structure.building().template().value()).append(':').append(structure.building().sha256()); });
        }
        text.append('|').append(hive.id().value());
        hive.seedNests().forEach(nest -> append(text, nest.id(), nest.anchor()));
        hive.organs().forEach(organ -> {
            append(text, organ.id(), organ.anchor());
            text.append(':').append(organ.nestId().value()).append(':').append(organ.kind());
            organ.containerId().ifPresent(container -> text.append(':').append(container.value()));
        });
        hive.bioforms().forEach(bioform -> { append(text, bioform.id(), bioform.position()); text.append(':').append(bioform.nestId().value())
                .append(':').append(bioform.chassis()).append(':').append(bioform.mutations()).append(':').append(bioform.assignment()); });
        initialFieldLayouts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                text.append("|field:").append(entry.getKey().value()).append(':').append(entry.getValue().fingerprint()));
        independentlyOwnedResidents.stream().sorted().forEach(id -> text.append("|independent-resident:").append(id.value()));
        return text.toString();
    }

    private static void append(StringBuilder text, SubjectId id, BlockPosition position) {
        text.append('|').append(id.value()).append('@').append(position.x()).append(',').append(position.y()).append(',').append(position.z());
    }
    private static void add(Set<SubjectId> ids, SubjectId id) { if (!ids.add(id)) throw new IllegalArgumentException("duplicate bootstrap subject id: " + id.value()); }
    private static void require(WorldBounds bounds, BlockPosition position) { if (!bounds.contains(position)) throw new IllegalArgumentException("bootstrap position is outside frontier bounds"); }
}

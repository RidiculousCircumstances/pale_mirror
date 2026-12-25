package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSite;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Source identities and operating rights, distinct from growth, depletion,
 * work cursors and saved-surface publication. Added opportunities do not revoke
 * an executable proposal; actual inventory still needs its separate admission. */
public record ProductionSourceCatalog(Map<SubjectId, Field> fields, Map<TreeId, Timber> timber,
        Map<SubjectId, Mine> mines, Map<String, Opportunity> opportunities) {
    /** Captured alongside source processes by their adapters. Ordinary recipes
     * have no source declaration dependency when their inputs are already held. */
    public record SourceUse(Set<ResourceSiteKind> fieldKinds, boolean timberDomain, boolean mineDomain, Set<String> opportunities) {
        public static final SourceUse NONE = new SourceUse(Set.of(), false, false, Set.of());
        public SourceUse { fieldKinds = Set.copyOf(fieldKinds); opportunities = Set.copyOf(opportunities); }
        public static SourceUse all(Set<String> selected) {
            return new SourceUse(EnumSet.allOf(ResourceSiteKind.class), true, true, selected);
        }
        public SourceUse plus(SourceUse other) {
            var fields = new HashSet<>(fieldKinds); fields.addAll(other.fieldKinds);
            var proposals = new HashSet<>(opportunities); proposals.addAll(other.opportunities);
            return new SourceUse(fields, timberDomain || other.timberDomain, mineDomain || other.mineDomain, proposals);
        }
    }
    public record Field(ResourceSiteDeclaration declaration, ResourceFieldLayout layout,
            Set<SiteUseState.Grant> rights, boolean available) {
        public Field { rights = Set.copyOf(rights); }
        boolean retainedBy(Field next) {
            return next != null && declaration.equals(next.declaration)
                    && next.layout.predecessor(layout.revision(), layout.fingerprint()).filter(layout::equals).isPresent()
                    && next.rights.containsAll(rights) && (!available || next.available);
        }
    }
    public record Timber(TreeDescriptor declaration, SiteUseState.Operation operation, SiteUseState.Area area, SiteUseState.Grant grant) { }
    public record Mine(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas, Set<SiteUseState.Grant> grants) {
        public Mine { areas = Map.copyOf(areas); grants = Set.copyOf(grants); }
        boolean retainedBy(Mine next) {
            return next != null && operation.equals(next.operation) && retainsSite(site, next.site)
                    && retainsAreas(areas, next.areas) && next.grants.containsAll(grants);
        }
    }
    public record Opportunity(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas) {
        public Opportunity { areas = Map.copyOf(areas); }
        boolean admittedBy(Mine next) {
            return next != null && operation.equals(next.operation) && retainsSite(site, next.site)
                    && retainsAreas(areas, next.areas) && areas.keySet().stream().allMatch(area -> next.grants.stream()
                        .anyMatch(grant -> grant.area().equals(area) && grant.kind() == operation.kind()
                                && grant.holder().equals(site.settlementId())));
        }
    }
    public ProductionSourceCatalog {
        fields = Map.copyOf(fields); timber = Map.copyOf(timber); mines = Map.copyOf(mines); opportunities = Map.copyOf(opportunities);
    }
    public static ProductionSourceCatalog read(Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest,
            Optional<ExtractionOwnerState> mining, List<MiningSourceOpportunity> proposals) {
        return assemble(field, readTimber(forest.map(ForestryOwnerState::sources).orElseGet(Map::of)), mining, proposals);
    }
    /** Only the native capture owner holds this latest derived image. Activity,
     * extraction and temporal changes continue to be read by the live snapshot. */
    public static final class Reader {
        private Map<TreeId, ForestryOwnerState.Source> sources = Map.of();
        private Map<TreeId, Timber> timber = Map.of();
        private long builds, reuses;

        public ProductionSourceCatalog read(Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest,
                Optional<ExtractionOwnerState> mining, List<MiningSourceOpportunity> proposals) {
            var current = forest.map(ForestryOwnerState::sources).orElseGet(Map::of);
            if (sources != current) {
                var changed = new ArrayList<TreeId>();
                ImmutableMapChanges.forEachIdentityChangedKey(sources, current, changed::add);
                // A cut, surface capture or body handoff can replace a source
                // without changing its declaration or the right to use it.
                if (changed.stream().anyMatch(id -> !Objects.equals(timber.get(id), timber(current.get(id))))) {
                    timber = readTimber(current);
                    builds++;
                } else reuses++;
                sources = current;
            } else reuses++;
            return assemble(field, timber, mining, proposals);
        }
        public long builds() { return builds; }
        public long reuses() { return reuses; }
    }
    private static Timber timber(ForestryOwnerState.Source source) {
        return source == null ? null : new Timber(source.tree().declaration(), source.operation(), source.area(), source.grant());
    }
    private static Map<TreeId, Timber> readTimber(Map<TreeId, ForestryOwnerState.Source> sources) {
        var trees = new HashMap<TreeId, Timber>();
        sources.forEach((id, source) -> trees.put(id, timber(source)));
        return Map.copyOf(trees);
    }
    private static ProductionSourceCatalog assemble(Optional<CultivationOwnerState> field, Map<TreeId, Timber> trees,
            Optional<ExtractionOwnerState> mining, List<MiningSourceOpportunity> proposals) {
        var fields = new HashMap<SubjectId, Field>();
        field.ifPresent(owner -> owner.fields().declarations().forEach((id, declaration) -> {
            var phase = owner.fields().site(id).phase();
            fields.put(id, new Field(declaration, owner.fields().cycle(id).layout(),
                    owner.grants().getOrDefault(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, id), Set.of()),
                    phase != ResourceSitePhase.CONFLICT && phase != ResourceSitePhase.DESTROYED));
        }));
        var mines = new HashMap<SubjectId, Mine>();
        mining.ifPresent(owner -> owner.sources().forEach((id, source) -> mines.put(id,
                new Mine(source.deposit().site(), source.operation(), source.areas(), source.grants()))));
        var opportunities = new HashMap<String, Opportunity>();
        proposals.forEach(value -> opportunities.put(value.processId(), new Opportunity(value.proposal().site(), value.proposal().operation(), value.proposal().areas())));
        return new ProductionSourceCatalog(fields, trees, mines, opportunities);
    }
    public boolean retainedBy(ProductionSourceCatalog next, SourceUse use) {
        return retentionFailure(next,use).isEmpty();
    }
    /** Exact first lost declaration; ordinary progress is not a revocation. */
    public Optional<String> retentionFailure(ProductionSourceCatalog next, SourceUse use) {
        for(var entry:fields.entrySet()) if(use.fieldKinds().contains(entry.getValue().declaration().kind())
                && !entry.getValue().retainedBy(next.fields.get(entry.getKey()))) return Optional.of("FIELD/"+entry.getKey().value());
        if(use.timberDomain() && timber != next.timber) for(var entry:timber.entrySet())
            if(!entry.getValue().equals(next.timber.get(entry.getKey()))) return Optional.of("TIMBER/"+entry.getKey().value());
        if(use.mineDomain()) for(var entry:mines.entrySet())
            if(!entry.getValue().retainedBy(next.mines.get(entry.getKey()))) return Optional.of("MINE/"+entry.getKey().value());
        for(var entry:opportunities.entrySet()) if(use.opportunities().contains(entry.getKey())
                && !entry.getValue().equals(next.opportunities.get(entry.getKey()))
                && !entry.getValue().admittedBy(next.mines.get(entry.getValue().site().id()))) return Optional.of("OPPORTUNITY/"+entry.getKey());
        return Optional.empty();
    }
    private static boolean retainsAreas(Map<SubjectId, SiteUseState.Area> before, Map<SubjectId, SiteUseState.Area> next) {
        return before.entrySet().stream().allMatch(entry -> entry.getValue().equals(next.get(entry.getKey())));
    }
    private static boolean retainsSite(ExtractionSite before, ExtractionSite next) {
        if (!before.id().equals(next.id()) || !before.settlementId().equals(next.settlementId())
                || !before.origin().equals(next.origin()) || !before.mineralDeposits().equals(next.mineralDeposits())) return false;
        if (before.layout().equals(next.layout())) return true;
        try { next.layout().requireExtensionOf(before.layout()); return true; }
        catch (IllegalArgumentException changed) { return false; }
    }
}

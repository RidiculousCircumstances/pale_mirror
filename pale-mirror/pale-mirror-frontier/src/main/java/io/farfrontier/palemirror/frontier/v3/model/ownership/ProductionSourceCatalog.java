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
            return next != null && declaration.equals(next.declaration) && layout.equals(next.layout)
                    && next.rights.containsAll(rights) && (!available || next.available);
        }
    }
    public record Timber(TreeDescriptor declaration, SiteUseState.Operation operation, SiteUseState.Area area, SiteUseState.Grant grant) { }
    public record Mine(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas, Set<SiteUseState.Grant> grants) {
        public Mine { areas = Map.copyOf(areas); grants = Set.copyOf(grants); }
    }
    public record Opportunity(ExtractionSite site, SiteUseState.Operation operation, Map<SubjectId, SiteUseState.Area> areas) {
        public Opportunity { areas = Map.copyOf(areas); }
    }
    public ProductionSourceCatalog {
        fields = Map.copyOf(fields); timber = Map.copyOf(timber); mines = Map.copyOf(mines); opportunities = Map.copyOf(opportunities);
    }
    public static ProductionSourceCatalog read(Optional<CultivationOwnerState> field, Optional<ForestryOwnerState> forest,
            Optional<ExtractionOwnerState> mining, List<MiningSourceOpportunity> proposals) {
        var fields = new HashMap<SubjectId, Field>();
        field.ifPresent(owner -> owner.fields().declarations().forEach((id, declaration) -> {
            var phase = owner.fields().site(id).phase();
            fields.put(id, new Field(declaration, owner.fields().cycle(id).layout(),
                    owner.grants().getOrDefault(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, id), Set.of()),
                    phase != ResourceSitePhase.CONFLICT && phase != ResourceSitePhase.DESTROYED));
        }));
        var trees = new HashMap<TreeId, Timber>();
        forest.ifPresent(owner -> owner.sources().forEach((id, source) -> trees.put(id,
                new Timber(source.tree().declaration(), source.operation(), source.area(), source.grant()))));
        var mines = new HashMap<SubjectId, Mine>();
        mining.ifPresent(owner -> owner.sources().forEach((id, source) -> mines.put(id,
                new Mine(source.deposit().site(), source.operation(), source.areas(), source.grants()))));
        var opportunities = new HashMap<String, Opportunity>();
        proposals.forEach(value -> opportunities.put(value.processId(), new Opportunity(value.proposal().site(), value.proposal().operation(), value.proposal().areas())));
        return new ProductionSourceCatalog(fields, trees, mines, opportunities);
    }
    public boolean retainedBy(ProductionSourceCatalog next, SourceUse use) {
        return fields.entrySet().stream().filter(entry -> use.fieldKinds().contains(entry.getValue().declaration().kind()))
                    .allMatch(entry -> entry.getValue().retainedBy(next.fields.get(entry.getKey())))
                && (!use.timberDomain() || next.timber.entrySet().containsAll(timber.entrySet()))
                && (!use.mineDomain() || next.mines.entrySet().containsAll(mines.entrySet()))
                && opportunities.entrySet().stream().filter(entry -> use.opportunities().contains(entry.getKey()))
                    .allMatch(entry -> entry.getValue().equals(next.opportunities.get(entry.getKey())));
    }
}

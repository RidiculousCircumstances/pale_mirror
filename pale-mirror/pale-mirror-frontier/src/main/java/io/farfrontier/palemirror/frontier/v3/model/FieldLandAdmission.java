package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules;
import java.util.*;

/** Sole land-admission boundary: extends idle exact geometry or declares another site; never prepares soil. */
public final class FieldLandAdmission {
    public enum DeclarationCapacity { UNREAD, AVAILABLE, FULL }
    static DeclarationCapacity declarationCapacity(ResourceSiteState sites) {
        return sites.declarations().size()<ResourceSiteState.MAX_SITES?DeclarationCapacity.AVAILABLE:DeclarationCapacity.FULL;
    }
    public record Result(ResourceSiteState sites, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights, List<SubjectId> declared,
            boolean deferred,DeclarationCapacity capacity) {
        public Result { declared = List.copyOf(declared);Objects.requireNonNull(capacity); }
    }
    static Result admit(FrontierWorldState state,ResourceSiteState sites,SubjectId home,List<ResourceSite> fields,
            FieldDevelopmentLand.Survey survey,CultivationRules rules) {
        return admit(state,sites,home,state.bootstrap().ruleset().fields().cultivationCrop(),fields,survey,rules);
    }
    static Result admit(FrontierWorldState state, ResourceSiteState sites, SubjectId home, ResourceSiteKind crop, List<ResourceSite> fields,
            FieldDevelopmentLand.Survey survey, CultivationRules rules) {
        return admit(FieldDevelopmentLand.Input.snapshot(state), sites, home, crop, fields, survey, rules);
    }
    public static Result admit(FieldDevelopmentLand.Input state, ResourceSiteState sites, SubjectId home, ResourceSiteKind crop, List<ResourceSite> fields,
            FieldDevelopmentLand.Survey survey, CultivationRules rules) {
        survey.require(state, home, fields);
        if(survey.crop()!=crop || fields.stream().anyMatch(field->field.kind()!=crop))
            throw new IllegalArgumentException("field admission lost its selected crop suitability");
        var additions = survey.cells();
        if (additions.size() > rules.maximumNewCells()) throw new IllegalArgumentException("cultivation exceeds its development turn");
        var inputSites = sites;
        int area = sites.siteIdsIn(home).stream().mapToInt(id -> inputSites.cycle(id).layout().cells().size()).sum();
        if (area + additions.size() > rules.maximumCells()) throw new IllegalArgumentException("cultivation exceeds its area bound");
        if (additions.isEmpty()) return new Result(sites, state.siteUses(), List.of(), false,DeclarationCapacity.UNREAD);
        var declared = new ArrayList<SubjectId>();
        int count = sites.siteIdsIn(home).size();
        ResourceSite attach = null;
        for (var field : fields) {
            if(!field.facilityId().equals(survey.facilityId()))continue;
            var lifecycle = sites.site(field.id());
            if (!lifecycle.harvestJobs().isEmpty() || lifecycle.preparationWork().isPresent() || sites.hasPendingWorldChange(field.id())
                    || !sites.cycle(field.id()).pendingPlayerBreaks().isEmpty()
                    || lifecycle.harvestLineages().values().stream().anyMatch(ResourceSiteHarvestLineage::receiptPending)) continue;
            attach = field; break;
        }
        // A work area may contain gaps in cultivable soil. The exact survey already
        // proves access through the common walking graph, including those gaps.
        if (attach == null && count >= rules.maximumFields())return new Result(sites,state.siteUses(),List.of(),true,DeclarationCapacity.UNREAD);
        var capacity=attach==null?declarationCapacity(sites):DeclarationCapacity.UNREAD;
        if(capacity==DeclarationCapacity.FULL)return new Result(sites,state.siteUses(),List.of(),true,capacity);
        SubjectId siteId;
        ResourceFieldLayout old = attach == null ? null : sites.cycle(attach.id()).layout();
        long nextId = old == null ? 1 : old.nextCellId();
        var addedCells = new ArrayList<ResourceFieldLayout.Cell>();
        var soil = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
        for (var cell : additions) {
            var id = new ResourceFieldLayout.CellId(nextId++);
            addedCells.add(new ResourceFieldLayout.Cell(id, cell.crop(), cell.support(), cell.support())); soil.put(id, cell.condition());
        }
        if (attach != null) {
            siteId = attach.id(); sites = sites.extend(siteId, old.extend(addedCells, nextId, soil), soil);
        } else {
            var facility = survey.facilityId();
            int sequence = 1;
            do { siteId = new SubjectId("site:cultivation-" + home.value().replace(':', '-') + "-" + sequence++); }
            while (sites.declarations().containsKey(siteId));
            var layout = new ResourceFieldLayout(1, nextId, addedCells, List.of());
            var cells = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.CellState>();
            soil.forEach((id, kind) -> cells.put(id, new ResourceFieldCycle.CellState(kind, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
            var cycle = ResourceFieldCycle.restore(siteId, layout, 1, cells);
            sites = sites.declare(new ResourceSiteDeclaration(siteId, home, facility, crop,
                    new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, soil)), cycle);
            declared.add(siteId);
        }
        var selected = new HashSet<>(sites.cycle(siteId).sowing().cells()); selected.addAll(soil.keySet());
        sites = sites.planSowing(siteId, selected);
        var rights=state.siteUses();
        var operation=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,siteId);
        for(var cell:additions) {
            var natural=rights.candidate(home,operation.kind(),cell.crop()).orElseThrow(()->new IllegalArgumentException("selected land lost its natural-site availability"));
            rights=rights.admit(operation,natural.id(),home);
        }
        return new Result(sites, rights, declared, false,capacity);
    }
    private FieldLandAdmission() { }
}

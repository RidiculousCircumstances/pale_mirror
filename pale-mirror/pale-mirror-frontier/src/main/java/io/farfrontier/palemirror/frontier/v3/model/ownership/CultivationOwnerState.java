package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** One home's fields. Shared rights are retained nominal grants, never a cloned land authority. */
public record CultivationOwnerState(CanonicalOwnerId owner, long revision, long landRevision, ResourceSiteState fields,
        Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants, Optional<PendingLand> pending, long nextReviewTick) {
    public record PendingLand(ResourceSiteState proposed, LandUseOwnerState.Admit request) {
        public PendingLand { Objects.requireNonNull(proposed); Objects.requireNonNull(request); }
    }
    public CultivationOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(fields); Objects.requireNonNull(pending);
        var copied = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>(); grants.forEach((operation, values) -> copied.put(operation, Set.copyOf(values))); grants = Map.copyOf(copied);
        if (owner.kind() != CanonicalOwnerId.Kind.CULTIVATION || revision < 0 || landRevision < 0 || landRevision > revision || nextReviewTick < 0
                || fields.declarations().values().stream().anyMatch(field -> !field.settlementId().equals(owner.subject()))
                || fields.sites().values().stream().anyMatch(site -> !site.harvestJobs().isEmpty() || site.preparationWork().isPresent() || !site.harvestLineages().isEmpty())
                || !fields.pendingWorldChanges().isEmpty() || !fields.pendingForeignChanges().isEmpty()
                || pending.filter(value -> !value.request().home().equals(owner.subject()) || value.proposed().declarations().values().stream().anyMatch(field -> !field.settlementId().equals(owner.subject()))).isPresent())
            throw new IllegalArgumentException("cultivation owner contains foreign or displaced legacy work");
        for (var field : fields.declarations().values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field.id());
            if (!grants.containsKey(operation) || grants.get(operation).isEmpty() || grants.get(operation).stream().anyMatch(grant -> !grant.holder().equals(owner.subject()) || grant.kind() != operation.kind()))
                throw new IllegalArgumentException("cultivation lost its nominal operating right");
        }
    }
    public static CultivationOwnerState fresh(WorldRegistration world, SubjectId home) {
        return new CultivationOwnerState(new CanonicalOwnerId(world.owner().world(), CanonicalOwnerId.Kind.CULTIVATION, home), 0, 0,
                new ResourceSiteState(Map.of(), Map.of(), Map.of()), Map.of(), Optional.empty(), 0);
    }
    public record Changed(long expectedRevision, ResourceSiteState fields,
            Map<SiteUseState.Operation, Set<SiteUseState.Grant>> grants, Optional<PendingLand> pending, long nextReviewTick) {
        public Changed { grants = Map.copyOf(grants); Objects.requireNonNull(fields); Objects.requireNonNull(pending); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            if (state.revision() != expectedRevision) throw new IllegalArgumentException("cultivation lost its local predecessor");
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), Math.incrementExact(state.landRevision()), fields, grants, pending, nextReviewTick);
        }
    }
    public Changed propose(ResourceSiteState base, ResourceSiteState proposed, LandUseOwnerState.Admit request, long next) {
        if (!sameLand(base, fields)) throw new IllegalArgumentException("land advice lost its layout or sowing predecessor");
        if (pending.isPresent() || !request.home().equals(owner.subject())) throw new IllegalArgumentException("cultivation land admission is already pending or foreign");
        for (var declaration : base.declarations().values()) {
            if (!declaration.equals(proposed.declarations().get(declaration.id()))) throw new IllegalArgumentException("land expansion replaced an existing declaration");
            var before = base.cycle(declaration.id()); var after = proposed.cycle(declaration.id());
            for (var cell : before.layout().cells()) if (!after.layout().cell(cell.id()).equals(Optional.of(cell))
                    || !before.cell(cell.id()).equals(after.cell(cell.id())) || before.generation(cell.id()) != after.generation(cell.id()))
                throw new IllegalArgumentException("land expansion changed an existing crop generation");
        }
        for (var cycle : proposed.cycles().values()) for (var cell : cycle.layout().cells()) {
            var prior = base.cycles().get(cycle.siteId());
            if (prior != null && prior.layout().cell(cell.id()).isPresent()) continue;
            var condition = cycle.cell(cell.id());
            if (condition.crop() != ResourceFieldCycle.Crop.ABSENT || !condition.soil().cultivable() || condition.accounted() || condition.yielded())
                throw new IllegalArgumentException("land expansion granted unpaid preparation or crops");
        }
        return new Changed(revision, fields, grants, Optional.of(new PendingLand(mergeLand(proposed), request)), next);
    }
    public Changed select(ResourceSiteState base, ResourceSiteState selected, long next) {
        if (pending.isPresent() || !sameLand(base, fields) || !base.declarations().equals(selected.declarations()) || !base.sites().equals(selected.sites())
                || !base.cycles().keySet().equals(selected.cycles().keySet())) throw new IllegalArgumentException("sowing selection changed field membership");
        for (var entry : base.cycles().entrySet()) {
            var proposed = selected.cycle(entry.getKey());
            if (!entry.getValue().withSowing(proposed.sowing()).equals(proposed)) throw new IllegalArgumentException("sowing selection changed actual soil/crop facts");
        }
        return new Changed(revision, mergeLand(selected), grants, Optional.empty(), next);
    }
    /** Biology and worker clocks do not invalidate an add-only land decision.
     * Layout and sowing remain explicit dependencies of that decision. */
    public static boolean sameLand(ResourceSiteState first, ResourceSiteState second) {
        if (!first.declarations().equals(second.declarations()) || !first.cycles().keySet().equals(second.cycles().keySet())) return false;
        return first.cycles().entrySet().stream().allMatch(entry -> {
            var other = second.cycle(entry.getKey());
            return entry.getValue().layout().equals(other.layout()) && entry.getValue().sowing().equals(other.sowing());
        });
    }
    /** Keep current plant generations, observed interference and work; import only admitted geometry/sowing. */
    private ResourceSiteState mergeLand(ResourceSiteState proposed) {
        var merged = fields;
        for (var declaration : proposed.declarations().values()) {
            var next = proposed.cycle(declaration.id()); var current = fields.cycles().get(declaration.id());
            if (current == null) merged = merged.declare(declaration, next);
            else {
                if (!current.layout().equals(next.layout())) {
                    var added = new HashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
                    for (var cell : next.layout().cells()) if (current.layout().cell(cell.id()).isEmpty()) added.put(cell.id(), next.cell(cell.id()).soil());
                    merged = merged.extend(declaration.id(), next.layout(), added);
                }
                merged = merged.replace(merged.site(declaration.id()), merged.cycle(declaration.id()).withSowing(next.sowing()));
            }
        }
        return merged;
    }
    public Changed landAnswered(boolean accepted, LandUseOwnerState land) {
        if (!land.owner().world().equals(owner.world())) throw new IllegalArgumentException("foreign land answer");
        var retained = pending.orElseThrow();
        if (!accepted) return new Changed(revision, fields, grants, Optional.empty(), nextReviewTick);
        var admitted = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>();
        for (var declaration : retained.proposed().declarations().values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, declaration.id());
            for (var cell : retained.proposed().cycle(declaration.id()).layout().cells())
                if (!land.rights().permits(operation, owner.subject(), cell.crop())) throw new IllegalArgumentException("land answer lost an exact operating right");
            admitted.put(operation, land.rights().operations().get(operation));
        }
        return new Changed(revision, mergeLand(retained.proposed()), admitted, Optional.empty(), nextReviewTick);
    }
}

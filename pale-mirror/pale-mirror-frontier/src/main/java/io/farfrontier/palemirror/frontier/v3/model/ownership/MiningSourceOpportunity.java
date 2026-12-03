package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess;
import java.util.*;

/** Conditional known work. Admission and physical stock remain separate owner decisions. */
public record MiningSourceOpportunity(String product, NativeMineralTarget target, NativeMiningBlueprint.Plan opening,
        ExtractionOwnerState.Pending proposal, Map<SubjectId, ExtractionSite> declarations, long expires) {
    public MiningSourceOpportunity {
        Objects.requireNonNull(product); Objects.requireNonNull(target); Objects.requireNonNull(opening); Objects.requireNonNull(proposal);
        declarations = Map.copyOf(declarations);
        if (expires < 0 || opening.layout().cells().stream().flatMap(c -> c.definition().coldOutput().stream())
                .noneMatch(o -> o.itemKind().equals(product))) throw new IllegalArgumentException("mineral opportunity has no requested output");
        var expected = proposal.predecessor().map(source -> NativeMiningBlueprint.append(source.deposit().site().layout(), opening.layout()))
                .orElse(opening.layout());
        if (!expected.equals(proposal.site().layout()) || !proposal.areas().keySet().containsAll(opening.areas())
                || opening.layout().cells().stream().noneMatch(c -> c.source().equals(target.source()) && c.definition().id().equals(target.materialId())))
            throw new IllegalArgumentException("mineral opportunity replaced its selected work graph");
    }
    public String processId() {
        return "mining-opportunity:" + proposal.site().settlementId().value() + "/" + product + "/" + NativeMiningBlueprint.signature(opening);
    }
    public boolean current(ExtractionOwnerState state, SiteUseState rights, Collection<ResourceFieldLayout> fields, long tick) {
        return tick < expires && declarations.equals(state.sourceDeclarations())
                && proposal.site().settlementId().equals(state.owner().subject())
                && (proposal.predecessor().isEmpty() || state.jobs().values().stream().flatMap(job -> job.work().stream())
                        .noneMatch(work -> work.site().equals(proposal.site().id())))
                && proposal.areas().entrySet().stream().allMatch(entry -> entry.getValue().equals(rights.areas().get(entry.getKey()))
                        && rights.available(entry.getKey(), SiteUseState.Kind.EXTRACTION, state.owner().subject()))
                && NativeMiningBlueprint.avoidsFields(opening.layout(), fields);
    }
    public boolean selectedBy(List<PlannedProcess> accepted,
            ExtractionOwnerState state, SiteUseState rights, Collection<ResourceFieldLayout> fields, long tick) {
        return current(state, rights, fields, tick) && accepted.stream().anyMatch(p ->
                p.process().equals(processId()) && p.product().equals(product) && p.batches() > 0 && p.batches() <= addedOutputCells().size());
    }
    /** Preserve existing depletion in an extension; expose only newly proposed output cells. */
    public ExtractionDeposit projected(ExtractionOwnerState state) {
        if (!declarations.equals(state.sourceDeclarations())) throw new IllegalArgumentException("mineral opportunity has another source catalogue");
        var existing = state.sources().get(proposal.site().id());
        return existing == null
                ? ExtractionDeposit.initial(proposal.site(), proposal.site().layout().cells().stream().filter(c -> c.prerequisites().isEmpty())
                        .map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet()))
                : existing.deposit().extend(existing.deposit().development().revision(), proposal.site().layout());
    }
    public Set<Long> addedOutputCells() {
        long boundary = proposal.predecessor().map(source -> source.deposit().site().layout().cells().stream()
                .mapToLong(ExtractionLayout.Cell::id).max().orElse(0)).orElse(0L);
        return proposal.site().layout().cells().stream().filter(c -> c.id() > boundary && c.definition().id().equals(target.materialId()))
                .filter(c -> c.definition().coldOutput().stream().anyMatch(o -> o.itemKind().equals(product)))
                .map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}

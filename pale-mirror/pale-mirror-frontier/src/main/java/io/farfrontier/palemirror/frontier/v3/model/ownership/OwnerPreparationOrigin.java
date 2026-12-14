package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Process-local calculation lineage carried by the actual proposal and reply. */
public record OwnerPreparationOrigin(OwnerCalculationDependency selection, OwnerCalculationDependency attempt) {
    public String selectionKey() { return "selection:" + selection.resultKey(); }
    public OwnerPreparationOrigin { Objects.requireNonNull(selection); Objects.requireNonNull(attempt); }
}

package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Exact physical stock intention. RELEASED is used only after the consuming
 * owner has adopted its terminal result; absence is never terminal success. */
public record OwnerNativeEffectDependency(CanonicalOwnerId producer, UUID intent,
        ResourceStockNativeEffect effect, Phase phase) implements OwnerDependency {
    public enum Phase { TERMINAL, RELEASED }
    public OwnerNativeEffectDependency {
        Objects.requireNonNull(producer); Objects.requireNonNull(intent); Objects.requireNonNull(effect); Objects.requireNonNull(phase);
        if (producer.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY) throw new IllegalArgumentException("native effect requires stock producer");
    }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(producer); }
    @Override public boolean observes(CanonicalOwnerId owner) { return producer.equals(owner); }
    public String resultKey() { return "native-effect:" + producer.kind() + "/" + producer.subject().value() + "/" + intent + "/" + phase; }
}

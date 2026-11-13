package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.UUID;

/** Native disruptions have no living resident's activity grant. The stock owner
 * admits an exact effect, and its declared physical executor witnesses it. */
public sealed interface ResourceStockNativeChange extends ResourceStockChange permits
        ResourceStockNativeChange.Prepared, ResourceStockNativeChange.Observed,
        ResourceStockNativeChange.Terminal, ResourceStockNativeChange.Acknowledged {
    sealed interface Terminal extends ResourceStockNativeChange permits Closed,UnusedBeforeNative {
        Prepared request();
    }
    record Prepared(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockNativeEffect effect,
            UUID intentId,String fingerprint)
            implements ResourceStockNativeChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(effect);
            Objects.requireNonNull(intentId);Objects.requireNonNull(fingerprint);
            if (target.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !operation.producer().equals(target)
                    || operation.kind()!=OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE || !fingerprint.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("native resource preparation lost its declared stock authority");
            effect.requireScope(target);
        }
    }
    record Observed(Prepared request, OwnerOperationId operation, ResourceStockChange.Outcome outcome,
            UUID nativeTicket, String nativeFingerprint) implements ResourceStockNativeChange {
        public Observed {
            Objects.requireNonNull(request); Objects.requireNonNull(operation); Objects.requireNonNull(outcome);
            Objects.requireNonNull(nativeTicket); Objects.requireNonNull(nativeFingerprint);
            var publisher=new CanonicalOwnerId(request.target().world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,request.target().subject());
            if (!operation.producer().equals(publisher) || operation.kind()!=OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME
                    || !nativeFingerprint.equals(request.fingerprint()))
                throw new IllegalArgumentException("native resource result lost its declared executor or exact receipt");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    record Closed(Observed observed, OwnerOperationId operation) implements Terminal {
        public Closed {
            Objects.requireNonNull(observed); Objects.requireNonNull(operation);
            if (observed.outcome()==ResourceStockChange.Outcome.AMBIGUOUS
                    || operation.kind()!=OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED
                    || !operation.producer().equals(observed.operation().producer())
                    || operation.sequence()!=observed.operation().sequence())
                throw new IllegalArgumentException("native resource closure lacks its resolved exact observation");
        }
        @Override public CanonicalOwnerId target(){return observed.target();}
        @Override public Prepared request(){return observed.request();}
    }
    /** Positive no-native-registration observation from the sole physical executor. */
    record UnusedBeforeNative(Prepared request,OwnerOperationId operation) implements Terminal {
        public UnusedBeforeNative {
            Objects.requireNonNull(request);Objects.requireNonNull(operation);
            if(!operation.producer().equals(request.target()) || operation.kind()!=OwnerOperationId.Kind.RESOURCE_NATIVE_UNUSED
                    || operation.sequence()!=request.operation().sequence())throw new IllegalArgumentException("unused native preparation lost its exact stock intention");
        }
        @Override public CanonicalOwnerId target(){return request.target();}
    }
    /** Retire the reply only after its consumer has durably advanced. A high-water
     * mark still rejects the old intention after this bounded receipt is removed. */
    record Acknowledged(Terminal closed, OwnerOperationId operation) implements ResourceStockNativeChange {
        public Acknowledged {
            Objects.requireNonNull(closed); Objects.requireNonNull(operation);
            if (operation.kind()!=OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED
                    || !operation.producer().equals(closed.operation().producer())
                    || operation.sequence()!=closed.operation().sequence())
                throw new IllegalArgumentException("native resource reply acknowledgement is foreign");
        }
        @Override public CanonicalOwnerId target(){return closed.target();}
    }
}

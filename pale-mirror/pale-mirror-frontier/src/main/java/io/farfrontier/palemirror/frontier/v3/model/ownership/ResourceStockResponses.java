package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Optional;

/** Readiness of an exact stock request, independent of the consuming activity. */
public final class ResourceStockResponses {
    private ResourceStockResponses() { }
    public enum Status {
        WAITING_FOR_OWNER(false), AWAITING_EFFECT(false), EFFECT_AMBIGUOUS(false), EFFECT_OBSERVED_AWAITING_CLOSE(false),
        ACCEPTED(true), APPLIED(true), UNUSED(true), REFUSED(true);
        private final boolean ready;
        Status(boolean ready) { this.ready = ready; }
        public boolean ready() { return ready; }
    }
    public static OwnerWait.ExpectedResult expectedResult(ResourceStockChange request) {
        return request instanceof ResourceStockChange.Prepared ? OwnerWait.ExpectedResult.EFFECT_TERMINAL : OwnerWait.ExpectedResult.OWNER_RESPONSE;
    }
    /** A prepared native transfer needs a terminal response. Its installation
     * in pending stock only authorizes the separate native effects service. */
    public static boolean ready(ResourceStockState stock, ResourceStockChange request,
            Optional<ResourceStockChange> refused) {
        return observe(stock, request, refused).ready();
    }
    /** The same exact-request semantics serve continuations and read-only
     * explanations. A newer receipt cannot certify this older payload. */
    public static Status observe(ResourceStockState stock, ResourceStockChange request, Optional<ResourceStockChange> refused) {
        if (!stock.owner().equals(request.target())) throw new IllegalArgumentException("foreign stock response");
        if (refused.filter(request::equals).isPresent()) return Status.REFUSED;
        if (expectedResult(request) == OwnerWait.ExpectedResult.EFFECT_TERMINAL) {
            var prepared = (ResourceStockChange.Prepared) request;
            var client = prepared.access().client();
            var closed = stock.closed().get(client);
            var unused = stock.unattempted().get(client);
            if (closed != null && closed.observed().request().equals(prepared))
                return closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED ? Status.APPLIED : Status.UNUSED;
            if (unused != null && unused.request().equals(prepared)) return Status.UNUSED;
            var pending = stock.pending().get(client);
            if (pending == null || !pending.request().equals(prepared)) return Status.WAITING_FOR_OWNER;
            return pending.observed().map(observed -> observed.outcome() == ResourceStockChange.Outcome.AMBIGUOUS
                    ? Status.EFFECT_AMBIGUOUS : Status.EFFECT_OBSERVED_AWAITING_CLOSE).orElse(Status.AWAITING_EFFECT);
        }
        return stock.accepted(request) ? Status.ACCEPTED : Status.WAITING_FOR_OWNER;
    }
}

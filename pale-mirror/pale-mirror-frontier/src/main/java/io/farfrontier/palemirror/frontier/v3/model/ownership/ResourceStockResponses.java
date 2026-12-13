package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Optional;

/** Readiness of an exact stock request, independent of the consuming activity. */
public final class ResourceStockResponses {
    private ResourceStockResponses() { }
    public static OwnerWait.ExpectedResult expectedResult(ResourceStockChange request) {
        return request instanceof ResourceStockChange.Prepared ? OwnerWait.ExpectedResult.EFFECT_TERMINAL : OwnerWait.ExpectedResult.OWNER_RESPONSE;
    }
    /** A prepared native transfer needs a terminal response. Its installation
     * in pending stock only authorizes the separate native effects service. */
    public static boolean ready(ResourceStockState stock, ResourceStockChange request,
            Optional<ResourceStockChange> refused) {
        if (refused.filter(request::equals).isPresent()) return true;
        if (expectedResult(request) == OwnerWait.ExpectedResult.EFFECT_TERMINAL) {
            var prepared = (ResourceStockChange.Prepared) request;
            var client = prepared.access().client();
            var closed = stock.closed().get(client);
            var unused = stock.unattempted().get(client);
            return closed != null && closed.observed().request().equals(prepared)
                    || unused != null && unused.request().equals(prepared);
        }
        return stock.accepted(request);
    }
}

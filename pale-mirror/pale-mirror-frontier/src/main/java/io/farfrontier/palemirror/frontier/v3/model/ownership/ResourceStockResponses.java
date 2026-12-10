package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Optional;

/** Readiness of an exact stock request, independent of the consuming activity. */
public final class ResourceStockResponses {
    private ResourceStockResponses() { }
    /** A prepared native transfer needs a terminal response. Its installation
     * in pending stock only authorizes the separate native effects service. */
    public static boolean ready(ResourceStockState stock, ResourceStockChange request,
            Optional<ResourceStockChange> refused) {
        if (refused.filter(request::equals).isPresent()) return true;
        if (request instanceof ResourceStockChange.Prepared prepared) {
            var client = prepared.access().client();
            var closed = stock.closed().get(client);
            var unused = stock.unattempted().get(client);
            return closed != null && closed.observed().request().equals(prepared)
                    || unused != null && unused.request().equals(prepared);
        }
        return stock.accepted(request);
    }
}

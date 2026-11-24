package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Shared transport only. Domain adapters retain their own order/evidence semantics. */
final class FrontierV3TemporalRequests implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private final URI endpoint;
    private final HttpClient client;
    private volatile boolean closed;
    FrontierV3TemporalRequests(URI endpoint) {
        if (!Set.of("127.0.0.1", "localhost").contains(endpoint.getHost())) throw new IllegalArgumentException("process bridge must be loopback");
        this.endpoint = endpoint;
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }
    CompletableFuture<HttpResponse<String>> post(String route, Object value) {
        var request = HttpRequest.newBuilder(endpoint.resolve(route)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(value))).build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    }
    void wakeAfter(Duration delay, Runnable wake) {
        CompletableFuture.delayedExecutor(delay.toNanos(), TimeUnit.NANOSECONDS).execute(() -> { if (!closed) wake.run(); });
    }
    @Override public void close() { closed = true; client.shutdownNow(); }
}

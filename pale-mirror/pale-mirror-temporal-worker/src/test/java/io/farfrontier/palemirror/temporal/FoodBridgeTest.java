package io.farfrontier.palemirror.temporal;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FoodBridgeTest {
    @Test void incompleteUploadsExpireAndTheSameBridgeAcceptsSubsequentWork() throws Exception {
        var sockets = new ArrayList<Socket>();
        try (var bridge = FoodWorker.createBridge(0); var client = HttpClient.newHttpClient()) {
            var entered = new CountDownLatch(32);
            bridge.server().createContext("/echo", exchange -> {
                entered.countDown();
                try { FoodWorker.respond(exchange, 200, FoodWorker.read(exchange, Map.class)); }
                catch (java.io.IOException failure) { exchange.close(); }
            });
            bridge.server().start();
            int port = bridge.server().getAddress().getPort();
            for (int i = 0; i < 32; i++) {
                var socket = new Socket("127.0.0.1", port); sockets.add(socket);
                socket.setSoTimeout(6000);
                socket.getOutputStream().write(("POST /echo HTTP/1.1\r\nHost: localhost\r\nContent-Length: 64\r\n\r\n{").getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            }
            assertTrue(entered.await(2, TimeUnit.SECONDS), "all handlers must be inside actual incomplete body reads");
            // A client can abandon an upload without closing its connection.
            // The server must expire it; no test cleanup releases this wait.
            for (var socket : sockets) assertEquals(-1, socket.getInputStream().read());
            var base = "http://127.0.0.1:" + port;
            var healthy = client.send(HttpRequest.newBuilder(URI.create(base + "/health"))
                    .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, healthy.statusCode());
            assertTrue(healthy.body().contains("true"));
            var echoed = client.send(HttpRequest.newBuilder(URI.create(base + "/echo"))
                    .timeout(Duration.ofSeconds(3)).POST(HttpRequest.BodyPublishers.ofString("{\"stage\":\"SUPPLY\"}")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, echoed.statusCode());
            assertTrue(echoed.body().contains("SUPPLY"));
        } finally { for (var socket : sockets) socket.close(); }
    }
}

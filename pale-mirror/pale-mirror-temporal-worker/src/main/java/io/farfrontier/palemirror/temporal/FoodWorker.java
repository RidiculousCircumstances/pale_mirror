package io.farfrontier.palemirror.temporal;

import com.google.gson.Gson;
import com.sun.net.httpserver.*;
import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;
import io.temporal.client.*;
import io.temporal.serviceclient.*;
import io.temporal.worker.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;

/** Loopback adapter; SDK execution is outside Minecraft and its module/classloader graph. */
public final class FoodWorker {
    public static final String TASK_QUEUE = "pale-mirror-food-pilot";
    private static final Gson JSON = new Gson();
    public static void main(String[] args) throws Exception {
        var service = WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder()
                .setRpcTimeout(Duration.ofSeconds(5)).setRpcQueryTimeout(Duration.ofSeconds(5))
                .setTarget(System.getenv().getOrDefault("PM_TEMPORAL_ADDRESS", "127.0.0.1:7233")).build());
        service.connect(Duration.ofSeconds(30));
        var namespace = System.getenv().getOrDefault("PM_TEMPORAL_NAMESPACE", "pale-mirror-food-pilot");
        try { service.blockingStub().describeNamespace(io.temporal.api.workflowservice.v1.DescribeNamespaceRequest.newBuilder().setNamespace(namespace).build()); }
        catch (io.grpc.StatusRuntimeException absent) {
            if (absent.getStatus().getCode() != io.grpc.Status.Code.NOT_FOUND) throw absent;
            service.blockingStub().registerNamespace(io.temporal.api.workflowservice.v1.RegisterNamespaceRequest.newBuilder().setNamespace(namespace)
                    .setWorkflowExecutionRetentionPeriod(com.google.protobuf.Duration.newBuilder().setSeconds(7 * 86400)).build());
        }
        var client = WorkflowClient.newInstance(service, WorkflowClientOptions.newBuilder()
                .setNamespace(namespace).build());
        var factory = WorkerFactory.newInstance(client);
        var worker = factory.newWorker(TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(BreadWorkflowImpl.class, FieldWorkflowImpl.class);
        factory.start();
        var bridge = createBridge(Integer.parseInt(System.getenv().getOrDefault("PM_TEMPORAL_BRIDGE_PORT", "8097")));
        var server = bridge.server();
        HttpHandler orders = exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("POST")) { respond(exchange, 405, "POST required"); return; }
                var order = read(exchange, Order.class);
                var workflow = client.newWorkflowStub(BreadWorkflow.class, orderOptions(order.workflowId()));
                if (exchange.getRequestURI().getPath().equals("/order"))
                    try { WorkflowClient.start(workflow::fulfill, order); } catch (WorkflowExecutionAlreadyStarted alreadyRunning) { /* exact input checked below */ }
                var state = client.newWorkflowStub(BreadWorkflow.class, order.workflowId()).state();
                if (state == null) { respond(exchange, 503, "initializing"); return; }
                if (!order.equals(state.order())) { respond(exchange, 409, "workflow identity already has another immutable plan"); return; }
                respond(exchange, 200, state);
            } catch (Exception failure) { respond(exchange, 503, failure.getClass().getSimpleName()); }
        };
        server.createContext("/order", orders);
        server.createContext("/state", orders);
        server.createContext("/observed", exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("POST")) { respond(exchange, 405, "POST required"); return; }
                var observation = read(exchange, Observation.class);
                client.newWorkflowStub(BreadWorkflow.class, observation.workflowId()).observed(observation);
                respond(exchange, 202, java.util.Map.of("accepted", true));
            } catch (Exception failure) { respond(exchange, 503, failure.getClass().getSimpleName()); }
        });
        server.createContext("/progress", exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("POST")) { respond(exchange, 405, "POST required"); return; }
                var progress = read(exchange, Progress.class);
                client.newWorkflowStub(BreadWorkflow.class, progress.workflowId()).progress(progress);
                respond(exchange, 202, java.util.Map.of("accepted", true));
            } catch (Exception failure) { respond(exchange, 503, failure.getClass().getSimpleName()); }
        });
        registerFields(server, client);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            bridge.close(); factory.shutdown(); factory.awaitTermination(15, TimeUnit.SECONDS); service.shutdown();
        }, "pm-food-worker-stop"));
        server.start();
        System.out.println("PM_TEMPORAL_FOOD_READY bridge=" + server.getAddress() + " taskQueue=" + TASK_QUEUE);
    }
    /** JDK 21/22 HTTP input reads can pin virtual-thread carriers. Incomplete
     * uploads must neither exhaust that shared scheduler nor retain a handler
     * forever. Use bounded platform handlers and the server's socket deadlines.
     * These properties are seconds in the supported JDK 21/22 implementation. */
    static Bridge createBridge(int port) throws IOException {
        System.setProperty("sun.net.httpserver.maxReqTime", "2");
        System.setProperty("sun.net.httpserver.maxRspTime", "5");
        System.setProperty("jdk.httpserver.maxConnections", "64");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        var executor = new ThreadPoolExecutor(0, 32, 30, TimeUnit.SECONDS,
                new SynchronousQueue<>(), Thread.ofPlatform().name("pm-food-http-", 0).factory());
        server.setExecutor(executor);
        server.createContext("/health", exchange -> respond(exchange, 200, java.util.Map.of("ready", true)));
        return new Bridge(server, executor);
    }
    record Bridge(HttpServer server, ExecutorService executor) implements AutoCloseable {
        @Override public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
    private static void registerFields(HttpServer server, WorkflowClient client) {
        HttpHandler orders = exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("POST")) { respond(exchange, 405, "POST required"); return; }
                var order = read(exchange, io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.Order.class);
                var workflow = client.newWorkflowStub(FieldWorkflow.class, orderOptions(order.workflowId()));
                if (exchange.getRequestURI().getPath().equals("/field-order"))
                    try { WorkflowClient.start(workflow::cultivate, order); } catch (WorkflowExecutionAlreadyStarted alreadyRunning) { /* query checks immutable input */ }
                var state = client.newWorkflowStub(FieldWorkflow.class, order.workflowId()).state();
                if (state == null) { respond(exchange, 503, "initializing"); return; }
                if (!order.equals(state.order())) { respond(exchange, 409, "field visit identity already has another input"); return; }
                respond(exchange, 200, state);
            } catch (Exception failure) { respond(exchange, 503, failure.getClass().getSimpleName()); }
        };
        server.createContext("/field-order", orders);
        server.createContext("/field-state", orders);
        server.createContext("/field-observed", exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("POST")) { respond(exchange, 405, "POST required"); return; }
                var observation = read(exchange, io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.Observation.class);
                client.newWorkflowStub(FieldWorkflow.class, observation.workflowId()).observed(observation);
                respond(exchange, 202, java.util.Map.of("accepted", true));
            } catch (Exception failure) { respond(exchange, 503, failure.getClass().getSimpleName()); }
        });
    }
    static WorkflowOptions orderOptions(String id) {
        return WorkflowOptions.newBuilder().setWorkflowId(id).setTaskQueue(TASK_QUEUE)
                .setWorkflowIdReusePolicy(io.temporal.api.enums.v1.WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE).build();
    }
    static <T> T read(HttpExchange exchange, Class<T> type) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(131073);
        if (body.length > 131072) throw new IllegalArgumentException("request too large");
        return JSON.fromJson(new String(body, StandardCharsets.UTF_8), type);
    }
    static void respond(HttpExchange exchange, int status, Object value) throws IOException {
        var body = JSON.toJson(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var stream = exchange.getResponseBody()) { stream.write(body); }
        exchange.close();
    }
}

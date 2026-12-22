package com.nitor.plantuml.contract;

import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.nitor.plantuml.lambda.UIHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves the Lambda handlers over HTTP on localhost, the way API Gateway does under the
 * "plantuml" stage: http://localhost:8080/plantuml/. For UI development (`npm run dev` forwards
 * API calls here) and the Playwright tests. Not part of the deployed code.
 *
 * <pre>./mvnw test-compile exec:java@local-api</pre>
 * or, after a build: {@code java -cp "target/classes:target/test-classes:target/dependency/*"
 * com.nitor.plantuml.contract.LocalApiServer [port]}
 */
public final class LocalApiServer {

    private static final String STAGE = "/plantuml";
    private static final Pattern ROUTE = Pattern.compile("^" + STAGE + "/(\\w+)/([^/]+)$");

    private final Map<String, RequestStreamHandler> handlers = new HashMap<>();
    private final RequestStreamHandler ui = new UIHandler();

    private LocalApiServer() {
        // One handler instance per route, like one warm Lambda instance per function.
        Lambda.ROUTES.forEach((route, supplier) -> handlers.put(route, supplier.get()));
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        LocalApiServer api = new LocalApiServer();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/", api::handle);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        System.out.println("PlantUML Serverless API on http://localhost:" + port + STAGE + "/");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod())) {
                send(exchange, 405, Map.of(), new byte[0]);
                return;
            }
            URI uri = exchange.getRequestURI();
            String path = uri.getRawPath();
            ApiEvent event;
            RequestStreamHandler handler;
            Matcher route = ROUTE.matcher(path);
            if (path.equals(STAGE) || path.equals(STAGE + "/")) {
                event = ApiEvent.forUi(path);
                handler = ui;
            } else if (route.matches() && handlers.containsKey(route.group(1))) {
                event = ApiEvent.forDiagram(route.group(1), route.group(2));
                handler = handlers.get(route.group(1));
            } else {
                send(exchange, 404, Map.of("Content-Type", "application/json"),
                        "{\"message\":\"Missing Authentication Token\"}".getBytes());
                return;
            }
            exchange.getRequestHeaders().forEach((name, values) -> event.header(name, String.join(",", values)));
            ApiResponse response = Lambda.invoke(handler, event);
            send(exchange, response.statusCode, response.headers, response.bodyBytes());
        }
    }

    private static void send(HttpExchange exchange, int status, Map<String, String> headers, byte[] body) throws IOException {
        headers.forEach((name, value) -> exchange.getResponseHeaders().put(name, List.of(value)));
        boolean noBody = status == 304 || body.length == 0;
        exchange.sendResponseHeaders(status, noBody ? -1 : body.length);
        if (!noBody) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
    }
}

package com.nitor.plantuml.lambda;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.nitor.plantuml.PlantUmlUtil;
import com.nitor.plantuml.lambda.exception.StatusCodeException;
import net.sourceforge.plantuml.SourceStringReader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.nitor.plantuml.PlantUmlUtil.NOETAG;

/**
 * Shared plumbing for the Lambda handlers: reads API Gateway (REST API) proxy integration events
 * and writes proxy integration responses.
 */
abstract class LambdaBase {

    static final int SC_OK = 200;
    static final int SC_MOVED_PERMANENTLY = 301;
    static final int SC_NOT_MODIFIED = 304;
    static final int SC_UNPROCESSABLE_ENTITY = 422;
    static final int SC_INTERNAL_SERVER_ERROR = 500;

    static final long DEFAULT_MAX_AGE = 3600;

    /**
     * Content Security Policy for SVG responses. It only matters when an SVG is opened as a
     * document (not through an img tag): no script runs, inline styles and embedded data: images
     * still render.
     */
    static final String SVG_CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'unsafe-inline'; img-src data:";

    private static final Logger logger = LogManager.getLogger(LambdaBase.class);
    private static final Gson GSON = new Gson();

    final PlantUmlUtil plantUmlUtil = new PlantUmlUtil();

    /** Renders a diagram, how depends on the route. */
    @FunctionalInterface
    interface Renderer {
        byte[] render(SourceStringReader reader) throws IOException;
    }

    /**
     * The common flow of the diagram routes: conditional request (ETag), render, syntax check and
     * response. The response is 200 with cache headers, or 422 with the rendered error diagram and
     * no cache headers when PlantUML reports a syntax error.
     */
    void handleDiagramRequest(InputStream inputStream, OutputStream outputStream, String typeIdentifier,
                              DiagramType diagramType, Renderer renderer) throws IOException {
        try {
            JsonObject event = parseEvent(inputStream);
            String encodedUml = getEncodedUml(event);
            String etag = plantUmlUtil.getEtag(encodedUml, typeIdentifier);
            if (isMatchingEtag(event, etag)) {
                send304Response(outputStream);
                return;
            }
            SourceStringReader reader = plantUmlUtil.readDiagram(encodedUml);
            String base64Response = Base64.getEncoder().encodeToString(renderer.render(reader));
            SyntaxCheckResult syntaxCheckResult = plantUmlUtil.checkSyntax(encodedUml);
            if (!syntaxCheckResult.isError()) {
                sendDiagramResponse(outputStream, base64Response, diagramType, SC_OK,
                        getCacheHeaders(etag, DEFAULT_MAX_AGE));
            } else {
                sendDiagramResponse(outputStream, base64Response, diagramType, SC_UNPROCESSABLE_ENTITY,
                        Collections.emptyMap());
            }
        } catch (StatusCodeException sce) {
            sendExceptionResponse(outputStream, sce);
        } catch (IOException | RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }

    Map<String, String> getCacheHeaders(String etag, long maxAge) {
        if (NOETAG.equals(etag)) {
            return Collections.emptyMap();
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("ETag", etag);
        headers.put("Cache-Control", "public, max-age=" + maxAge);
        return headers;
    }

    boolean isMatchingEtag(JsonObject event, String expectedEtag) {
        if (expectedEtag == null || NOETAG.equals(expectedEtag)) {
            return false;
        }
        return getObject(event, "headers").entrySet().stream().anyMatch(header ->
                "if-none-match".equalsIgnoreCase(header.getKey())
                        && header.getValue().isJsonPrimitive()
                        && expectedEtag.equals(header.getValue().getAsString()));
    }

    void send304Response(OutputStream outputStream) throws IOException {
        sendResponse(outputStream, SC_NOT_MODIFIED, Collections.emptyMap(), null, false);
    }

    void sendDiagramResponse(OutputStream outputStream, String base64Response, DiagramType diagramType,
                             int statusCode, Map<String, String> headers) throws IOException {
        Map<String, String> allHeaders = new HashMap<>(headers);
        allHeaders.put("Content-Type", diagramType.getMimeType());
        if (diagramType == DiagramType.IMAGE_SVG_XML) {
            allHeaders.put("Content-Security-Policy", SVG_CONTENT_SECURITY_POLICY);
        }
        sendResponse(outputStream, statusCode, allHeaders, base64Response, true);
    }

    void sendJSONResponse(OutputStream outputStream, String json, int statusCode) throws IOException {
        String base64Response = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        sendResponse(outputStream, statusCode, Map.of("Content-Type", "application/json"), base64Response, true);
    }

    void sendExceptionResponse(OutputStream outputStream, StatusCodeException statusCodeException) throws IOException {
        sendJSONResponse(outputStream, statusCodeException.getMessage(), statusCodeException.getStatusCode());
    }

    void sendInternalErrorResponse(OutputStream outputStream, Exception e) throws IOException {
        logger.error("Request failed", e);
        SyntaxCheckResult result = new SyntaxCheckResult(true, PlantUmlUtil.DIAGRAM_TYPE_UNKNOWN, "0",
                List.of("Internal error while rendering the diagram"));
        sendJSONResponse(outputStream, GSON.toJson(result), SC_INTERNAL_SERVER_ERROR);
    }

    /**
     * The editor page, with its strict Content-Security-Policy. Sent gzipped when the client accepts
     * gzip: API Gateway passes the base64 body through as binary, since the binary media
     * types of the API match every content type.
     */
    void sendPageResponse(OutputStream outputStream, JsonObject event, EditorPage page,
                          Map<String, String> headers) throws IOException {
        Map<String, String> allHeaders = new HashMap<>(headers);
        allHeaders.put("Content-Type", "text/html");
        allHeaders.put("Content-Security-Policy", page.contentSecurityPolicy());
        allHeaders.put("X-Frame-Options", "DENY");
        allHeaders.put("Referrer-Policy", "no-referrer");
        allHeaders.put("Vary", "Accept-Encoding");
        if (acceptsGzip(event)) {
            allHeaders.put("Content-Encoding", "gzip");
            sendResponse(outputStream, SC_OK, allHeaders, Base64.getEncoder().encodeToString(page.gzipped()), true);
        } else {
            sendResponse(outputStream, SC_OK, allHeaders, page.html(), false);
        }
    }

    /** Whether the Accept-Encoding header allows gzip (and does not give it q=0). */
    static boolean acceptsGzip(JsonObject event) {
        return getObject(event, "headers").entrySet().stream()
                .filter(header -> "accept-encoding".equalsIgnoreCase(header.getKey()) && header.getValue().isJsonPrimitive())
                .flatMap(header -> Arrays.stream(header.getValue().getAsString().split(",")))
                .anyMatch(LambdaBase::isGzipAllowed);
    }

    private static boolean isGzipAllowed(String coding) {
        String[] parts = coding.split(";");
        if (!"gzip".equalsIgnoreCase(parts[0].trim())) {
            return false;
        }
        for (int i = 1; i < parts.length; i++) {
            String parameter = parts[i].trim();
            if (parameter.regionMatches(true, 0, "q=", 0, 2)) {
                try {
                    return Double.parseDouble(parameter.substring(2).trim()) > 0;
                } catch (NumberFormatException e) {
                    return false;
                }
            }
        }
        return true;
    }

    void sendRedirectResponse(OutputStream outputStream, String redirectPath) throws IOException {
        sendResponse(outputStream, SC_MOVED_PERMANENTLY, Map.of("Location", redirectPath), null, false);
    }

    private void sendResponse(OutputStream outputStream, int statusCode, Map<String, String> headers,
                              String body, boolean isBase64Encoded) throws IOException {
        JsonObject headerJson = new JsonObject();
        headers.forEach(headerJson::addProperty);
        headerJson.addProperty("Access-Control-Allow-Origin", "*");
        headerJson.addProperty("X-Content-Type-Options", "nosniff");

        JsonObject responseJson = new JsonObject();
        responseJson.addProperty("statusCode", statusCode);
        responseJson.add("headers", headerJson);
        if (body != null) {
            responseJson.addProperty("body", body);
        }
        responseJson.addProperty("isBase64Encoded", isBase64Encoded);

        String json = GSON.toJson(responseJson);
        logger.debug("Response: status {}, headers {}", statusCode, headerJson);
        try (Writer writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8)) {
            writer.write(json);
        }
    }

    JsonObject parseEvent(InputStream inputStream) {
        try {
            JsonElement event = JsonParser.parseReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
            if (!event.isJsonObject()) {
                throw new IllegalArgumentException("Event is not a JSON object");
            }
            return event.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Could not parse event", e);
        }
    }

    /** The {encodedUml} path parameter, or null when the event has none. */
    String getEncodedUml(JsonObject event) {
        JsonElement value = getObject(event, "pathParameters").get("encodedUml");
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    /** The request path including the stage, or null when the event has none. */
    String getRequestPath(JsonObject event) {
        JsonElement value = getObject(event, "requestContext").get("path");
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    /** A child object of the event; empty when it is missing or null. */
    static JsonObject getObject(JsonObject parent, String key) {
        JsonElement value = parent.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }
}

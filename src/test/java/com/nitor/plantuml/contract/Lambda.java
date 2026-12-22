package com.nitor.plantuml.contract;

import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.nitor.plantuml.PlantUmlSecurity;
import com.nitor.plantuml.lambda.MapHandler;
import com.nitor.plantuml.lambda.PngHandler;
import com.nitor.plantuml.lambda.SvgHandler;
import com.nitor.plantuml.lambda.SyntaxHandler;
import com.nitor.plantuml.lambda.TxtHandler;
import com.nitor.plantuml.lambda.UIHandler;
import com.nitor.plantuml.lambda.UmlHandler;
import net.sourceforge.plantuml.code.TranscoderUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Invokes the Lambda handlers the way the Lambda runtime does: a JSON event on an input stream,
 * a JSON response on an output stream. Routes map to handlers exactly as in template.yml
 * (RouteTableTest checks that).
 */
final class Lambda {

    static final Map<String, Supplier<RequestStreamHandler>> ROUTES = Map.of(
            "png", PngHandler::new,
            "img", PngHandler::new,
            "svg", SvgHandler::new,
            "txt", TxtHandler::new,
            "map", MapHandler::new,
            "check", SyntaxHandler::new,
            "uml", UmlHandler::new);

    private Lambda() {
    }

    /** GET /{route}/{encoded source}. */
    static ApiResponse get(String route, String source) {
        return invoke(route, ApiEvent.forDiagram(route, encode(source)));
    }

    static ApiResponse invoke(String route, ApiEvent event) {
        Supplier<RequestStreamHandler> handler = ROUTES.get(route);
        if (handler == null) {
            throw new IllegalArgumentException("Unknown route " + route);
        }
        return invoke(handler.get(), event);
    }

    static ApiResponse ui(String path) {
        return invoke(new UIHandler(), ApiEvent.forUi(path));
    }

    static ApiResponse invoke(RequestStreamHandler handler, ApiEvent event) {
        ByteArrayInputStream in = new ByteArrayInputStream(event.toJson().getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            handler.handleRequest(in, out, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ApiResponse.parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
    }

    /** Encodes diagram source the way PlantUML clients do (deflate + PlantUML's base64 alphabet). */
    static String encode(String source) {
        PlantUmlSecurity.enforceSandbox();
        try {
            return TranscoderUtil.getDefaultTranscoder().encode(source);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

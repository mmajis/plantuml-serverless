package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.google.gson.JsonObject;
import com.nitor.plantuml.lambda.exception.StatusCodeException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** GET /uml/{encodedUml}: an HTML page showing the decoded diagram source. */
public class UmlHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "uml";
    private static final String CONTENT_CLASSPATH = "/ui/umlsource.html";
    private static final String EDITOR_URL = "../../";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        try {
            JsonObject event = parseEvent(inputStream);
            String encodedUml = Objects.requireNonNullElse(getEncodedUml(event), "");
            String etag = plantUmlUtil.getEtag(encodedUml, TYPE_IDENTIFIER);
            if (isMatchingEtag(event, etag)) {
                send304Response(outputStream);
                return;
            }
            String html = loadTemplate()
                    .replace("{{editor_url}}", EDITOR_URL)
                    .replace("{{uml_source}}", escapeHtml(plantUmlUtil.decodeUml(encodedUml)));
            sendHTMLResponse(outputStream, html, SC_OK, getCacheHeaders(etag, DEFAULT_MAX_AGE));
        } catch (StatusCodeException sce) {
            sendExceptionResponse(outputStream, sce);
        } catch (IOException | RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }

    private String loadTemplate() throws IOException {
        try (InputStream content = UmlHandler.class.getResourceAsStream(CONTENT_CLASSPATH)) {
            if (content == null) {
                throw new IOException("Missing resource " + CONTENT_CLASSPATH);
            }
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;")
                // keep template placeholders in the source from being expanded
                .replace("{", "&#123;");
    }
}

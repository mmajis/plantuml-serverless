package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.google.gson.JsonObject;
import com.nitor.plantuml.lambda.exception.StatusCodeException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

import static com.nitor.plantuml.PlantUmlUtil.NOETAG;

/**
 * GET /uml/{encodedUml}: shows a shared diagram. This is the editor page in a read-only mode: the
 * page decodes the diagram from its own URL, so nothing from the request is put into the HTML.
 */
public class UmlHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "uml";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        try {
            JsonObject event = parseEvent(inputStream);
            String encodedUml = Objects.requireNonNullElse(getEncodedUml(event), "");
            // Rejects input that is not an encoded diagram, or too long, with 400 as before.
            plantUmlUtil.decodeUml(encodedUml);
            EditorPage page = EditorPage.get();
            String diagramEtag = plantUmlUtil.getEtag(encodedUml, TYPE_IDENTIFIER);
            String etag = NOETAG.equals(diagramEtag) ? NOETAG : diagramEtag + "-" + page.version();
            if (isMatchingEtag(event, etag)) {
                send304Response(outputStream);
                return;
            }
            Map<String, String> headers = NOETAG.equals(etag) ? Collections.emptyMap() : getCacheHeaders(etag, DEFAULT_MAX_AGE);
            sendPageResponse(outputStream, event, page, headers);
        } catch (StatusCodeException sce) {
            sendExceptionResponse(outputStream, sce);
        } catch (IOException | RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }
}

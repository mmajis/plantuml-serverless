package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;

/** GET /: the editor page. */
public class UIHandler extends LambdaBase implements RequestStreamHandler {

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        try {
            JsonObject event = parseEvent(inputStream);
            String path = getRequestPath(event);
            if (path != null && !path.endsWith("/")) {
                sendRedirectResponse(outputStream, path + "/");
                return;
            }
            EditorPage page = EditorPage.get();
            String etag = "ui-" + page.version();
            if (isMatchingEtag(event, etag)) {
                send304Response(outputStream);
                return;
            }
            // Browsers revalidate on every visit (a 304 when nothing changed), so a new UI shows up
            // right after a deployment.
            sendPageResponse(outputStream, event, page, Map.of("ETag", etag, "Cache-Control", "no-cache"));
        } catch (IOException | RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }
}

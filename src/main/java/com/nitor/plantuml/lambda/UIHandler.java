package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** GET /: the editor page. */
public class UIHandler extends LambdaBase implements RequestStreamHandler {

    private static final String CONTENT_CLASSPATH = "/ui/index.html";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        try {
            String path = getRequestPath(parseEvent(inputStream));
            if (path != null && !path.endsWith("/")) {
                sendRedirectResponse(outputStream, path + "/");
                return;
            }
            sendHTMLResponse(outputStream, loadPage(), SC_OK, Collections.emptyMap());
        } catch (IOException | RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }

    private String loadPage() throws IOException {
        try (InputStream content = UIHandler.class.getResourceAsStream(CONTENT_CLASSPATH)) {
            if (content == null) {
                throw new IOException("Missing resource " + CONTENT_CLASSPATH);
            }
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

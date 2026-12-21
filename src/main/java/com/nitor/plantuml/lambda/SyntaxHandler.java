package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.google.gson.Gson;
import com.nitor.plantuml.lambda.exception.StatusCodeException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** GET /check/{encodedUml}: the syntax check result as JSON. */
public class SyntaxHandler extends LambdaBase implements RequestStreamHandler {

    private static final Gson GSON = new Gson();

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        try {
            String encodedUml = getEncodedUml(parseEvent(inputStream));
            SyntaxCheckResult syntaxCheckResult = plantUmlUtil.checkSyntax(encodedUml);
            sendJSONResponse(outputStream, GSON.toJson(syntaxCheckResult),
                    syntaxCheckResult.isError() ? SC_UNPROCESSABLE_ENTITY : SC_OK);
        } catch (StatusCodeException sce) {
            sendExceptionResponse(outputStream, sce);
        } catch (RuntimeException e) {
            sendInternalErrorResponse(outputStream, e);
        }
    }
}

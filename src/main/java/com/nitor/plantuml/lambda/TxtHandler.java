package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** GET /txt/{encodedUml}: the diagram as Unicode text art. */
public class TxtHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "txt";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        handleDiagramRequest(inputStream, outputStream, TYPE_IDENTIFIER, DiagramType.TEXT_PLAIN,
                reader -> plantUmlUtil.renderDiagram(reader, DiagramType.TEXT_PLAIN).toByteArray());
    }
}

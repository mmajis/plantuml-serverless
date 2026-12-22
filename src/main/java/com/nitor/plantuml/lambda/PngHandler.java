package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** GET /png/{encodedUml} and /img/{encodedUml}: the diagram as PNG. */
public class PngHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "png";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        handleDiagramRequest(inputStream, outputStream, TYPE_IDENTIFIER, DiagramType.IMAGE_PNG,
                reader -> plantUmlUtil.renderDiagram(reader, DiagramType.IMAGE_PNG).toByteArray());
    }
}

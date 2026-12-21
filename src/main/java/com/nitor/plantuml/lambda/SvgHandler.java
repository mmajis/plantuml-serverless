package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** GET /svg/{encodedUml}: the diagram as SVG. */
public class SvgHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "svg";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        handleDiagramRequest(inputStream, outputStream, TYPE_IDENTIFIER, DiagramType.IMAGE_SVG_XML,
                reader -> plantUmlUtil.renderDiagram(reader, DiagramType.IMAGE_SVG_XML).toByteArray());
    }
}

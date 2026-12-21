package com.nitor.plantuml.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** GET /map/{encodedUml}: the diagram description text (see PlantUmlUtil.renderImageMap). */
public class MapHandler extends LambdaBase implements RequestStreamHandler {

    private static final String TYPE_IDENTIFIER = "map";

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context) throws IOException {
        handleDiagramRequest(inputStream, outputStream, TYPE_IDENTIFIER, DiagramType.IMAGEMAP,
                reader -> plantUmlUtil.renderImageMap(reader).getBytes(StandardCharsets.UTF_8));
    }
}

package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of /map.
 *
 * <p>Despite its name, /map has never returned an image map (cmapx). It returns PlantUML's short
 * diagram description, such as "(2 participants)", because the handler returns
 * {@code DiagramDescription.getDescription()}. The exact text depends on the PlantUML version, so
 * only "non-empty text" is fixed here. Returning a real cmapx, as the official PlantUML server does,
 * is an open decision in docs/MODERNIZATION_PLAN.md.
 */
class MapContractTest {

    @Test
    void diagramWithLinkReturnsDescriptionText() {
        ApiResponse response = Lambda.get("map", Diagrams.SEQUENCE_WITH_LINK);

        assertEquals(200, response.statusCode, response::toString);
        assertEquals("text/plain;charset=UTF-8", response.header("Content-Type").orElse(null));
        assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
        assertTrue(response.header("ETag").orElse("").startsWith("map"));
        assertEquals("public, max-age=3600", response.header("Cache-Control").orElse(null));
        assertTrue(response.isBase64Encoded);

        assertFalse(response.bodyText().isBlank());
    }

    @Test
    void matchingIfNoneMatchReturns304() {
        String etag = Lambda.get("map", Diagrams.SEQUENCE_WITH_LINK).header("ETag").orElseThrow();

        ApiResponse response = Lambda.invoke("map",
                ApiEvent.forDiagram("map", Lambda.encode(Diagrams.SEQUENCE_WITH_LINK)).header("If-None-Match", etag));

        assertEquals(304, response.statusCode);
    }

    @Test
    void syntaxErrorReturns422WithoutCaching() {
        ApiResponse response = Lambda.get("map", Diagrams.SYNTAX_ERROR);

        assertEquals(422, response.statusCode);
        assertEquals("text/plain;charset=UTF-8", response.header("Content-Type").orElse(null));
        assertFalse(response.header("ETag").isPresent());
        assertFalse(response.header("Cache-Control").isPresent());
    }
}

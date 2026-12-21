package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour that docs/MODERNIZATION_PLAN.md changes on purpose. These fail on the current code and
 * are tagged "target-behaviour", which the default build skips. Remove the tag when the fix lands.
 */
class PlannedFixesTest {

    /**
     * Bug: the render handlers decode the source before their try block, so an undecodable path
     * escapes as an exception and API Gateway answers 502. /check already answers 400.
     */
    @Tag("target-behaviour")
    @ParameterizedTest(name = "/{0}")
    @ValueSource(strings = {"png", "img", "svg", "txt", "map", "uml"})
    void undecodableSourceReturns400(String route) {
        ApiResponse response = Lambda.invoke(route, ApiEvent.forDiagram(route, "%zz"));

        assertEquals(400, response.statusCode);
        assertEquals("application/json", response.header("Content-Type").orElse(null));
        assertTrue(response.bodyJson().get("isError").getAsBoolean());
    }

    /**
     * Decision D2: ?nitorStyle is no longer supported. It is ignored like any unknown query
     * parameter, so old URLs still get the normal PNG.
     */
    @Tag("target-behaviour")
    @ParameterizedTest(name = "/{0}")
    @ValueSource(strings = {"png", "img"})
    void nitorStyleParameterIsIgnored(String route) {
        String encoded = Lambda.encode(Diagrams.SEQUENCE);
        ApiResponse plain = Lambda.invoke(route, ApiEvent.forDiagram(route, encoded));
        ApiResponse styled = Lambda.invoke(route, ApiEvent.forDiagram(route, encoded).query("nitorStyle", ""));

        assertEquals(200, styled.statusCode);
        assertEquals(plain.header("ETag"), styled.header("ETag"));
        assertEquals(plain.rawBody, styled.rawBody);
    }
}

package com.nitor.plantuml.contract;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Behaviour that docs/MODERNIZATION_PLAN.md changed on purpose in Phase 1. */
class PlannedFixesTest {

    /**
     * Fixed bug: the render handlers used to decode the source outside their try block, so an
     * undecodable path escaped as an exception and API Gateway answered 502.
     */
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

package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Response headers and input limits added in Phase 2 (security hardening). */
class HardeningTest {

    @ParameterizedTest(name = "/{0}")
    @ValueSource(strings = {"png", "img", "svg", "txt", "map", "check", "uml"})
    void everyResponseDisablesContentSniffing(String route) {
        assertEquals("nosniff", Lambda.get(route, Diagrams.SEQUENCE).header("X-Content-Type-Options").orElse(null));
        assertEquals("nosniff", Lambda.get(route, Diagrams.SYNTAX_ERROR).header("X-Content-Type-Options").orElse(null));
        assertEquals("nosniff", Lambda.ui("/plantuml/").header("X-Content-Type-Options").orElse(null));
    }

    @Test
    void svgCannotRunScriptWhenOpenedAsDocument() {
        for (String source : new String[]{Diagrams.SEQUENCE, Diagrams.SYNTAX_ERROR}) {
            String csp = Lambda.get("svg", source).header("Content-Security-Policy").orElse("");

            assertTrue(csp.contains("default-src 'none'"), csp);
            assertFalse(csp.contains("script-src"), "scripts must fall back to default-src 'none': " + csp);
        }
    }

    @Test
    void htmlPagesCannotBeFramed() {
        for (ApiResponse response : new ApiResponse[]{Lambda.ui("/plantuml/"), Lambda.get("uml", Diagrams.SEQUENCE)}) {
            assertTrue(response.header("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"));
            assertEquals("DENY", response.header("X-Frame-Options").orElse(null));
            assertEquals("no-referrer", response.header("Referrer-Policy").orElse(null));
        }
    }

    @ParameterizedTest(name = "/{0}")
    @ValueSource(strings = {"png", "svg", "txt", "map", "check", "uml"})
    void overlongEncodedSourceIsRejected(String route) {
        String encoded = "A".repeat(16 * 1024 + 1);

        ApiResponse response = Lambda.invoke(route, ApiEvent.forDiagram(route, encoded));

        assertEquals(400, response.statusCode);
        assertEquals("application/json", response.header("Content-Type").orElse(null));
        assertTrue(response.bodyJson().get("isError").getAsBoolean());
    }

    @Test
    void largeButReasonableSourceIsAccepted() {
        StringBuilder source = new StringBuilder("@startuml\n");
        for (int i = 0; i < 2000; i++) {
            source.append("class C").append(i).append(" {\n  +field").append(i).append(" : String\n}\n");
        }
        source.append("@enduml");

        assertEquals(200, Lambda.get("check", source.toString()).statusCode);
    }

    @ParameterizedTest(name = "/{0}")
    @ValueSource(strings = {"png", "svg", "txt", "map", "check", "uml"})
    void sourceThatDecompressesTooFarIsRejected(String route) {
        // Under 1 KB encoded, more than 512 KiB decoded.
        String source = "@startuml\nBob -> Alice : " + "a".repeat(600 * 1024) + "\n@enduml";

        ApiResponse response = Lambda.get(route, source);

        assertEquals(400, response.statusCode);
        assertTrue(response.bodyJson().get("errors").toString().contains("Decoded UML is longer"));
    }
}

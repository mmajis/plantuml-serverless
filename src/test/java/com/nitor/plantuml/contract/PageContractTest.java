package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the HTML routes: the editor UI at / and the source view at /uml/{encodedUml}.
 * Only status, headers and safety are fixed here; the page content is replaced in Phase 4.
 */
class PageContractTest {

    @Test
    void uiRedirectsToAddTrailingSlash() {
        ApiResponse response = Lambda.ui("/plantuml");

        assertEquals(301, response.statusCode);
        assertEquals("/plantuml/", response.header("Location").orElse(null));
    }

    @Test
    void uiServesEditorPage() {
        ApiResponse response = Lambda.ui("/plantuml/");

        assertEquals(200, response.statusCode, response::toString);
        assertEquals("text/html", response.header("Content-Type").orElse(null));
        assertFalse(response.isBase64Encoded);
        assertTrue(response.bodyText().toLowerCase(Locale.ROOT).contains("<html"));
    }

    @Test
    void uiServesEditorPageAtTheRootOfACustomDomain() {
        ApiResponse response = Lambda.ui("/");

        assertEquals(200, response.statusCode, response::toString);
        assertEquals("text/html", response.header("Content-Type").orElse(null));
    }

    @Test
    void umlPageIsServedWithCacheHeaders() {
        ApiResponse response = Lambda.get("uml", Diagrams.SEQUENCE);

        assertEquals(200, response.statusCode, response::toString);
        assertEquals("text/html", response.header("Content-Type").orElse(null));
        assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
        assertTrue(response.header("ETag").orElse("").startsWith("uml"));
        assertEquals("public, max-age=3600", response.header("Cache-Control").orElse(null));
        assertFalse(response.isBase64Encoded);
        assertTrue(response.bodyText().toLowerCase(Locale.ROOT).contains("<html"));
    }

    @Test
    void umlPageMatchingIfNoneMatchReturns304() {
        String etag = Lambda.get("uml", Diagrams.SEQUENCE).header("ETag").orElseThrow();

        ApiResponse response = Lambda.invoke("uml",
                ApiEvent.forDiagram("uml", Lambda.encode(Diagrams.SEQUENCE)).header("If-None-Match", etag));

        assertEquals(304, response.statusCode);
    }

    @Test
    void umlPageDoesNotInjectMarkupFromDiagramSource() {
        String source = "@startuml\nBob -> Alice : </pre><script>alert('xss')</script><img src=x onerror=alert(1)>\n@enduml";

        String body = Lambda.get("uml", source).bodyText();

        assertFalse(body.contains("<script>alert('xss')"), body);
        assertFalse(body.contains("<img src=x"), body);
        assertFalse(body.contains("</pre><script"), body);
    }
}

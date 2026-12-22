package com.nitor.plantuml.contract;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Contract of the rendering routes /png, /img, /svg and /txt. Checks status codes, headers and
 * the kind of body, never rendered pixels or SVG content, which change between PlantUML versions.
 */
class RenderContractTest {

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    static Stream<Arguments> routes() {
        return Stream.of(
                Arguments.of("png", "image/png", "png", (Consumer<byte[]>) RenderContractTest::assertPng),
                Arguments.of("img", "image/png", "png", (Consumer<byte[]>) RenderContractTest::assertPng),
                Arguments.of("svg", "image/svg+xml;charset=UTF-8", "svg", (Consumer<byte[]>) RenderContractTest::assertSvg),
                Arguments.of("txt", "text/plain;charset=UTF-8", "txt", (Consumer<byte[]>) RenderContractTest::assertText));
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void validDiagramIsRenderedWithCacheHeaders(String route, String contentType, String etagPrefix,
                                                Consumer<byte[]> bodyCheck) {
        ApiResponse response = Lambda.get(route, Diagrams.SEQUENCE);

        assertEquals(200, response.statusCode, response::toString);
        assertEquals(contentType, response.header("Content-Type").orElse(null));
        assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
        assertTrue(response.header("ETag").orElse("").startsWith(etagPrefix), response::toString);
        assertEquals("public, max-age=3600", response.header("Cache-Control").orElse(null));
        assertTrue(response.isBase64Encoded, "binary routes return base64 bodies");
        bodyCheck.accept(response.bodyBytes());
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void etagDependsOnDiagramSource(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        String first = Lambda.get(route, Diagrams.SEQUENCE).header("ETag").orElseThrow();
        String again = Lambda.get(route, Diagrams.SEQUENCE).header("ETag").orElseThrow();
        String other = Lambda.get(route, Diagrams.OTHER_SEQUENCE).header("ETag").orElseThrow();

        assertEquals(first, again);
        assertNotEquals(first, other);
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void matchingIfNoneMatchReturns304(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        String etag = Lambda.get(route, Diagrams.SEQUENCE).header("ETag").orElseThrow();

        for (String headerName : new String[]{"If-None-Match", "if-none-match"}) {
            ApiResponse response = Lambda.invoke(route,
                    ApiEvent.forDiagram(route, Lambda.encode(Diagrams.SEQUENCE)).header(headerName, etag));

            assertEquals(304, response.statusCode, headerName);
            assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
            assertEquals(0, response.bodyBytes().length, "304 has no body");
        }
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void staleIfNoneMatchRendersAgain(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        ApiResponse response = Lambda.invoke(route,
                ApiEvent.forDiagram(route, Lambda.encode(Diagrams.SEQUENCE)).header("If-None-Match", "stale"));

        assertEquals(200, response.statusCode);
        bodyCheck.accept(response.bodyBytes());
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void fileExtensionSuffixIsIgnored(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        String encoded = Lambda.encode(Diagrams.SEQUENCE);
        ApiResponse plain = Lambda.invoke(route, ApiEvent.forDiagram(route, encoded));
        ApiResponse suffixed = Lambda.invoke(route, ApiEvent.forDiagram(route, encoded + "." + etagPrefix));

        assertEquals(200, suffixed.statusCode);
        assertEquals(plain.header("ETag"), suffixed.header("ETag"));
        bodyCheck.accept(suffixed.bodyBytes());
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void sourceWithoutStartAndEndIsWrapped(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        ApiResponse wrapped = Lambda.get(route, Diagrams.SEQUENCE);
        ApiResponse bare = Lambda.get(route, Diagrams.SEQUENCE_WITHOUT_START_END);

        assertEquals(200, bare.statusCode);
        assertEquals(wrapped.header("ETag"), bare.header("ETag"), "the ETag is computed from the wrapped source");
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void externallyEncodedDiagramIsAccepted(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        ApiResponse response = Lambda.invoke(route, ApiEvent.forDiagram(route, Diagrams.EXTERNALLY_ENCODED));

        assertEquals(200, response.statusCode);
        assertEquals(Lambda.get(route, Diagrams.SEQUENCE).header("ETag"), response.header("ETag"));
    }

    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void syntaxErrorReturns422WithErrorImageAndNoCaching(String route, String contentType, String etagPrefix,
                                                        Consumer<byte[]> bodyCheck) {
        ApiResponse response = Lambda.get(route, Diagrams.SYNTAX_ERROR);

        assertEquals(422, response.statusCode);
        assertEquals(contentType, response.header("Content-Type").orElse(null));
        assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
        assertFalse(response.header("ETag").isPresent());
        assertFalse(response.header("Cache-Control").isPresent());
        bodyCheck.accept(response.bodyBytes());
    }

    /** Decision D4: valid non-@startuml diagrams keep getting 422 for now. */
    @ParameterizedTest(name = "/{0}")
    @MethodSource("routes")
    void nonUmlDiagramReturns422(String route, String contentType, String etagPrefix, Consumer<byte[]> bodyCheck) {
        ApiResponse response = Lambda.get(route, Diagrams.MINDMAP);

        assertEquals(422, response.statusCode);
        assertEquals(contentType, response.header("Content-Type").orElse(null));
        bodyCheck.accept(response.bodyBytes());
    }

    static void assertPng(byte[] body) {
        assertTrue(body.length > PNG_MAGIC.length, "PNG body is too short");
        assertArrayEquals(PNG_MAGIC, Arrays.copyOf(body, PNG_MAGIC.length), "body is not a PNG");
    }

    static void assertSvg(byte[] body) {
        assertEquals("svg", parseXml(body).getDocumentElement().getLocalName());
    }

    static void assertText(byte[] body) {
        String text = new String(body, StandardCharsets.UTF_8);
        assertFalse(text.isBlank(), "text body is empty");
    }

    static Document parseXml(byte[] body) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(body));
        } catch (Exception e) {
            fail("body is not well-formed XML: " + e);
            return null;
        }
    }
}

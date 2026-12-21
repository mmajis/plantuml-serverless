package com.nitor.plantuml.contract;

import com.nitor.plantuml.lambda.UIHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The editor page from ui/ as the Lambda serves it at / and /uml/{encoded}: a strict
 * Content-Security-Policy that allows exactly the page's inline script and style, gzip when the
 * client accepts it, and caching.
 */
class EditorPageTest {

    private static final Pattern SCRIPT = Pattern.compile("<script\\b[^>]*>(.*?)</script>", Pattern.DOTALL);
    private static final Pattern STYLE = Pattern.compile("<style\\b[^>]*>(.*?)</style>", Pattern.DOTALL);

    private static ApiResponse ui(Function<ApiEvent, ApiEvent> customize) {
        return Lambda.invoke(new UIHandler(), customize.apply(ApiEvent.forUi("/plantuml/")));
    }

    private static ApiResponse uml(Function<ApiEvent, ApiEvent> customize) {
        return Lambda.invoke("uml", customize.apply(ApiEvent.forDiagram("uml", Lambda.encode(Diagrams.SEQUENCE))));
    }

    private static Map<String, String> directives(String policy) {
        return Arrays.stream(policy.split(";"))
                .map(String::trim)
                .filter(directive -> !directive.isEmpty())
                .collect(Collectors.toMap(d -> d.split("\\s+", 2)[0], d -> d.contains(" ") ? d.split("\\s+", 2)[1] : ""));
    }

    private static List<String> hashes(Pattern element, String html) throws Exception {
        List<String> result = new ArrayList<>();
        Matcher matcher = element.matcher(html);
        while (matcher.find()) {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(matcher.group(1).getBytes(StandardCharsets.UTF_8));
            result.add("'sha256-" + Base64.getEncoder().encodeToString(digest) + "'");
        }
        return result;
    }

    @ParameterizedTest
    @ValueSource(strings = {"ui", "uml"})
    void policyAllowsOnlyThePagesOwnScriptAndStyle(String route) throws Exception {
        ApiResponse response = route.equals("ui") ? ui(e -> e) : uml(e -> e);
        String html = response.bodyText();
        Map<String, String> policy = directives(response.header("Content-Security-Policy").orElseThrow());

        assertEquals("'none'", policy.get("default-src"));
        assertEquals("'none'", policy.get("frame-ancestors"));
        assertEquals("'none'", policy.get("base-uri"));
        assertEquals("'none'", policy.get("object-src"));
        assertEquals("'none'", policy.get("form-action"));
        assertEquals("'self'", policy.get("connect-src"));
        assertEquals("'self' blob: data:", policy.get("img-src"));

        List<String> scripts = hashes(SCRIPT, html);
        assertFalse(scripts.isEmpty(), "the page has an inline script");
        assertEquals(String.join(" ", scripts), policy.get("script-src"), "script-src lists exactly the inline scripts");
        assertEquals(String.join(" ", hashes(STYLE, html)), policy.get("style-src"), "style-src lists exactly the inline styles");
        // Only inline style attributes are allowed (the browser's contenteditable editing writes them);
        // nothing else may use an unsafe source.
        assertEquals("'unsafe-inline'", policy.get("style-src-attr"));
        policy.forEach((directive, sources) -> {
            if (!directive.equals("style-src-attr")) {
                assertFalse(sources.contains("unsafe"), directive + " " + sources);
            }
        });
    }

    @Test
    void pageLoadsNothingFromOtherOrigins() {
        String html = ui(e -> e).bodyText();

        assertFalse(Pattern.compile("<script\\b[^>]*\\bsrc=").matcher(html).find(), "no external scripts");
        assertFalse(Pattern.compile("<link\\b[^>]*stylesheet").matcher(html).find(), "no external stylesheets");
        assertFalse(html.contains("cdnjs") || html.contains("jquery") || html.contains("fonts.googleapis"));
    }

    @Test
    void sharedViewIsTheSamePageWithoutRequestData() {
        String source = "@startuml\nBob -> Alice : </script><script>alert(1)</script>\n@enduml";
        String encoded = Lambda.encode(source);

        String sharedPage = Lambda.invoke("uml", ApiEvent.forDiagram("uml", encoded)).bodyText();

        assertEquals(ui(e -> e).bodyText(), sharedPage, "the page decodes the diagram itself; nothing is templated in");
        assertFalse(sharedPage.contains(encoded));
    }

    @ParameterizedTest
    @ValueSource(strings = {"gzip", "gzip, deflate, br", "br;q=1.0, gzip;q=0.8", "GZIP"})
    void pageIsGzippedWhenTheClientAcceptsIt(String acceptEncoding) throws IOException {
        ApiResponse plain = ui(e -> e);
        ApiResponse gzipped = ui(e -> e.header("Accept-Encoding", acceptEncoding));

        assertEquals(200, gzipped.statusCode);
        assertTrue(gzipped.isBase64Encoded, "API Gateway turns base64 bodies into binary");
        assertEquals("gzip", gzipped.header("Content-Encoding").orElse(null));
        assertEquals("Accept-Encoding", gzipped.header("Vary").orElse(null));
        assertEquals("text/html", gzipped.header("Content-Type").orElse(null));
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gzipped.bodyBytes()))) {
            assertArrayEquals(plain.bodyBytes(), in.readAllBytes());
        }
        assertTrue(gzipped.bodyBytes().length < plain.bodyBytes().length / 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"identity", "br", "gzip;q=0", "gzip; q=0.0", "x-gzip-like"})
    void pageIsPlainOtherwise(String acceptEncoding) {
        ApiResponse response = ui(e -> e.header("Accept-Encoding", acceptEncoding));

        assertFalse(response.isBase64Encoded);
        assertTrue(response.header("Content-Encoding").isEmpty());
        assertTrue(response.bodyText().startsWith("<!doctype html>"));
    }

    @Test
    void uiIsRevalidatedWithItsEtag() {
        ApiResponse first = ui(e -> e);
        String etag = first.header("ETag").orElseThrow();

        assertTrue(etag.startsWith("ui-"));
        assertEquals("no-cache", first.header("Cache-Control").orElse(null));
        assertEquals(304, ui(e -> e.header("If-None-Match", etag)).statusCode);
        assertEquals(200, ui(e -> e.header("If-None-Match", "ui-stale")).statusCode);
    }

    @Test
    void sharedViewEtagDependsOnDiagramAndPage() {
        String etag = uml(e -> e).header("ETag").orElseThrow();
        String otherDiagram = Lambda.get("uml", Diagrams.CLASS).header("ETag").orElseThrow();

        assertTrue(etag.startsWith("uml"));
        assertTrue(etag.endsWith("-" + ui(e -> e).header("ETag").orElseThrow().substring(3)),
                "a new UI build changes the ETag");
        assertNotEquals(etag, otherDiagram);
    }

    @Test
    void sharedViewRejectsInputThatIsNotADiagram() {
        assertEquals(400, Lambda.invoke("uml", ApiEvent.forDiagram("uml", "%zz")).statusCode);
    }
}

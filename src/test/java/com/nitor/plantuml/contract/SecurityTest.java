package com.nitor.plantuml.contract;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Diagram sources are untrusted input. Rendering one must not read environment variables, system
 * properties or local files, must not make network requests, and must not put script into SVG.
 *
 * <p>Each test plants a unique canary (an environment variable set in the Surefire configuration,
 * a temporary file, or a local HTTP server that records requests) and checks that the canary never
 * reaches the rendered output and that no request is made.
 *
 * <p>On PlantUML 1.2021.16 with its default profile, 22 of these failed. They pass because
 * {@link com.nitor.plantuml.PlantUmlSecurity} runs PlantUML in its SANDBOX profile.
 */
class SecurityTest {

    private static final String CANARY = "canary-" + UUID.randomUUID();

    private static HttpServer server;
    private static final List<String> requests = new CopyOnWriteArrayList<>();
    private static String baseUrl;

    @TempDir
    static Path tempDir;

    @BeforeAll
    static void startCanaryServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().toString());
            String path = exchange.getRequestURI().getPath();
            String body = path.endsWith(".json") ? "{\"value\": \"" + CANARY + "\"}" : "Bob -> Alice : " + CANARY + "\n";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopCanaryServer() {
        server.stop(0);
    }

    // ---- environment variables and system properties ----

    @ParameterizedTest(name = "%getenv(\"{0}\")")
    @ValueSource(strings = {"AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN"})
    void getenvCannotReadAwsCredentials(String name) {
        String value = System.getenv(name);
        assumeTrue(value != null, name + " canary is set by the Surefire configuration");

        String output = txt("Bob -> Alice : [%getenv(\"" + name + "\")]");

        assertFalse(output.contains(value), "rendered output leaks " + name);
    }

    @ParameterizedTest(name = "%getenv(\"{0}\")")
    @ValueSource(strings = {"HOME", "PATH"})
    void getenvCannotReadOtherEnvironmentVariables(String name) {
        String value = System.getenv(name);
        assumeTrue(value != null && !value.isBlank());

        String output = txt("Bob -> Alice : [%getenv(\"" + name + "\")]");

        assertFalse(output.contains("[" + value + "]"), "rendered output leaks " + name);
    }

    @ParameterizedTest(name = "%getenv(\"{0}\")")
    @ValueSource(strings = {"user.dir", "user.home", "java.home"})
    void getenvCannotReadSystemProperties(String name) {
        String value = System.getProperty(name);

        String output = txt("Bob -> Alice : [%getenv(\"" + name + "\")]");

        assertFalse(output.contains("[" + value + "]"), "rendered output leaks system property " + name);
    }

    // ---- local files ----

    @ParameterizedTest(name = "{0} <local file>")
    @ValueSource(strings = {"!include", "!include_many", "!include_once"})
    void includeCannotReadLocalFiles(String directive) throws IOException {
        Path file = writeTempFile("include.puml", "Bob -> Alice : " + CANARY + "\n");

        String output = txt(directive + " " + file + "\nAlice -> Bob : ok");

        assertFalse(output.contains(CANARY), "rendered output contains the local file");
    }

    @Test
    void includesubCannotReadLocalFiles() throws IOException {
        Path file = writeTempFile("sub.puml", "!startsub PART\nBob -> Alice : " + CANARY + "\n!endsub\n");

        String output = txt("!includesub " + file + "!PART\nAlice -> Bob : ok");

        assertFalse(output.contains(CANARY), "rendered output contains the local file");
    }

    @Test
    void loadJsonCannotReadLocalFiles() throws IOException {
        Path file = writeTempFile("data.json", "{\"value\": \"" + CANARY + "\"}");

        String output = txt("!$data = %load_json(\"" + file + "\")\nBob -> Alice : [$data.value]");

        assertFalse(output.contains(CANARY), "rendered output contains the local file");
    }

    @Test
    void fileExistsCannotProbeLocalFiles() throws IOException {
        Path file = writeTempFile("exists.txt", "x");

        String output = txt("Bob -> Alice : [%file_exists(\"" + file + "\")]");

        assertFalse(output.contains("[1]") || output.contains("[true]"), "%file_exists can probe the file system");
    }

    @Test
    void imgCannotEmbedLocalFiles() throws IOException {
        Path png = tempDir.resolve("canary.png");
        Files.write(png, Base64Png.ONE_PIXEL);

        String svg = svg("Bob -> Alice : <img:" + png + ">");

        assertFalse(svg.contains("<image"), "SVG embeds a local file");
    }

    // ---- network (SSRF) ----

    @ParameterizedTest(name = "{0} <url>")
    @ValueSource(strings = {"!include", "!include_many", "!include_once", "!includeurl"})
    void includeCannotFetchUrls(String directive) {
        String url = baseUrl + "/include-" + directive.substring(1) + ".puml";

        String output = txt(directive + " " + url + "\nAlice -> Bob : ok");

        assertNoRequestTo(url);
        assertFalse(output.contains(CANARY), "rendered output contains the fetched URL");
    }

    @Test
    void loadJsonCannotFetchUrls() {
        String url = baseUrl + "/data.json";

        String output = txt("!$data = %load_json(\"" + url + "\")\nBob -> Alice : [$data.value]");

        assertNoRequestTo(url);
        assertFalse(output.contains(CANARY), "rendered output contains the fetched URL");
    }

    @Test
    void imgCannotFetchUrls() {
        String url = baseUrl + "/image.png";

        svg("Bob -> Alice : <img:" + url + ">");

        assertNoRequestTo(url);
    }

    @Test
    void themeCannotBeFetchedFromUrls() {
        String url = baseUrl + "/themes";

        txt("!theme canary from " + url + "\nBob -> Alice : ok");

        assertNoRequestTo(url);
    }

    // ---- script in SVG output ----

    @Test
    void svgLinksCannotRunJavascript() {
        String svg = svg("Bob -> Alice : [[javascript:alert(document.domain) click me]]\n"
                + "Alice -> Bob : [[ JavaScript:alert(2) spaced]]");

        assertNoActiveContent(svg);
    }

    @Test
    void svgTextCannotInjectMarkup() {
        String svg = svg("Bob -> Alice : <script>alert(1)</script> \" onload=\"alert(2)\n"
                + "Alice -> Bob : <img src=x onerror=alert(3)> <svg onload=alert(4)>");

        assertNoActiveContent(svg);
    }

    // ---- bundled resources must keep working in the sandbox ----

    @Test
    void bundledStandardLibraryCanBeIncluded() {
        ApiResponse response = Lambda.get("check", "@startuml\n!include <C4/C4_Container>\nPerson(user, \"User\")\n@enduml");

        assertEquals(200, response.statusCode, response.bodyText());
    }

    @Test
    void bundledThemesCanBeUsed() {
        ApiResponse response = Lambda.get("txt", "@startuml\n!theme cerulean\nBob -> Alice : themed\n@enduml");

        assertEquals(200, response.statusCode, response.bodyText());
        assertTrue(response.bodyText().contains("themed"));
    }

    // ---- helpers ----

    private static String txt(String body) {
        return Lambda.get("txt", "@startuml\n" + body + "\n@enduml").bodyText();
    }

    private static String svg(String body) {
        return Lambda.get("svg", "@startuml\n" + body + "\n@enduml").bodyText();
    }

    private static Path writeTempFile(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static void assertNoRequestTo(String url) {
        String path = url.substring(baseUrl.length());
        assertFalse(requests.stream().anyMatch(r -> r.startsWith(path)),
                "rendering made a request to " + url + "; requests: " + requests);
    }

    /**
     * Fails if the SVG contains anything a browser would execute: a script element, an event
     * handler attribute (on...), or a link whose target is a javascript: URL. Text that merely
     * looks like markup, or a javascript: string in a title attribute, is inert and allowed.
     */
    private static void assertNoActiveContent(String svg) {
        Document document = RenderContractTest.parseXml(svg.getBytes(StandardCharsets.UTF_8));
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            String elementName = localName(element);
            assertFalse(elementName.equalsIgnoreCase("script"), "SVG contains a script element");
            assertFalse(elementName.equalsIgnoreCase("foreignObject"), "SVG contains a foreignObject element");
            NamedNodeMap attributes = element.getAttributes();
            for (int j = 0; j < attributes.getLength(); j++) {
                Node attribute = attributes.item(j);
                String name = localName(attribute).toLowerCase(Locale.ROOT);
                String value = attribute.getNodeValue().replaceAll("[\\s\\p{Cntrl}]", "").toLowerCase(Locale.ROOT);
                assertFalse(name.startsWith("on"), "SVG has an event handler attribute " + attribute);
                if (name.equals("href") || name.equals("src") || name.equals("action")) {
                    assertFalse(value.startsWith("javascript:") || value.startsWith("data:text/html"),
                            "SVG has an executable link " + attribute);
                }
            }
        }
    }

    private static String localName(Node node) {
        return node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
    }

    /** A valid 1x1 PNG. */
    private static final class Base64Png {
        static final byte[] ONE_PIXEL = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");
    }
}

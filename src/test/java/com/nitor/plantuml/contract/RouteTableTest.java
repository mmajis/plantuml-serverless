package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public routes and the handler behind each one, as deployed by template.yml. Changing a
 * path or a handler class changes the public API, so this test has to be changed on purpose.
 */
class RouteTableTest {

    private static final Map<String, String> EXPECTED_ROUTES = new TreeMap<>(Map.of(
            "/", "com.nitor.plantuml.lambda.UIHandler",
            "/uml/{encodedUml}", "com.nitor.plantuml.lambda.UmlHandler",
            "/png/{encodedUml}", "com.nitor.plantuml.lambda.PngHandler",
            "/img/{encodedUml}", "com.nitor.plantuml.lambda.PngHandler",
            "/svg/{encodedUml}", "com.nitor.plantuml.lambda.SvgHandler",
            "/txt/{encodedUml}", "com.nitor.plantuml.lambda.TxtHandler",
            "/map/{encodedUml}", "com.nitor.plantuml.lambda.MapHandler",
            "/check/{encodedUml}", "com.nitor.plantuml.lambda.SyntaxHandler"));

    // One function resource: "  XxxFunction:\n    Type: AWS::Serverless::Function ..." up to the next resource.
    private static final Pattern FUNCTION = Pattern.compile(
            "(?m)^  (\\w+):\\n    Type: AWS::Serverless::Function\\n(.*?)(?=^  \\w+:\\n|^\\w|\\z)", Pattern.DOTALL);
    private static final Pattern COMMAND = Pattern.compile("Command: \\[\\s*\"([\\w.]+)::handleRequest\"\\s*]");
    private static final Pattern PATH = Pattern.compile("(?m)^\\s+Path: (\\S+)\\s*$");
    private static final Pattern METHOD = Pattern.compile("(?m)^\\s+Method: (\\S+)\\s*$");

    @Test
    void templateDeploysEveryRouteWithItsHandler() throws IOException {
        String template = Files.readString(Path.of("template.yml"));

        Map<String, String> actual = new TreeMap<>();
        Matcher function = FUNCTION.matcher(template);
        while (function.find()) {
            String body = function.group(2);
            Matcher command = COMMAND.matcher(body);
            Matcher path = PATH.matcher(body);
            Matcher method = METHOD.matcher(body);
            assertTrue(command.find() && path.find() && method.find(), "incomplete function " + function.group(1));
            assertEquals("get", method.group(1), "method of " + path.group(1));
            actual.put(path.group(1), command.group(1));
        }

        assertEquals(EXPECTED_ROUTES, actual);
    }

    @Test
    void apiDefinitionDeclaresEveryRouteAndBinaryMediaTypes() throws IOException {
        String template = Files.readString(Path.of("template.yml"));

        for (String path : EXPECTED_ROUTES.keySet()) {
            assertTrue(template.contains("\"" + path + "\":"), "API definition is missing " + path);
        }
        assertTrue(template.matches("(?s).*x-amazon-apigateway-binary-media-types:\\s*\\n\\s*- \"\\*/\\*\".*"),
                "binary media types must stay */* so PNG bodies are returned as binary");
        assertTrue(template.contains("StageName: plantuml"), "the stage name is part of every public URL");
    }

    @Test
    void everyHandlerClassExists() {
        for (String handler : EXPECTED_ROUTES.values()) {
            assertDoesNotThrow(() -> Class.forName(handler), handler);
        }
    }
}

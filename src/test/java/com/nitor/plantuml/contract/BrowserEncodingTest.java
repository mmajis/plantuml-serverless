package com.nitor.plantuml.contract;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nitor.plantuml.PlantUmlUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The editor page encodes diagrams in the browser (CompressionStream). This checks that the server
 * decodes those encodings, using the fixtures that the UI's Vitest suite also uses
 * (ui/test/encoding-fixtures.json).
 */
class BrowserEncodingTest {

    static List<JsonObject> fixtures() throws IOException {
        JsonElement json = JsonParser.parseString(Files.readString(Path.of("ui/test/encoding-fixtures.json")));
        return StreamSupport.stream(json.getAsJsonArray().spliterator(), false).map(JsonElement::getAsJsonObject).toList();
    }

    /** The server wraps sources in @startuml/@enduml and normalizes line endings: compare the body. */
    private static String body(String source) {
        return Arrays.stream(source.replace("\r", "").split("\n"))
                .filter(line -> !line.trim().matches("@(start|end)uml\\b.*"))
                .collect(Collectors.joining("\n"))
                .trim();
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    void serverDecodesBrowserEncoding(JsonObject fixture) {
        String source = fixture.get("source").getAsString();

        String decoded = new PlantUmlUtil().decodeUml(fixture.get("browserEncoded").getAsString());

        assertEquals(body(source), body(decoded));
    }
}
